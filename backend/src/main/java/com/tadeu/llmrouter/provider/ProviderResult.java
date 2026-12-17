package com.tadeu.llmrouter.provider;

/** Token counts are 0 when the provider does not report usage. */
public record ProviderResult(String provider, String model, String content, long inputTokens, long outputTokens) {}
