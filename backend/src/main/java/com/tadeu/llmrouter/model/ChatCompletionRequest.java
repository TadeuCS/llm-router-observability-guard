package com.tadeu.llmrouter.model;

import jakarta.validation.constraints.NotBlank;

public record ChatCompletionRequest(
        @NotBlank(message = "Prompt must not be blank")
        String prompt,
        String taskType,
        LlmTier preferredTier,
        Double maxBudgetUsd
) {
    public ChatCompletionRequest {
        if (taskType == null || taskType.isBlank()) {
            taskType = "general";
        }
    }
}
