package com.tadeu.llmrouter.service;

import com.tadeu.llmrouter.config.LlmRouterProperties;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

/**
 * Sliding window per client on a Redis ZSET (score = request time in ms). The check-then-add is not atomic, so
 * concurrent bursts can overshoot the limit by a few requests (acceptable for abuse protection; use a Lua script
 * if exact enforcement is needed). Fail-open: if Redis is down the request is allowed, the failure is logged and
 * counted in {@code llm.ratelimit.failopen}; availability of the router wins over strict throttling.
 */
@Service
public class RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);

    public record Decision(boolean allowed, long retryAfterSeconds) {}

    private final StringRedisTemplate redis;
    private final Clock clock;
    private final MeterRegistry meters;
    private final int maxRequests;
    private final long windowMs;

    public RateLimiter(StringRedisTemplate redis, LlmRouterProperties props, Clock clock, MeterRegistry meters) {
        this.redis = redis;
        this.clock = clock;
        this.meters = meters;
        this.maxRequests = props.rateLimit().maxRequests();
        this.windowMs = props.rateLimit().windowSeconds() * 1000;
    }

    public Decision check(String clientId) {
        String key = "rl:" + clientId;
        long now = clock.millis();
        try {
            var zset = redis.opsForZSet();
            zset.removeRangeByScore(key, 0, now - windowMs);
            Long count = zset.zCard(key);
            if (count != null && count >= maxRequests) {
                return new Decision(false, retryAfter(key, now));
            }
            zset.add(key, now + ":" + UUID.randomUUID(), now);
            redis.expire(key, Duration.ofMillis(windowMs));
            return new Decision(true, 0);
        } catch (RuntimeException e) {
            meters.counter("llm.ratelimit.failopen").increment();
            log.warn("Rate limiter failed open: {}", e.getClass().getSimpleName());
            return new Decision(true, 0);
        }
    }

    private long retryAfter(String key, long now) {
        var oldest = redis.opsForZSet().rangeWithScores(key, 0, 0);
        if (oldest == null || oldest.isEmpty() || oldest.iterator().next().getScore() == null) {
            return 1;
        }
        double freeAtMs = oldest.iterator().next().getScore() + windowMs;
        return Math.max(1, (long) Math.ceil((freeAtMs - now) / 1000.0));
    }
}
