package com.tadeu.llmrouter.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.tadeu.llmrouter.model.LlmTier;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

/** Groq, OpenRouter and local Ollama/vLLM all speak the OpenAI chat-completions dialect. */
public class OpenAiCompatibleClient extends AbstractHttpClient {

    private final String path;
    private final String apiKey;

    public OpenAiCompatibleClient(RestClient.Builder builder, LlmTier tier, String provider, String baseUrl,
                                  String path, String apiKey, String model, boolean enabled) {
        super(builder, tier, provider, baseUrl, model, enabled);
        this.path = path;
        this.apiKey = apiKey;
    }

    @Override
    public ProviderResult complete(String prompt) {
        JsonNode r = post(path, h -> {
            if (apiKey != null && !apiKey.isBlank()) {
                h.setBearerAuth(apiKey);
            }
        }, Map.of("model", model(), "messages", List.of(Map.of("role", "user", "content", prompt))));
        return result(r.path("choices").path(0).path("message").path("content").asText(null),
                r.path("usage").path("prompt_tokens").asLong(0), r.path("usage").path("completion_tokens").asLong(0));
    }
}
