package com.tadeu.llmrouter.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record ChatCompletionRequest(
        @NotBlank(message = "Prompt must not be blank")
        String prompt,
        @Size(max = 32, message = "taskType must have at most 32 characters")
        String taskType,
        LlmTier preferredTier,
        @PositiveOrZero(message = "maxBudgetUsd must not be negative")
        Double maxBudgetUsd
) {
    public ChatCompletionRequest {
        if (taskType == null || taskType.isBlank()) {
            taskType = "general";
        }
    }
}
