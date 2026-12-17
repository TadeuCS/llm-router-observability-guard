package com.tadeu.llmrouter.service;

import com.tadeu.llmrouter.TestFixtures;
import com.tadeu.llmrouter.entity.LlmAuditLog;
import com.tadeu.llmrouter.exception.BadRequestException;
import com.tadeu.llmrouter.model.*;
import com.tadeu.llmrouter.repository.LlmAuditLogRepository;
import com.tadeu.llmrouter.repository.ModelAggregate;
import com.tadeu.llmrouter.repository.TierCount;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("MetricsService")
class MetricsServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-01T15:30:00Z");

    private final LlmAuditLogRepository repo = mock(LlmAuditLogRepository.class);
    private final TierInvoker invoker = mock(TierInvoker.class);
    private final CircuitBreakerRegistry cbs = CircuitBreakerRegistry.ofDefaults();
    private MetricsService service;

    @BeforeEach
    void setUp() {
        for (LlmTier t : LlmTier.values()) {
            when(invoker.hasEnabled(t)).thenReturn(t != LlmTier.TIER_3_LOCAL);
        }
        service = new MetricsService(repo, TestFixtures.properties(), cbs, invoker, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("percentil nearest-rank: rank = ceil(p*n), índice = rank-1")
    void nearestRankIndex() {
        assertThat(MetricsService.rankIndex(20, 0.95)).isEqualTo(18);
        assertThat(MetricsService.rankIndex(4, 0.50)).isEqualTo(1);
        assertThat(MetricsService.rankIndex(1, 0.95)).isZero();
        assertThat(MetricsService.rankIndex(100, 0.95)).isEqualTo(94);
    }

    @Test
    @DisplayName("resumo agrega totais, custo do dia UTC, p95 e estados dos breakers (tier desligado = DISABLED)")
    void summaryAggregates() {
        when(repo.countRequests()).thenReturn(10L);
        when(repo.countByBlockedPromptInjectionTrue()).thenReturn(2L);
        when(repo.countFallbacks()).thenReturn(3L);
        when(repo.sumCost()).thenReturn(1.5);
        when(repo.sumSavings()).thenReturn(4.5);
        when(repo.sumCostSince(Instant.parse("2026-01-01T00:00:00Z"))).thenReturn(0.7);
        Instant windowStart = NOW.minus(java.time.Duration.ofHours(24));
        when(repo.countServedSince(windowStart)).thenReturn(20L);
        when(repo.servedLatenciesSince(windowStart, PageRequest.of(18, 1))).thenReturn(List.of(820L));
        when(repo.countServedByTier()).thenReturn(List.of(new TierCount(LlmTier.TIER_1_FAST_FREE, 8L)));
        cbs.circuitBreaker("tier1").transitionToOpenState();

        MetricsSummaryResponse s = service.summary();

        assertThat(s.totalRequests()).isEqualTo(10);
        assertThat(s.blockedPromptInjections()).isEqualTo(2);
        assertThat(s.fallbackCount()).isEqualTo(3);
        assertThat(s.p95LatencyMs()).isEqualTo(820.0);
        assertThat(s.dailyCostUsd()).isEqualTo(0.7);
        assertThat(s.dailyCostThresholdUsd()).isEqualTo(5.0);
        assertThat(s.p95LatencySlaMs()).isEqualTo(2500);
        assertThat(s.circuitBreakerStates()).containsEntry("TIER_0_COMPLEX", "CLOSED")
                .containsEntry("TIER_1_FAST_FREE", "OPEN").containsEntry("TIER_3_LOCAL", "DISABLED");
        assertThat(s.requestsByTier()).containsEntry("TIER_1_FAST_FREE", 8L).containsEntry("TIER_0_COMPLEX", 0L);
    }

    @Test
    @DisplayName("sem requisições servidas o p95 é zero e nenhuma consulta de latência é feita")
    void emptySummary() {
        assertThat(service.summary().p95LatencyMs()).isZero();
    }

    @Test
    @DisplayName("p95 do resumo usa a janela configurada (metrics-window), não o histórico inteiro")
    void summaryP95UsesConfiguredWindow() {
        var base = TestFixtures.properties();
        var props = new com.tadeu.llmrouter.config.LlmRouterProperties(base.idempotencyTtlSeconds(), 5, 2500, 16384,
                base.rateLimit(), base.http(), base.alerts(), base.pricing(), base.tier0(), base.tier1(), base.tier2(),
                base.tier3(), base.observability(), base.trustedProxies(), java.time.Duration.ofHours(1));
        MetricsService hourly = new MetricsService(repo, props, cbs, invoker, Clock.fixed(NOW, ZoneOffset.UTC));
        Instant since = NOW.minus(java.time.Duration.ofHours(1));
        when(repo.countServedSince(since)).thenReturn(10L);
        when(repo.servedLatenciesSince(since, PageRequest.of(9, 1))).thenReturn(List.of(1234L));

        assertThat(hourly.summary().p95LatencyMs()).isEqualTo(1234.0);
        verify(repo, org.mockito.Mockito.never()).countServedSince(NOW.minus(java.time.Duration.ofHours(24)));
    }

    @Test
    @DisplayName("métricas por modelo calculam p50 e p95 e usam a janela pedida")
    void modelsComputesPercentiles() {
        Instant since = NOW.minusSeconds(3600);
        when(repo.aggregateByModel(since)).thenReturn(List.of(new ModelAggregate("groq", "llama", LlmTier.TIER_1_FAST_FREE, 6L, 1L, 0.0, 0.5)));
        when(repo.countServedForModel("groq", "llama", since)).thenReturn(5L);
        when(repo.servedLatenciesForModel(eq("groq"), eq("llama"), eq(since), any(Pageable.class))).thenAnswer(inv -> {
            Pageable p = inv.getArgument(3);
            return List.of(p.getPageNumber() == 2 ? 300L : 900L); // p50 -> índice 2, p95 -> índice 4
        });

        ModelMetricsResponse r = service.models("1h");

        assertThat(r.window()).isEqualTo("1h");
        ModelMetric m = r.models().get(0);
        assertThat(m.requests()).isEqualTo(6);
        assertThat(m.errors()).isEqualTo(1);
        assertThat(m.p50LatencyMs()).isEqualTo(300.0);
        assertThat(m.p95LatencyMs()).isEqualTo(900.0);
        assertThat(m.savingsUsd()).isEqualTo(0.5);
    }

    @Test
    @DisplayName("modelo só com erros tem percentis zero")
    void modelWithOnlyErrors() {
        when(repo.aggregateByModel(any())).thenReturn(List.of(new ModelAggregate("g", "m", LlmTier.TIER_1_FAST_FREE, 2L, 2L, 0.0, 0.0)));

        assertThat(service.models("24h").models().get(0).p95LatencyMs()).isZero();
    }

    @Test
    @DisplayName("janela inválida é rejeitada; 24h e 7d são aceitas")
    void windows() {
        assertThatThrownBy(() -> service.models("1y")).isInstanceOfSatisfying(BadRequestException.class, e -> assertThat(e.code()).isEqualTo("INVALID_WINDOW"));
        assertThatThrownBy(() -> service.models(null)).isInstanceOf(BadRequestException.class);
        service.models("24h");
        service.models("7d");
        verify(repo).aggregateByModel(NOW.minusSeconds(86400));
        verify(repo).aggregateByModel(NOW.minusSeconds(7 * 86400));
    }

    @Test
    @DisplayName("circuit breakers: 4 tiers com taxas negativas (sem amostra) normalizadas para zero")
    void breakersNormalizeNegativeRates() {
        var r = service.breakers();

        assertThat(r.breakers()).extracting(CircuitBreakerInfo::name).containsExactly("tier0", "tier1", "tier2", "tier3");
        assertThat(r.breakers()).extracting(CircuitBreakerInfo::tier).containsExactly(LlmTier.values());
        assertThat(r.breakers().get(0).failureRate()).isZero();
        assertThat(r.breakers().get(0).state()).isEqualTo("CLOSED");
        assertThat(r.breakers().get(3).state()).isEqualTo("DISABLED");
    }

    @Test
    @DisplayName("eventos do guard respeitam o limite 1-100")
    void guardEvents() {
        Instant at = NOW.minusSeconds(5);
        when(repo.findByBlockedPromptInjectionTrueOrderByCreatedAtDesc(PageRequest.of(0, 20)))
                .thenReturn(List.of(LlmAuditLog.blocked("t1", "general", "JAILBREAK_DAN_MODE", "ignore all", at)));

        var events = service.guardEvents(20).events();

        assertThat(events).hasSize(1);
        assertThat(events.get(0).rule()).isEqualTo("JAILBREAK_DAN_MODE");
        assertThat(events.get(0).promptPreview()).isEqualTo("ignore all");
        assertThat(events.get(0).createdAt()).isEqualTo(at);
        for (int bad : new int[]{0, -1, 101}) {
            assertThatThrownBy(() -> service.guardEvents(bad)).isInstanceOfSatisfying(BadRequestException.class, e -> assertThat(e.code()).isEqualTo("INVALID_LIMIT"));
        }
    }
}
