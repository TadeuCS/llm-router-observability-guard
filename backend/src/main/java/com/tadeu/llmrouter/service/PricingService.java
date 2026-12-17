package com.tadeu.llmrouter.service;

import com.tadeu.llmrouter.config.LlmRouterProperties;
import com.tadeu.llmrouter.config.LlmRouterProperties.ModelPrice;
import com.tadeu.llmrouter.model.LlmTier;
import org.springframework.stereotype.Service;

import java.util.Map;

/** Cost and FinOps savings from the configurable price table (USD per 1M tokens; absent model = free). */
@Service
public class PricingService {

    private static final double MILLION = 1_000_000.0;
    private static final int CHARS_PER_TOKEN = 4;

    private final Map<String, ModelPrice> models;
    private final ModelPrice tier0Reference;

    public PricingService(LlmRouterProperties props) {
        this.models = props.pricing().models() == null ? Map.of() : props.pricing().models();
        this.tier0Reference = props.pricing().tier0Reference();
    }

    public double cost(String model, long inputTokens, long outputTokens) {
        return price(models.get(model), inputTokens, outputTokens);
    }

    /** What Tier 0 would have cost minus what was actually paid; never negative, zero for Tier 0 itself. */
    public double savings(LlmTier tier, double actualCostUsd, long inputTokens, long outputTokens) {
        if (tier == LlmTier.TIER_0_COMPLEX) {
            return 0;
        }
        return Math.max(0, price(tier0Reference, inputTokens, outputTokens) - actualCostUsd);
    }

    public static long estimateTokens(String text) {
        return text == null ? 0 : (text.length() + CHARS_PER_TOKEN - 1) / CHARS_PER_TOKEN;
    }

    private static double price(ModelPrice p, long in, long out) {
        return p == null ? 0 : (in * p.inputPerMtokUsd() + out * p.outputPerMtokUsd()) / MILLION;
    }
}
