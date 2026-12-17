package com.tadeu.llmrouter;

import com.tadeu.llmrouter.model.LlmTier;
import com.tadeu.llmrouter.service.ObservabilityNotifierService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@DisplayName("Notificador Discord/LangSmith")
class ObservabilityNotifierServiceTest {

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final ObservabilityNotifierService notifier = new ObservabilityNotifierService(TestFixtures.properties(), builder);

    @Test
    @DisplayName("envia embeds ao Discord para os quatro tipos de alerta")
    void sendsDiscordEmbeds() {
        server.expect(org.springframework.test.web.client.ExpectedCount.times(4), requestTo("https://discord.test/hook/secret"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.embeds[0].title").exists())
                .andRespond(withSuccess());

        notifier.alertDailyCostThreshold(6, 5);
        notifier.alertCircuitBreakerOpen("tier1", "failure rate");
        notifier.alertPromptInjectionDetected("t1", "RULE");
        notifier.alertP95LatencyExceeded(3000, 2500);

        server.verify();
    }

    @Test
    @DisplayName("envia trace ao LangSmith com x-api-key")
    void sendsLangSmithTrace() {
        server.expect(requestTo("https://smith.test/runs")).andExpect(header("x-api-key", "ls"))
                .andExpect(jsonPath("$.extra.tier").value("TIER_1_FAST_FREE")).andRespond(withSuccess());

        notifier.sendLangSmithTrace("t1", LlmTier.TIER_1_FAST_FREE, "groq", "llama", 10, 0.0, false);

        server.verify();
    }

    @Test
    @DisplayName("falha HTTP nunca propaga")
    void failuresNeverPropagate() {
        server.expect(requestTo("https://discord.test/hook/secret")).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatCode(() -> notifier.alertPromptInjectionDetected("t", "R")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("sem webhook ou chave configurados, não faz chamadas")
    void unconfiguredSendsNothing() {
        var p = TestFixtures.properties();
        var empty = new com.tadeu.llmrouter.config.LlmRouterProperties(p.idempotencyTtlSeconds(), 5, 2500, 16384, p.rateLimit(), p.http(),
                p.alerts(), p.pricing(), p.tier0(), p.tier1(), p.tier2(), p.tier3(),
                new com.tadeu.llmrouter.config.LlmRouterProperties.ObservabilityConfig("", "x", "p", ""), p.trustedProxies(), p.metricsWindow());
        var quiet = new ObservabilityNotifierService(empty, builder);

        quiet.alertDailyCostThreshold(1, 1);
        quiet.sendLangSmithTrace("t", LlmTier.TIER_1_FAST_FREE, "g", "m", 1, 0, false);

        server.verify();
    }
}
