package com.tadeu.llmrouter.model;

import java.util.Map;

public record MetricsSummaryResponse(
        long totalRequests,
        long blockedPromptInjections,
        long fallbackCount,
        double totalEstimatedCostUsd,
        double totalFinopsSavingsUsd,
        double p95LatencyMs,
        double dailyCostUsd,
        double dailyCostThresholdUsd,
        long p95LatencySlaMs,
        Map<String, String> circuitBreakerStates,
        Map<String, Long> requestsByTier
) {}
