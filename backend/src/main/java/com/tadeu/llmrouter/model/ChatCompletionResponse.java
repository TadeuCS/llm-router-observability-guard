package com.tadeu.llmrouter.model;

import java.time.Instant;

public record ChatCompletionResponse(
        String traceId,
        String provider,
        String model,
        LlmTier tierUsed,
        String content,
        long latencyMs,
        double estimatedCostUsd,
        double finopsSavingsUsd,
        boolean fallbackTriggered,
        boolean piiRedacted,
        boolean cachedIdempotent,
        Instant timestamp
) {}
