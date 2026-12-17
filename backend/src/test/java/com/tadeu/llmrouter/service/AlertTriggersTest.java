package com.tadeu.llmrouter.service;

import com.tadeu.llmrouter.TestFixtures;
import com.tadeu.llmrouter.model.MetricsSummaryResponse;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("Gatilhos de alerta")
class AlertTriggersTest {

    private final ObservabilityNotifierService notifier = mock(ObservabilityNotifierService.class);
    private final MetricsService metrics = mock(MetricsService.class);
    private final AlertService alerts = new AlertService(TestFixtures.properties(),
            Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC), Runnable::run, new SimpleMeterRegistry());

    @Test
    @DisplayName("SlaMonitor alerta custo diário acima do threshold e p95 acima do SLA, uma vez por janela")
    void slaMonitorAlertsOncePerWindow() {
        when(metrics.summary()).thenReturn(summary(6.0, 3000));
        SlaMonitor monitor = new SlaMonitor(metrics, notifier, alerts);

        monitor.check();
        monitor.check();

        verify(notifier, times(1)).alertDailyCostThreshold(6.0, 5.0);
        verify(notifier, times(1)).alertP95LatencyExceeded(3000.0, 2500);
    }

    @Test
    @DisplayName("SlaMonitor não alerta dentro dos limites e engole falhas de leitura")
    void slaMonitorQuietWhenHealthy() {
        when(metrics.summary()).thenReturn(summary(1.0, 100)).thenThrow(new RuntimeException("db down"));
        SlaMonitor monitor = new SlaMonitor(metrics, notifier, alerts);

        monitor.check();
        monitor.check();

        verify(notifier, never()).alertDailyCostThreshold(org.mockito.ArgumentMatchers.anyDouble(), org.mockito.ArgumentMatchers.anyDouble());
        verify(notifier, never()).alertP95LatencyExceeded(org.mockito.ArgumentMatchers.anyDouble(), org.mockito.ArgumentMatchers.anyLong());
    }

    @Test
    @DisplayName("listener alerta quando um circuit breaker abre, e só nessa transição")
    void alertsWhenBreakerOpens() {
        CircuitBreakerRegistry registry = CircuitBreakerRegistry.ofDefaults();
        new CircuitBreakerAlerts(registry, notifier, alerts);

        registry.circuitBreaker("tier1").transitionToOpenState();
        registry.circuitBreaker("tier1").transitionToHalfOpenState();
        registry.circuitBreaker("tier1").transitionToClosedState();

        verify(notifier, times(1)).alertCircuitBreakerOpen(org.mockito.ArgumentMatchers.eq("tier1"), anyString());
    }

    @Test
    @DisplayName("breakers dos 4 tiers são pré-registrados no startup")
    void preRegistersTierBreakers() {
        CircuitBreakerRegistry registry = CircuitBreakerRegistry.ofDefaults();
        new CircuitBreakerAlerts(registry, notifier, alerts);

        org.assertj.core.api.Assertions.assertThat(registry.getAllCircuitBreakers()).extracting(b -> b.getName())
                .containsExactlyInAnyOrder("tier0", "tier1", "tier2", "tier3");
    }

    private static MetricsSummaryResponse summary(double daily, double p95) {
        return new MetricsSummaryResponse(1, 0, 0, 0, 0, p95, daily, 5.0, 2500, Map.of(), Map.of());
    }
}
