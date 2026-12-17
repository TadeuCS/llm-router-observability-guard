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
) {
    /** The same response replayed from the idempotency cache: no provider call, so no cost and no savings. */
    public ChatCompletionResponse asCached() {
        return new ChatCompletionResponse(traceId, provider, model, tierUsed, content, latencyMs, 0, 0,
                fallbackTriggered, piiRedacted, true, timestamp);
    }
}
