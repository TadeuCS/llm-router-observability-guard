package com.tadeu.llmrouter.model;

public record CircuitBreakerInfo(String name, LlmTier tier, String state, double failureRate, double slowCallRate,
                                 int bufferedCalls, int failedCalls, long notPermittedCalls) {}
