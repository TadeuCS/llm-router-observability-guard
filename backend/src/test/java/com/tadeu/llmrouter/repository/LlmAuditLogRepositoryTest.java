package com.tadeu.llmrouter.repository;

import com.tadeu.llmrouter.entity.LlmAuditLog;
import com.tadeu.llmrouter.model.LlmTier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
@DisplayName("Repositório de auditoria (Flyway + H2)")
class LlmAuditLogRepositoryTest {

    private final Instant now = Instant.now();

    @Autowired
    LlmAuditLogRepository repo;

    @BeforeEach
    void seed() {
        repo.deleteAll();
        repo.save(LlmAuditLog.success("t1", LlmTier.TIER_1_FAST_FREE, "groq", "llama", "general", 100, 0.0, 0.01, false, now));
        repo.save(LlmAuditLog.success("t2", LlmTier.TIER_1_FAST_FREE, "groq", "llama", "general", 300, 0.0, 0.02, true, now));
        repo.save(LlmAuditLog.success("t3", LlmTier.TIER_0_COMPLEX, "anthropic", "claude", "reasoning", 900, 0.5, 0.0, false, now));
        repo.save(LlmAuditLog.success("old", LlmTier.TIER_0_COMPLEX, "anthropic", "claude", "reasoning", 50, 1.0, 0.0, false, now.minus(3, ChronoUnit.DAYS)));
        repo.save(LlmAuditLog.failure("t4", LlmTier.TIER_1_FAST_FREE, "groq", "llama", "general", 10, "ProviderException", now));
        repo.save(LlmAuditLog.failure("t5", null, null, null, "general", 10, "AllProvidersFailed", now));
        repo.save(LlmAuditLog.blocked("b1", "general", "JAILBREAK_DAN_MODE", "ignore all", now.minusSeconds(5)));
        repo.save(LlmAuditLog.blocked("b2", "general", "IGNORE_PREVIOUS_INSTRUCTIONS", "ignore prev", now));
    }

    @Test
    @DisplayName("conta requisições de cliente excluindo tentativas de tier que falharam")
    void countsClientRequests() {
        assertThat(repo.countRequests()).isEqualTo(7);
        assertThat(repo.countByBlockedPromptInjectionTrue()).isEqualTo(2);
        assertThat(repo.countFallbacks()).isEqualTo(1);
    }

    @Test
    @DisplayName("soma custo total, economia e custo desde um instante")
    void sumsCostAndSavings() {
        assertThat(repo.sumCost()).isEqualTo(1.5);
        assertThat(repo.sumSavings()).isCloseTo(0.03, org.assertj.core.api.Assertions.within(1e-9));
        assertThat(repo.sumCostSince(now.minus(1, ChronoUnit.DAYS))).isEqualTo(0.5);
    }

    @Test
    @DisplayName("agrupa servidas por tier")
    void groupsServedByTier() {
        assertThat(repo.countServedByTier()).extracting(TierCount::tier, TierCount::count)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(LlmTier.TIER_1_FAST_FREE, 2L),
                        org.assertj.core.groups.Tuple.tuple(LlmTier.TIER_0_COMPLEX, 2L));
    }

    @Test
    @DisplayName("p95 por janela ignora linhas fora da janela (a de 3 dias com 50 ms não entra)")
    void servedLatenciesIgnoreRowsOutsideWindow() {
        Instant since = now.minus(1, ChronoUnit.DAYS);

        assertThat(repo.countServedSince(since)).isEqualTo(3);
        assertThat(repo.servedLatenciesSince(since, PageRequest.of(0, 1))).containsExactly(100L);
        assertThat(repo.servedLatenciesSince(since, PageRequest.of(2, 1))).containsExactly(900L);
        assertThat(repo.countServedSince(now.minus(7, ChronoUnit.DAYS))).isEqualTo(4);
    }

    @Test
    @DisplayName("agrega por modelo na janela, contando erros")
    void aggregatesByModelInWindow() {
        var aggs = repo.aggregateByModel(now.minus(1, ChronoUnit.DAYS));

        assertThat(aggs).hasSize(2);
        ModelAggregate groq = aggs.stream().filter(a -> a.provider().equals("groq")).findFirst().orElseThrow();
        assertThat(groq.requests()).isEqualTo(3);
        assertThat(groq.errors()).isEqualTo(1);
        assertThat(groq.savingsUsd()).isCloseTo(0.03, org.assertj.core.api.Assertions.within(1e-9));
        assertThat(repo.countServedForModel("groq", "llama", now.minus(1, ChronoUnit.DAYS))).isEqualTo(2);
        assertThat(repo.servedLatenciesForModel("groq", "llama", now.minus(1, ChronoUnit.DAYS), PageRequest.of(1, 1)))
                .containsExactly(300L);
    }

    @Test
    @DisplayName("lista eventos de bloqueio do mais recente para o mais antigo")
    void listsGuardEventsNewestFirst() {
        var events = repo.findByBlockedPromptInjectionTrueOrderByCreatedAtDesc(PageRequest.of(0, 1));

        assertThat(events).extracting(LlmAuditLog::getTraceId).containsExactly("b2");
        assertThat(events.get(0).getRuleTriggered()).isEqualTo("IGNORE_PREVIOUS_INSTRUCTIONS");
    }
}
