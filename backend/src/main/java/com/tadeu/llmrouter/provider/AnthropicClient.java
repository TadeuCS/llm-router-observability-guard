package com.tadeu.llmrouter.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.tadeu.llmrouter.config.LlmRouterProperties.Tier0Config;
import com.tadeu.llmrouter.model.LlmTier;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

public class AnthropicClient extends AbstractHttpClient {

    private static final int MAX_TOKENS = 1024;

    private final String apiKey;

    public AnthropicClient(RestClient.Builder builder, Tier0Config cfg) {
        super(builder, LlmTier.TIER_0_COMPLEX, "anthropic", cfg.anthropicBaseUrl(), cfg.anthropicModel(),
                cfg.anthropicApiKey() != null && !cfg.anthropicApiKey().isBlank());
        this.apiKey = cfg.anthropicApiKey();
    }

    @Override
    public ProviderResult complete(String prompt) {
        JsonNode r = post("/v1/messages", h -> {
            h.set("x-api-key", apiKey);
            h.set("anthropic-version", "2023-06-01");
        }, Map.of("model", model(), "max_tokens", MAX_TOKENS,
                "messages", List.of(Map.of("role", "user", "content", prompt))));
        return result(r.path("content").path(0).path("text").asText(null),
                r.path("usage").path("input_tokens").asLong(0), r.path("usage").path("output_tokens").asLong(0));
    }
}
