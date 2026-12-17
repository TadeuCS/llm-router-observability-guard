package com.tadeu.llmrouter.service;

import com.tadeu.llmrouter.model.MetricsSummaryResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/** Periodic check of daily cost and p95 latency against their limits; alerts are deduplicated by AlertService. */
@Component
public class SlaMonitor {

    private static final Logger log = LoggerFactory.getLogger(SlaMonitor.class);

    private final MetricsService metrics;
    private final ObservabilityNotifierService notifier;
    private final AlertService alerts;

    public SlaMonitor(MetricsService metrics, ObservabilityNotifierService notifier, AlertService alerts) {
        this.metrics = metrics;
        this.notifier = notifier;
        this.alerts = alerts;
    }

    @Scheduled(fixedDelayString = "${llm.router.alerts.check-interval-seconds:60}",
            initialDelayString = "${llm.router.alerts.check-interval-seconds:60}", timeUnit = TimeUnit.SECONDS)
    public void check() {
        try {
            MetricsSummaryResponse s = metrics.summary();
            if (s.dailyCostUsd() > s.dailyCostThresholdUsd()) {
                alerts.dispatch("cost", () -> notifier.alertDailyCostThreshold(s.dailyCostUsd(), s.dailyCostThresholdUsd()));
            }
            if (s.p95LatencyMs() > s.p95LatencySlaMs()) {
                alerts.dispatch("p95", () -> notifier.alertP95LatencyExceeded(s.p95LatencyMs(), s.p95LatencySlaMs()));
            }
        } catch (RuntimeException e) {
            log.warn("SLA check failed: {}", e.getClass().getSimpleName());
        }
    }
}
