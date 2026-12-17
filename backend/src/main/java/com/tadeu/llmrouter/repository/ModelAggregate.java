package com.tadeu.llmrouter.repository;

import com.tadeu.llmrouter.model.LlmTier;

public record ModelAggregate(String provider, String model, LlmTier tier, Long requests, Long errors,
                             Double totalCostUsd, Double savingsUsd) {}
