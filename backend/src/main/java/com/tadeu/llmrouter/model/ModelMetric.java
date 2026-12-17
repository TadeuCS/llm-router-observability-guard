package com.tadeu.llmrouter.model;

public record ModelMetric(String provider, String model, LlmTier tier, long requests, long errors,
                          double p50LatencyMs, double p95LatencyMs, double totalCostUsd, double savingsUsd) {}
