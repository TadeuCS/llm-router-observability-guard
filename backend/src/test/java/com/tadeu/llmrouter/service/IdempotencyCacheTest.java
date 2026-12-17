package com.tadeu.llmrouter.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.tadeu.llmrouter.TestFixtures;
import com.tadeu.llmrouter.model.ChatCompletionResponse;
import com.tadeu.llmrouter.model.LlmTier;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

@DisplayName("Cache de idempotência (Redis)")
class IdempotencyCacheTest {

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> ops = mock(ValueOperations.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private IdempotencyCache cache;

    @BeforeEach
    void setUp() {
        when(redis.opsForValue()).thenReturn(ops);
        cache = new IdempotencyCache(redis, new ObjectMapper().registerModule(new JavaTimeModule()), TestFixtures.properties(), meters);
    }

    @Test
    @DisplayName("grava com TTL configurado e lê de volta a mesma resposta")
    void storesWithTtlAndReadsBack() {
        ChatCompletionResponse r = response();
        cache.store("k1", r);
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(ops).set(anyString(), json.capture(), org.mockito.ArgumentMatchers.eq(Duration.ofSeconds(3600)));
        when(ops.get("k1")).thenReturn(json.getValue());

        Optional<ChatCompletionResponse> found = cache.find("k1");

        assertThat(found).contains(r);
    }

    @Test
    @DisplayName("miss retorna vazio")
    void missReturnsEmpty() {
        assertThat(cache.find("nada")).isEmpty();
    }

    @Test
    @DisplayName("JSON inválido no cache é tratado como miss")
    void corruptEntryIsMiss() {
        when(ops.get("k")).thenReturn("{nao-json");

        assertThat(cache.find("k")).isEmpty();
    }

    @Test
    @DisplayName("falha do Redis é fail-open: leitura vira miss, escrita é ignorada, e a métrica conta")
    void redisFailureIsFailOpen() {
        when(ops.get(anyString())).thenThrow(new RuntimeException("redis down"));
        org.mockito.Mockito.doThrow(new RuntimeException("redis down")).when(ops).set(anyString(), anyString(), any(Duration.class));

        assertThat(cache.find("k")).isEmpty();
        cache.store("k", response());

        assertThat(meters.counter("llm.cache.failopen").count()).isEqualTo(2.0);
    }

    @Test
    @DisplayName("chave é hash e depende do cliente; Idempotency-Key tem precedência sobre prompt")
    void keyIsHashedAndScopedPerClient() {
        String a = IdempotencyCache.keyFor("c1", null, "meu segredo", "general");
        assertThat(a).startsWith("idem:").doesNotContain("segredo");
        assertThat(a).isEqualTo(IdempotencyCache.keyFor("c1", null, "meu segredo", "general"));
        assertThat(a).isNotEqualTo(IdempotencyCache.keyFor("c2", null, "meu segredo", "general"));
        assertThat(a).isNotEqualTo(IdempotencyCache.keyFor("c1", null, "meu segredo", "code"));
        assertThat(IdempotencyCache.keyFor("c1", "abc", "p1", "general")).isEqualTo(IdempotencyCache.keyFor("c1", "abc", "p2", "code"));
    }

    private static ChatCompletionResponse response() {
        return new ChatCompletionResponse("t", "groq", "llama", LlmTier.TIER_1_FAST_FREE, "ola", 12, 0.0, 0.01,
                false, false, false, Instant.parse("2026-01-01T00:00:00Z"));
    }
}
