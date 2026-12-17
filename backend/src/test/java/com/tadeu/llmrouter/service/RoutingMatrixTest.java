package com.tadeu.llmrouter.service;

import com.tadeu.llmrouter.model.LlmTier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.tadeu.llmrouter.model.LlmTier.*;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Matriz de roteamento")
class RoutingMatrixTest {

    @Test
    @DisplayName("classification, extraction e triage priorizam o Tier 1")
    void fastTasksPreferTier1() {
        for (String t : new String[]{"classification", "extraction", "triage"}) {
            assertThat(RoutingMatrix.order(t, null)).containsExactly(TIER_1_FAST_FREE, TIER_2_CODE_FREE, TIER_3_LOCAL, TIER_0_COMPLEX);
        }
    }

    @Test
    @DisplayName("code e summarization priorizam o Tier 2")
    void codeTasksPreferTier2() {
        for (String t : new String[]{"code", "summarization"}) {
            assertThat(RoutingMatrix.order(t, null)).containsExactly(TIER_2_CODE_FREE, TIER_1_FAST_FREE, TIER_3_LOCAL, TIER_0_COMPLEX);
        }
    }

    @Test
    @DisplayName("reasoning e review priorizam o Tier 0")
    void reasoningTasksPreferTier0() {
        for (String t : new String[]{"reasoning", "review"}) {
            assertThat(RoutingMatrix.order(t, null)).containsExactly(TIER_0_COMPLEX, TIER_1_FAST_FREE, TIER_2_CODE_FREE, TIER_3_LOCAL);
        }
    }

    @Test
    @DisplayName("general e tipos desconhecidos usam a ordem padrão")
    void generalAndUnknownUseDefault() {
        assertThat(RoutingMatrix.order("general", null)).containsExactly(TIER_1_FAST_FREE, TIER_2_CODE_FREE, TIER_0_COMPLEX, TIER_3_LOCAL);
        assertThat(RoutingMatrix.order("whatever", null)).isEqualTo(RoutingMatrix.order("general", null));
        assertThat(RoutingMatrix.order(null, null)).isEqualTo(RoutingMatrix.order("general", null));
    }

    @Test
    @DisplayName("preferredTier vem primeiro sem duplicar")
    void preferredTierComesFirst() {
        assertThat(RoutingMatrix.order("general", LlmTier.TIER_3_LOCAL))
                .containsExactly(TIER_3_LOCAL, TIER_1_FAST_FREE, TIER_2_CODE_FREE, TIER_0_COMPLEX);
    }
}
