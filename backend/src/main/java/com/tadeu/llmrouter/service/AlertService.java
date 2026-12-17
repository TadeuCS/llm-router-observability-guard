package com.tadeu.llmrouter.service;

import com.tadeu.llmrouter.config.LlmRouterProperties;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/**
 * Runs notifications off the request thread and drops repeats of the same alert key inside the dedupe window.
 * A failing (or rejected) notification is logged by class and counted, and never reaches the caller.
 */
@Service
public class AlertService {

    private static final Logger log = LoggerFactory.getLogger(AlertService.class);

    private final Map<String, Instant> lastSent = new ConcurrentHashMap<>();
    private final Duration window;
    private final Clock clock;
    private final Executor executor;
    private final MeterRegistry meters;

    public AlertService(LlmRouterProperties props, Clock clock, @Qualifier("alertExecutor") Executor executor, MeterRegistry meters) {
        this.window = Duration.ofSeconds(props.alerts().dedupeSeconds());
        this.clock = clock;
        this.executor = executor;
        this.meters = meters;
    }

    /** @param dedupeKey alerts sharing a key are sent at most once per window; null means never deduplicated */
    public void dispatch(String dedupeKey, Runnable task) {
        if (dedupeKey != null && !acquire(dedupeKey)) {
            meters.counter("llm.alerts.deduped").increment();
            return;
        }
        try {
            executor.execute(() -> run(task));
        } catch (RuntimeException e) {
            failed(e);
        }
    }

    private boolean acquire(String key) {
        Instant now = clock.instant();
        boolean[] acquired = {false};
        lastSent.compute(key, (k, prev) -> {
            if (prev == null || !now.isBefore(prev.plus(window))) {
                acquired[0] = true;
                return now;
            }
            return prev;
        });
        return acquired[0];
    }

    private void run(Runnable task) {
        try {
            task.run();
        } catch (RuntimeException e) {
            failed(e);
        }
    }

    private void failed(RuntimeException e) {
        meters.counter("llm.notification.failures").increment();
        log.warn("Notification failed: {}", e.getClass().getSimpleName());
    }
}
