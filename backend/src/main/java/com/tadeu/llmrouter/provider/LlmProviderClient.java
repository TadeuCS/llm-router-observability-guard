package com.tadeu.llmrouter.provider;

import com.tadeu.llmrouter.model.LlmTier;

/** One concrete provider/model pair belonging to a tier. */
public interface LlmProviderClient {

    LlmTier tier();

    String provider();

    String model();

    /** False when the API key is missing or the tier is switched off; such clients are skipped, not failed. */
    boolean enabled();

    /** @throws ProviderException on any failure; {@link ProviderException#isRetryable()} tells whether to retry. */
    ProviderResult complete(String prompt);
}
