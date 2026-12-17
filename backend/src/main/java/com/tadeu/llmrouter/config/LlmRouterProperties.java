package com.tadeu.llmrouter.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;
import java.util.Map;

@ConfigurationProperties(prefix = "llm.router")
public record LlmRouterProperties(
        long idempotencyTtlSeconds,
        double dailyCostThresholdUsd,
        long p95LatencySlaMs,
        @DefaultValue("16384") int maxPromptBytes,
        @DefaultValue RateLimitConfig rateLimit,
        @DefaultValue HttpConfig http,
        @DefaultValue AlertsConfig alerts,
        @DefaultValue PricingConfig pricing,
        Tier0Config tier0,
        Tier1Config tier1,
        Tier2Config tier2,
        Tier3Config tier3,
        ObservabilityConfig observability,
        /** IPs/CIDRs of reverse proxies whose X-Forwarded-For is trusted (empty = never trust the header). */
        @DefaultValue List<String> trustedProxies,
        /** Window of the summary p95 and of the SLA monitor (bounded scan on idx_audit_created_at). */
        @DefaultValue("24h") Duration metricsWindow
) {
    public record RateLimitConfig(
            @DefaultValue("60") int maxRequests,
            @DefaultValue("60") long windowSeconds
    ) {}

    public record HttpConfig(
            @DefaultValue("3000") int connectTimeoutMs,
            @DefaultValue("30000") int readTimeoutMs
    ) {}

    public record AlertsConfig(
            @DefaultValue("900") long dedupeSeconds,
            @DefaultValue("60") long checkIntervalSeconds
    ) {}

    /** Prices are USD per one million tokens. Models absent from the map are free. */
    public record PricingConfig(
            Map<String, ModelPrice> models,
            @DefaultValue ModelPrice tier0Reference
    ) {}

    public record ModelPrice(
            @DefaultValue("3.0") double inputPerMtokUsd,
            @DefaultValue("15.0") double outputPerMtokUsd
    ) {}

    public record Tier0Config(
            String anthropicApiKey,
            String geminiApiKey,
            String anthropicModel,
            String geminiModel,
            @DefaultValue("https://api.anthropic.com") String anthropicBaseUrl,
            @DefaultValue("https://generativelanguage.googleapis.com") String geminiBaseUrl
    ) {}

    public record Tier1Config(
            String groqApiKey,
            String groqBaseUrl,
            String groqModel
    ) {}

    public record Tier2Config(
            String openrouterApiKey,
            String openrouterBaseUrl,
            List<String> models
    ) {}

    public record Tier3Config(
            boolean localEnabled,
            String localBaseUrl,
            String localModel
    ) {}

    public record ObservabilityConfig(
            String langsmithApiKey,
            String langsmithEndpoint,
            String langsmithProject,
            String discordWebhookUrl
    ) {}
}
