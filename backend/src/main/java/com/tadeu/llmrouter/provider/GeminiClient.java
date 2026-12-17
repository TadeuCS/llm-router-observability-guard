package com.tadeu.llmrouter.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.tadeu.llmrouter.config.LlmRouterProperties.Tier0Config;
import com.tadeu.llmrouter.model.LlmTier;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

public class GeminiClient extends AbstractHttpClient {

    private final String apiKey;

    public GeminiClient(RestClient.Builder builder, Tier0Config cfg) {
        super(builder, LlmTier.TIER_0_COMPLEX, "gemini", cfg.geminiBaseUrl(), cfg.geminiModel(),
                cfg.geminiApiKey() != null && !cfg.geminiApiKey().isBlank());
        this.apiKey = cfg.geminiApiKey();
    }

    @Override
    public ProviderResult complete(String prompt) {
        // key goes in a header, not the query string, so it never appears in URLs or exception messages
        JsonNode r = post("/v1beta/models/" + model() + ":generateContent", h -> h.set("x-goog-api-key", apiKey),
                Map.of("contents", List.of(Map.of("parts", List.of(Map.of("text", prompt))))));
        return result(r.path("candidates").path(0).path("content").path("parts").path(0).path("text").asText(null),
                r.path("usageMetadata").path("promptTokenCount").asLong(0),
                r.path("usageMetadata").path("candidatesTokenCount").asLong(0));
    }
}
