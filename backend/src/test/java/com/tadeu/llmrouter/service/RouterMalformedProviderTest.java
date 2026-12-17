package com.tadeu.llmrouter.service;

import com.tadeu.llmrouter.TestFixtures;
import com.tadeu.llmrouter.entity.LlmAuditLog;
import com.tadeu.llmrouter.model.ChatCompletionRequest;
import com.tadeu.llmrouter.model.ChatCompletionResponse;
import com.tadeu.llmrouter.model.LlmTier;
import com.tadeu.llmrouter.provider.LlmProviderClient;
import com.tadeu.llmrouter.provider.OpenAiCompatibleClient;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@DisplayName("RouterService com provedor devolvendo 200 malformado")
class RouterMalformedProviderTest {

    @Test
    @DisplayName("200 com HTML no Tier 1 audita a falha e cai para o Tier 2 em vez de virar 500")
    void htmlBodyFallsBackToNextTierAndIsAudited() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://groq.test/openai/v1/chat/completions"))
                .andRespond(withSuccess("<html>gateway</html>", MediaType.TEXT_HTML));
        server.expect(requestTo("https://openrouter.test/api/v1/chat/completions"))
                .andRespond(withSuccess("{\"choices\":[{\"message\":{\"content\":\"ola\"}}]}", MediaType.APPLICATION_JSON));
        List<LlmProviderClient> clients = List.of(
                new OpenAiCompatibleClient(builder, LlmTier.TIER_1_FAST_FREE, "groq", "https://groq.test/openai/v1",
                        "/chat/completions", "k", "llama", true),
                new OpenAiCompatibleClient(builder, LlmTier.TIER_2_CODE_FREE, "openrouter", "https://openrouter.test/api/v1",
                        "/chat/completions", "k", "m1", true));
        var props = TestFixtures.properties();
        Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        RateLimiter limiter = mock(RateLimiter.class);
        when(limiter.check(anyString())).thenReturn(new RateLimiter.Decision(true, 0));
        IdempotencyCache cache = mock(IdempotencyCache.class);
        when(cache.find(anyString(), anyString())).thenReturn(Optional.empty());
        AuditService audit = mock(AuditService.class);
        TierInvoker invoker = new TierInvoker(clients, CircuitBreakerRegistry.ofDefaults(), RetryRegistry.of(
                RetryConfig.custom().maxAttempts(3).waitDuration(Duration.ofMillis(1)).build()));
        RouterService router = new RouterService(props, new PromptInjectionGuardService(), limiter, cache, invoker,
                new PricingService(props), audit,
                new AlertService(props, clock, Runnable::run, new SimpleMeterRegistry()),
                mock(ObservabilityNotifierService.class), clock);

        ChatCompletionResponse r = router.complete(new ChatCompletionRequest("oi", "general", null, null), "c1", null);

        assertThat(r.tierUsed()).isEqualTo(LlmTier.TIER_2_CODE_FREE);
        assertThat(r.fallbackTriggered()).isTrue();
        ArgumentCaptor<LlmAuditLog> logs = ArgumentCaptor.forClass(LlmAuditLog.class);
        verify(audit, times(2)).record(logs.capture());
        assertThat(logs.getAllValues().get(0).getErrorClass()).isEqualTo("ProviderException");
        assertThat(logs.getAllValues().get(0).getProvider()).isEqualTo("groq");
        server.verify();
    }
}
