package com.tadeu.llmrouter.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.tadeu.llmrouter.TestFixtures;
import com.tadeu.llmrouter.exception.IdempotencyKeyReusedException;
import com.tadeu.llmrouter.model.ChatCompletionRequest;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
        cache.store("k1", "fp", r);
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(ops).set(anyString(), json.capture(), org.mockito.ArgumentMatchers.eq(Duration.ofSeconds(3600)));
        when(ops.get("k1")).thenReturn(json.getValue());

        Optional<ChatCompletionResponse> found = cache.find("k1", "fp");

        assertThat(found).contains(r);
    }

    @Test
    @DisplayName("miss retorna vazio")
    void missReturnsEmpty() {
        assertThat(cache.find("nada", "fp")).isEmpty();
    }

    @Test
    @DisplayName("JSON inválido no cache é tratado como miss")
    void corruptEntryIsMiss() {
        when(ops.get("k")).thenReturn("{nao-json");

        assertThat(cache.find("k", "fp")).isEmpty();
    }

    @Test
    @DisplayName("falha do Redis é fail-open: leitura vira miss, escrita é ignorada, e a métrica conta")
    void redisFailureIsFailOpen() {
        when(ops.get(anyString())).thenThrow(new RuntimeException("redis down"));
        org.mockito.Mockito.doThrow(new RuntimeException("redis down")).when(ops).set(anyString(), anyString(), any(Duration.class));

        assertThat(cache.find("k", "fp")).isEmpty();
        cache.store("k", "fp", response());

        assertThat(meters.counter("llm.cache.failopen").count()).isEqualTo(2.0);
    }

    @Test
    @DisplayName("chave é hash e depende do cliente; Idempotency-Key tem precedência sobre o payload")
    void keyIsHashedAndScopedPerClient() {
        String fp = IdempotencyCache.fingerprint(new ChatCompletionRequest("meu segredo", "general", null, null));
        String a = IdempotencyCache.keyFor("c1", null, fp);
        assertThat(a).startsWith("idem:").doesNotContain("segredo");
        assertThat(a).isEqualTo(IdempotencyCache.keyFor("c1", null, fp));
        assertThat(a).isNotEqualTo(IdempotencyCache.keyFor("c2", null, fp));
        assertThat(IdempotencyCache.keyFor("c1", "abc", "fp1")).isEqualTo(IdempotencyCache.keyFor("c1", "abc", "fp2"));
        assertThat(IdempotencyCache.keyFor("c1", "abc", "fp1")).isNotEqualTo(IdempotencyCache.keyFor("c2", "abc", "fp1"));
    }

    @Test
    @DisplayName("fingerprint muda com prompt, taskType, preferredTier e orçamento")
    void fingerprintCoversWholePayload() {
        var base = new ChatCompletionRequest("p", "general", null, null);
        String fp = IdempotencyCache.fingerprint(base);

        assertThat(fp).isEqualTo(IdempotencyCache.fingerprint(new ChatCompletionRequest("p", "general", null, null)));
        assertThat(fp).isNotEqualTo(IdempotencyCache.fingerprint(new ChatCompletionRequest("q", "general", null, null)));
        assertThat(fp).isNotEqualTo(IdempotencyCache.fingerprint(new ChatCompletionRequest("p", "code", null, null)));
        assertThat(fp).isNotEqualTo(IdempotencyCache.fingerprint(new ChatCompletionRequest("p", "general", LlmTier.TIER_3_LOCAL, null)));
        assertThat(fp).isNotEqualTo(IdempotencyCache.fingerprint(new ChatCompletionRequest("p", "general", null, 0.5)));
    }

    @Test
    @DisplayName("mesma chave com payload diferente lança IdempotencyKeyReusedException e nunca devolve a primeira resposta")
    void sameKeyDifferentPayloadIsRejected() {
        cache.store("k1", "fp-a", response());
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(ops).set(anyString(), json.capture(), any(Duration.class));
        when(ops.get("k1")).thenReturn(json.getValue());

        assertThat(cache.find("k1", "fp-a")).isPresent();
        assertThatThrownBy(() -> cache.find("k1", "fp-b")).isInstanceOf(IdempotencyKeyReusedException.class);
    }

    @Test
    @DisplayName("entrada em formato antigo (sem fingerprint) é descartada como miss")
    void legacyEntryIsMiss() throws Exception {
        when(ops.get("k")).thenReturn(new ObjectMapper().registerModule(new JavaTimeModule()).writeValueAsString(response()));

        assertThat(cache.find("k", "fp")).isEmpty();
    }

    private static ChatCompletionResponse response() {
        return new ChatCompletionResponse("t", "groq", "llama", LlmTier.TIER_1_FAST_FREE, "ola", 12, 0.0, 0.01,
                false, false, false, Instant.parse("2026-01-01T00:00:00Z"));
    }
}
