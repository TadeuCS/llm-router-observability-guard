package com.tadeu.llmrouter.service;

import com.tadeu.llmrouter.TestFixtures;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Despacho de alertas com deduplicação")
class AlertServiceTest {

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final MutableClock clock = new MutableClock();
    private final AlertService alerts = new AlertService(TestFixtures.properties(), clock, Runnable::run, meters);

    @Test
    @DisplayName("não repete o mesmo alerta dentro da janela e libera depois dela")
    void dedupesWithinWindow() {
        AtomicInteger sent = new AtomicInteger();

        alerts.dispatch("cb:tier1", sent::incrementAndGet);
        alerts.dispatch("cb:tier1", sent::incrementAndGet);
        alerts.dispatch("cb:tier2", sent::incrementAndGet);
        clock.now = clock.now.plusSeconds(901);
        alerts.dispatch("cb:tier1", sent::incrementAndGet);

        assertThat(sent.get()).isEqualTo(3);
        assertThat(meters.counter("llm.alerts.deduped").count()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("chave nula nunca é deduplicada")
    void nullKeyIsNeverDeduped() {
        AtomicInteger sent = new AtomicInteger();

        alerts.dispatch(null, sent::incrementAndGet);
        alerts.dispatch(null, sent::incrementAndGet);

        assertThat(sent.get()).isEqualTo(2);
    }

    @Test
    @DisplayName("falha de notificação não propaga e é contada")
    void failureNeverPropagates() {
        alerts.dispatch("x", () -> { throw new IllegalStateException("discord down"); });

        assertThat(meters.counter("llm.notification.failures").count()).isEqualTo(1.0);
    }

    static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        @Override public java.time.ZoneId getZone() { return ZoneId.of("UTC"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
