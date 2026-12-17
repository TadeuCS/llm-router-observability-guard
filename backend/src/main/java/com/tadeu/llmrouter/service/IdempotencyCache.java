package com.tadeu.llmrouter.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tadeu.llmrouter.config.LlmRouterProperties;
import com.tadeu.llmrouter.exception.IdempotencyKeyReusedException;
import com.tadeu.llmrouter.model.ChatCompletionRequest;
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
 * Replays a previous response for the same client and Idempotency-Key (or identical payload). The same key with a
 * different payload is rejected with 409 (never a replay of the first response, never a silent cache miss that
 * would run the request twice under one key).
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

    private record Entry(String fingerprint, ChatCompletionResponse response) {}

    /** Hash of the whole routing-relevant payload; guards against replaying a response for a different request. */
    public static String fingerprint(ChatCompletionRequest req) {
        return sha256(req.prompt() + "\0" + req.taskType() + "\0" + req.preferredTier() + "\0" + req.maxBudgetUsd());
    }

    /**
     * Hashed so prompts never appear in Redis keys; scoped per client so keys cannot leak across clients. Without an
     * Idempotency-Key the payload fingerprint is the key, so only identical requests share an entry.
     */
    public static String keyFor(String clientId, String idempotencyKey, String fingerprint) {
        String material = idempotencyKey != null ? "k\0" + idempotencyKey : "p\0" + fingerprint;
        return "idem:" + sha256(clientId + "\0" + material);
    }

    /** @throws IdempotencyKeyReusedException when the key exists but was first used with a different payload */
    public Optional<ChatCompletionResponse> find(String key, String fingerprint) {
        Entry entry;
        try {
            String json = redis.opsForValue().get(key);
            if (json == null) {
                return Optional.empty();
            }
            entry = mapper.readValue(json, Entry.class);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            log.warn("Discarding unreadable idempotency entry");
            return Optional.empty();
        } catch (RuntimeException e) {
            failOpen("read", e);
            return Optional.empty();
        }
        if (entry.fingerprint() == null || entry.response() == null) {
            log.warn("Discarding idempotency entry in legacy format");
            return Optional.empty();
        }
        if (!entry.fingerprint().equals(fingerprint)) {
            throw new IdempotencyKeyReusedException();
        }
        return Optional.of(entry.response());
    }

    public void store(String key, String fingerprint, ChatCompletionResponse response) {
        try {
            redis.opsForValue().set(key, mapper.writeValueAsString(new Entry(fingerprint, response)), ttl);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            log.warn("Could not serialize response for idempotency cache");
        } catch (RuntimeException e) {
            failOpen("write", e);
        }
    }

    private static String sha256(String material) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(material.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void failOpen(String op, RuntimeException e) {
        meters.counter("llm.cache.failopen").increment();
        log.warn("Idempotency cache {} failed open: {}", op, e.getClass().getSimpleName());
    }
}
