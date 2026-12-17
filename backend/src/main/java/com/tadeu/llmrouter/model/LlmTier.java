package com.tadeu.llmrouter.model;

public enum LlmTier {
    TIER_0_COMPLEX("Tier 0 - Complex (Claude/Gemini)"),
    TIER_1_FAST_FREE("Tier 1 - Fast Free (Groq)"),
    TIER_2_CODE_FREE("Tier 2 - Code/General Free (OpenRouter)"),
    TIER_3_LOCAL("Tier 3 - Local (Ollama/vLLM)");

    private final String description;

    LlmTier(String description) {
        this.description = description;
    }

    public String getDescription() {
        return description;
    }

    /** Name of the Resilience4j circuit breaker for this tier (tier0..tier3). */
    public String breakerName() {
        return "tier" + ordinal();
    }
}
