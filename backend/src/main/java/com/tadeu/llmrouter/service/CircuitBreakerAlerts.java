package com.tadeu.llmrouter.service;

import com.tadeu.llmrouter.model.LlmTier;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.springframework.stereotype.Component;

/** Registers the four tier breakers at startup and alerts (deduplicated) when one transitions to OPEN. */
@Component
public class CircuitBreakerAlerts {

    private final ObservabilityNotifierService notifier;
    private final AlertService alerts;

    public CircuitBreakerAlerts(CircuitBreakerRegistry registry, ObservabilityNotifierService notifier, AlertService alerts) {
        this.notifier = notifier;
        this.alerts = alerts;
        registry.getAllCircuitBreakers().forEach(this::attach);
        registry.getEventPublisher().onEntryAdded(e -> attach(e.getAddedEntry()));
        for (LlmTier tier : LlmTier.values()) {
            registry.circuitBreaker(tier.breakerName());
        }
    }

    private void attach(CircuitBreaker cb) {
        cb.getEventPublisher().onStateTransition(event -> {
            if (event.getStateTransition().getToState() == CircuitBreaker.State.OPEN) {
                alerts.dispatch("cb:" + cb.getName(),
                        () -> notifier.alertCircuitBreakerOpen(cb.getName(), "Failure rate reached the configured threshold"));
            }
        });
    }
}
