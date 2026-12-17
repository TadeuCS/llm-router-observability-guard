package com.tadeu.llmrouter.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tadeu.llmrouter.config.LlmRouterProperties;
import com.tadeu.llmrouter.model.ChatCompletionResponse;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Optional;

/**
 * Replays a previous response for the same client and Idempotency-Key (or same prompt + taskType).
 * Fail-open: a Redis outage degrades to "no cache" (counter {@code llm.cache.failopen}), never to an error.
 */
@Service
public class IdempotencyCache {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyCache.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;
    private final Duration ttl;
    private final MeterRegistry meters;

    public IdempotencyCache(StringRedisTemplate redis, ObjectMapper mapper, LlmRouterProperties props, MeterRegistry meters) {
        this.redis = redis;
        this.mapper = mapper;
        this.ttl = Duration.ofSeconds(props.idempotencyTtlSeconds());
        this.meters = meters;
    }

    /** Hashed so prompts never appear in Redis keys; scoped per client so keys cannot leak across clients. */
    public static String keyFor(String clientId, String idempotencyKey, String prompt, String taskType) {
        String material = idempotencyKey != null
                ? "k\0" + idempotencyKey
                : "p\0" + taskType + "\0" + prompt;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((clientId + "\0" + material).getBytes(StandardCharsets.UTF_8));
            return "idem:" + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public Optional<ChatCompletionResponse> find(String key) {
        try {
            String json = redis.opsForValue().get(key);
            return json == null ? Optional.empty() : Optional.of(mapper.readValue(json, ChatCompletionResponse.class));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            log.warn("Discarding unreadable idempotency entry");
            return Optional.empty();
        } catch (RuntimeException e) {
            failOpen("read", e);
            return Optional.empty();
        }
    }

    public void store(String key, ChatCompletionResponse response) {
        try {
            redis.opsForValue().set(key, mapper.writeValueAsString(response), ttl);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            log.warn("Could not serialize response for idempotency cache");
        } catch (RuntimeException e) {
            failOpen("write", e);
        }
    }

    private void failOpen(String op, RuntimeException e) {
        meters.counter("llm.cache.failopen").increment();
        log.warn("Idempotency cache {} failed open: {}", op, e.getClass().getSimpleName());
    }
}
