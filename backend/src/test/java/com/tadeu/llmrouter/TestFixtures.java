package com.tadeu.llmrouter;

import com.tadeu.llmrouter.config.LlmRouterProperties;
import com.tadeu.llmrouter.config.LlmRouterProperties.*;

import java.util.List;
import java.util.Map;

public final class TestFixtures {

    private TestFixtures() {}

    public static LlmRouterProperties properties() {
        return new LlmRouterProperties(
                3600, 5.0, 2500, 16384,
                new RateLimitConfig(3, 60),
                new HttpConfig(1000, 1000),
                new AlertsConfig(900, 60),
                new PricingConfig(
                        Map.of("claude-test", new ModelPrice(3.0, 15.0)),
                        new ModelPrice(3.0, 15.0)),
                new Tier0Config("ak", "gk", "claude-test", "gemini-test",
                        "https://anthropic.test", "https://gemini.test"),
                new Tier1Config("gsk", "https://groq.test/openai/v1", "llama-test"),
                new Tier2Config("ork", "https://openrouter.test/api/v1", List.of("m1:free", "m2:free")),
                new Tier3Config(true, "http://local.test:11434", "qwen-local"),
                new ObservabilityConfig("ls", "https://smith.test/runs", "proj", "https://discord.test/hook/secret"),
                List.of("10.0.0.0/8"), java.time.Duration.ofHours(24));
    }
}
