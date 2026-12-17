package com.tadeu.llmrouter.service;

import com.tadeu.llmrouter.config.LlmRouterProperties;
import com.tadeu.llmrouter.exception.BadRequestException;
import com.tadeu.llmrouter.model.*;
import com.tadeu.llmrouter.repository.LlmAuditLogRepository;
import com.tadeu.llmrouter.repository.TierCount;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Telemetry read model. All aggregates run in the database. Percentiles are nearest-rank: with n ordered samples
 * the p-th percentile is the sample at rank ceil(p*n); we fetch only that single row (page of size 1). The summary
 * p95 covers only the last {@code llm.router.metrics-window} (default 24h), so the scan is bounded by
 * idx_audit_created_at instead of the whole history; the totals in the summary remain lifetime counters.
 */
@Service
public class MetricsService {

    private static final Map<String, Duration> WINDOWS = Map.of(
            "1h", Duration.ofHours(1), "24h", Duration.ofHours(24), "7d", Duration.ofDays(7));
    private static final int MAX_EVENTS = 100;

    private final LlmAuditLogRepository repo;
    private final LlmRouterProperties props;
    private final CircuitBreakerRegistry breakers;
    private final TierInvoker invoker;
    private final Clock clock;

    public MetricsService(LlmAuditLogRepository repo, LlmRouterProperties props, CircuitBreakerRegistry breakers,
                          TierInvoker invoker, Clock clock) {
        this.repo = repo;
        this.props = props;
        this.breakers = breakers;
        this.invoker = invoker;
        this.clock = clock;
    }

    static int rankIndex(long n, double percentile) {
        return (int) Math.max(0, Math.ceil(percentile * n) - 1);
    }

    public MetricsSummaryResponse summary() {
        Instant startOfDay = LocalDate.now(clock.withZone(ZoneOffset.UTC)).atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant windowStart = clock.instant().minus(props.metricsWindow());
        long served = repo.countServedSince(windowStart);
        double p95 = served == 0 ? 0 : repo.servedLatenciesSince(windowStart, PageRequest.of(rankIndex(served, 0.95), 1))
                .stream().findFirst().orElse(0L);

        Map<String, String> states = new LinkedHashMap<>();
        Map<String, Long> byTier = new LinkedHashMap<>();
        Map<LlmTier, Long> counts = new EnumMap<>(LlmTier.class);
        for (TierCount tc : repo.countServedByTier()) {
            counts.put(tc.tier(), tc.count());
        }
        for (LlmTier tier : LlmTier.values()) {
            states.put(tier.name(), stateOf(tier));
            byTier.put(tier.name(), counts.getOrDefault(tier, 0L));
        }
        return new MetricsSummaryResponse(repo.countRequests(), repo.countByBlockedPromptInjectionTrue(),
                repo.countFallbacks(), repo.sumCost(), repo.sumSavings(), p95, repo.sumCostSince(startOfDay),
                props.dailyCostThresholdUsd(), props.p95LatencySlaMs(), states, byTier);
    }

    public ModelMetricsResponse models(String window) {
        Duration duration = window == null ? null : WINDOWS.get(window);
        if (duration == null) {
            throw new BadRequestException("INVALID_WINDOW", "window must be one of 1h, 24h, 7d");
        }
        Instant since = clock.instant().minus(duration);
        List<ModelMetric> models = repo.aggregateByModel(since).stream().map(a -> {
            long served = repo.countServedForModel(a.provider(), a.model(), since);
            return new ModelMetric(a.provider(), a.model(), a.tier(), a.requests(), a.errors(),
                    percentile(a.provider(), a.model(), since, served, 0.50),
                    percentile(a.provider(), a.model(), since, served, 0.95),
                    a.totalCostUsd(), a.savingsUsd());
        }).toList();
        return new ModelMetricsResponse(window, models);
    }

    public CircuitBreakersResponse breakers() {
        List<CircuitBreakerInfo> infos = java.util.Arrays.stream(LlmTier.values()).map(tier -> {
            CircuitBreaker cb = breakers.circuitBreaker(tier.breakerName());
            var m = cb.getMetrics();
            return new CircuitBreakerInfo(cb.getName(), tier, stateOf(tier), Math.max(0, m.getFailureRate()),
                    Math.max(0, m.getSlowCallRate()), m.getNumberOfBufferedCalls(), m.getNumberOfFailedCalls(),
                    m.getNumberOfNotPermittedCalls());
        }).toList();
        return new CircuitBreakersResponse(infos);
    }

    public GuardEventsResponse guardEvents(int limit) {
        if (limit < 1 || limit > MAX_EVENTS) {
            throw new BadRequestException("INVALID_LIMIT", "limit must be between 1 and " + MAX_EVENTS);
        }
        return new GuardEventsResponse(repo.findByBlockedPromptInjectionTrueOrderByCreatedAtDesc(PageRequest.of(0, limit))
                .stream().map(l -> new GuardEvent(l.getTraceId(), l.getRuleTriggered(), l.getCreatedAt(), l.getPromptPreview()))
                .toList());
    }

    private double percentile(String provider, String model, Instant since, long served, double p) {
        if (served == 0) {
            return 0;
        }
        return repo.servedLatenciesForModel(provider, model, since, PageRequest.of(rankIndex(served, p), 1))
                .stream().findFirst().orElse(0L);
    }

    private String stateOf(LlmTier tier) {
        return invoker.hasEnabled(tier) ? breakers.circuitBreaker(tier.breakerName()).getState().name() : "DISABLED";
    }
}
