package com.tadeu.llmrouter.service;

import com.tadeu.llmrouter.TestFixtures;
import com.tadeu.llmrouter.model.LlmTier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Precificação e economia FinOps")
class PricingServiceTest {

    private final PricingService pricing = new PricingService(TestFixtures.properties());

    @Test
    @DisplayName("calcula custo por milhão de tokens")
    void computesCostPerMillionTokens() {
        assertThat(pricing.cost("claude-test", 1_000_000, 100_000)).isEqualTo(3.0 + 1.5);
    }

    @Test
    @DisplayName("modelo ausente na tabela é gratuito")
    void unknownModelIsFree() {
        assertThat(pricing.cost("qwen/free", 5000, 5000)).isZero();
    }

    @Test
    @DisplayName("economia é o custo do Tier 0 menos o custo real")
    void savingsIsReferenceMinusActual() {
        assertThat(pricing.savings(LlmTier.TIER_1_FAST_FREE, 0.0, 1_000_000, 0)).isEqualTo(3.0);
        assertThat(pricing.savings(LlmTier.TIER_3_LOCAL, 0.0, 0, 1_000_000)).isEqualTo(15.0);
    }

    @Test
    @DisplayName("Tier 0 nunca gera economia e a economia nunca é negativa")
    void tier0HasNoSavings() {
        assertThat(pricing.savings(LlmTier.TIER_0_COMPLEX, 4.5, 1_000_000, 100_000)).isZero();
        assertThat(pricing.savings(LlmTier.TIER_2_CODE_FREE, 99.0, 1_000_000, 0)).isZero();
    }

    @Test
    @DisplayName("estima tokens por caracteres quando o provedor não informa uso")
    void estimatesTokensFromChars() {
        assertThat(PricingService.estimateTokens("12345678")).isEqualTo(2);
        assertThat(PricingService.estimateTokens("")).isZero();
        assertThat(PricingService.estimateTokens(null)).isZero();
    }
}
