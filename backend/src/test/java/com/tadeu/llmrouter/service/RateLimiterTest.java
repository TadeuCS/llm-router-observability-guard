package com.tadeu.llmrouter.service;

import com.tadeu.llmrouter.TestFixtures;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.DefaultTypedTuple;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("Rate limit com janela deslizante")
class RateLimiterTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ZSetOperations<String, String> zset = mock(ZSetOperations.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private RateLimiter limiter;

    @BeforeEach
    void setUp() {
        when(redis.opsForZSet()).thenReturn(zset);
        limiter = new RateLimiter(redis, TestFixtures.properties(), Clock.fixed(NOW, ZoneOffset.UTC), meters);
    }

    @Test
    @DisplayName("permite abaixo do limite, registra a requisição e renova o TTL da chave")
    void allowsUnderLimit() {
        when(zset.zCard("rl:c1")).thenReturn(2L);

        RateLimiter.Decision d = limiter.check("c1");

        assertThat(d.allowed()).isTrue();
        verify(zset).removeRangeByScore("rl:c1", 0, NOW.toEpochMilli() - 60_000);
        verify(zset).add(eq("rl:c1"), anyString(), eq((double) NOW.toEpochMilli()));
        verify(redis).expire("rl:c1", Duration.ofSeconds(60));
    }

    @Test
    @DisplayName("bloqueia no limite e informa Retry-After até a requisição mais antiga sair da janela")
    void deniesAtLimitWithRetryAfter() {
        when(zset.zCard("rl:c1")).thenReturn(3L);
        when(zset.rangeWithScores("rl:c1", 0, 0))
                .thenReturn(Set.of(new DefaultTypedTuple<>("x", (double) NOW.minusSeconds(45).toEpochMilli())));

        RateLimiter.Decision d = limiter.check("c1");

        assertThat(d.allowed()).isFalse();
        assertThat(d.retryAfterSeconds()).isEqualTo(15);
        verify(zset, never()).add(anyString(), anyString(), anyDouble());
    }

    @Test
    @DisplayName("Retry-After nunca é menor que 1 segundo")
    void retryAfterIsAtLeastOne() {
        when(zset.zCard("rl:c1")).thenReturn(3L);
        when(zset.rangeWithScores("rl:c1", 0, 0)).thenReturn(Set.of());

        assertThat(limiter.check("c1").retryAfterSeconds()).isEqualTo(1);
    }

    @Test
    @DisplayName("Redis indisponível é fail-open: permite e incrementa a métrica")
    void redisFailureIsFailOpen() {
        when(zset.zCard(anyString())).thenThrow(new RuntimeException("redis down"));

        assertThat(limiter.check("c1").allowed()).isTrue();
        assertThat(meters.counter("llm.ratelimit.failopen").count()).isEqualTo(1.0);
    }
}
