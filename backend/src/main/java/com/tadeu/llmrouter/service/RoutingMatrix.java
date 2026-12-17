package com.tadeu.llmrouter.service;

import com.tadeu.llmrouter.model.LlmTier;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.tadeu.llmrouter.model.LlmTier.*;

public final class RoutingMatrix {

    private static final List<LlmTier> FAST = List.of(TIER_1_FAST_FREE, TIER_2_CODE_FREE, TIER_3_LOCAL, TIER_0_COMPLEX);
    private static final List<LlmTier> CODE = List.of(TIER_2_CODE_FREE, TIER_1_FAST_FREE, TIER_3_LOCAL, TIER_0_COMPLEX);
    private static final List<LlmTier> COMPLEX = List.of(TIER_0_COMPLEX, TIER_1_FAST_FREE, TIER_2_CODE_FREE, TIER_3_LOCAL);
    private static final List<LlmTier> GENERAL = List.of(TIER_1_FAST_FREE, TIER_2_CODE_FREE, TIER_0_COMPLEX, TIER_3_LOCAL);

    private static final Map<String, List<LlmTier>> BY_TASK = Map.of(
            "classification", FAST, "extraction", FAST, "triage", FAST,
            "code", CODE, "summarization", CODE,
            "reasoning", COMPLEX, "review", COMPLEX);

    private RoutingMatrix() {}

    /** Unknown task types behave as "general". The preferred tier, when given, always goes first. */
    public static List<LlmTier> order(String taskType, LlmTier preferred) {
        List<LlmTier> base = BY_TASK.getOrDefault(taskType == null ? "general" : taskType, GENERAL);
        if (preferred == null) {
            return base;
        }
        List<LlmTier> order = new ArrayList<>(base);
        order.remove(preferred);
        order.add(0, preferred);
        return order;
    }
}
