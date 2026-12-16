package com.tadeu.llmrouter.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "llm.router")
public record LlmRouterProperties(
        long idempotencyTtlSeconds,
        double dailyCostThresholdUsd,
        long p95LatencySlaMs,
        Tier0Config tier0,
        Tier1Config tier1,
        Tier2Config tier2,
        Tier3Config tier3,
        ObservabilityConfig observability
) {
    public record Tier0Config(
            String anthropicApiKey,
            String geminiApiKey,
            String anthropicModel,
            String geminiModel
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
