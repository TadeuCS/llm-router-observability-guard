package com.tadeu.llmrouter.provider;

import com.tadeu.llmrouter.config.LlmRouterProperties;
import com.tadeu.llmrouter.model.LlmTier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;

@Configuration
public class ProviderConfig {

    /** Order inside a tier is the in-tier fallback order (Tier 2 follows the configured model list). */
    @Bean
    public List<LlmProviderClient> providerClients(RestClient.Builder builder, LlmRouterProperties props) {
        List<LlmProviderClient> clients = new ArrayList<>();
        clients.add(new AnthropicClient(builder, props.tier0()));
        clients.add(new GeminiClient(builder, props.tier0()));
        var t1 = props.tier1();
        clients.add(new OpenAiCompatibleClient(builder, LlmTier.TIER_1_FAST_FREE, "groq", t1.groqBaseUrl(),
                "/chat/completions", t1.groqApiKey(), t1.groqModel(), hasText(t1.groqApiKey())));
        var t2 = props.tier2();
        for (String model : t2.models()) {
            clients.add(new OpenAiCompatibleClient(builder, LlmTier.TIER_2_CODE_FREE, "openrouter", t2.openrouterBaseUrl(),
                    "/chat/completions", t2.openrouterApiKey(), model, hasText(t2.openrouterApiKey())));
        }
        var t3 = props.tier3();
        clients.add(new OpenAiCompatibleClient(builder, LlmTier.TIER_3_LOCAL, "local", t3.localBaseUrl(),
                "/v1/chat/completions", null, t3.localModel(), t3.localEnabled()));
        return List.copyOf(clients);
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }
}
