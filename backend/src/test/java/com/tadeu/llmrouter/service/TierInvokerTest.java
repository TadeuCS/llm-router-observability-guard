package com.tadeu.llmrouter.service;

import com.tadeu.llmrouter.model.LlmTier;
import com.tadeu.llmrouter.provider.LlmProviderClient;
import com.tadeu.llmrouter.provider.ProviderClientErrorException;
import com.tadeu.llmrouter.provider.ProviderException;
import com.tadeu.llmrouter.provider.ProviderResult;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Invocação de tier com Retry e Circuit Breaker")
class TierInvokerTest {

    private CircuitBreakerRegistry cbRegistry;
    private RetryRegistry retryRegistry;

    @BeforeEach
    void setUp() {
        cbRegistry = CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                .slidingWindowSize(2).minimumNumberOfCalls(2).failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofMinutes(1)).build());
        retryRegistry = RetryRegistry.of(RetryConfig.custom().maxAttempts(3).waitDuration(Duration.ofMillis(1)).build());
    }

    @Test
    @DisplayName("retorna o resultado do primeiro cliente habilitado")
    void returnsFirstEnabledClientResult() {
        Fake a = new Fake("a", true, n -> ok("a"));
        Fake b = new Fake("b", true, n -> ok("b"));

        ProviderResult r = invoker(a, b).invoke(LlmTier.TIER_1_FAST_FREE, "oi");

        assertThat(r.provider()).isEqualTo("a");
        assertThat(b.calls.get()).isZero();
    }

    @Test
    @DisplayName("ignora clientes desabilitados e informa se o tier tem algum habilitado")
    void skipsDisabledClients() {
        Fake off = new Fake("off", false, n -> ok("off"));
        Fake on = new Fake("on", true, n -> ok("on"));

        TierInvoker invoker = invoker(off, on);

        assertThat(invoker.hasEnabled(LlmTier.TIER_1_FAST_FREE)).isTrue();
        assertThat(invoker.hasEnabled(LlmTier.TIER_0_COMPLEX)).isFalse();
        assertThat(invoker.enabledModels(LlmTier.TIER_1_FAST_FREE)).containsExactly("on-model");
        assertThat(invoker.invoke(LlmTier.TIER_1_FAST_FREE, "oi").provider()).isEqualTo("on");
        assertThat(off.calls.get()).isZero();
    }

    @Test
    @DisplayName("retenta erro retentável até 3 tentativas e depois cai para o próximo cliente do tier")
    void retriesThenFallsBackWithinTier() {
        Fake flaky = new Fake("flaky", true, n -> { throw retryable("flaky"); });
        Fake backup = new Fake("backup", true, n -> ok("backup"));

        ProviderResult r = invoker(flaky, backup).invoke(LlmTier.TIER_1_FAST_FREE, "oi");

        assertThat(flaky.calls.get()).isEqualTo(3);
        assertThat(r.provider()).isEqualTo("backup");
    }

    @Test
    @DisplayName("sucesso na segunda tentativa não aciona o próximo cliente")
    void succeedsOnSecondAttempt() {
        Fake flaky = new Fake("flaky", true, n -> { if (n == 1) throw retryable("flaky"); return ok("flaky"); });

        assertThat(invoker(flaky).invoke(LlmTier.TIER_1_FAST_FREE, "oi").provider()).isEqualTo("flaky");
        assertThat(flaky.calls.get()).isEqualTo(2);
    }

    @Test
    @DisplayName("erro não retentável não é repetido")
    void doesNotRetryClientErrors() {
        Fake bad = new Fake("bad", true, n -> { throw new ProviderException("HTTP 401", "bad", "m", false, null); });

        assertThatThrownBy(() -> invoker(bad).invoke(LlmTier.TIER_1_FAST_FREE, "oi")).isInstanceOf(ProviderException.class);
        assertThat(bad.calls.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("falha de todos os clientes lança a última ProviderException")
    void throwsLastProviderException() {
        Fake a = new Fake("a", true, n -> { throw retryable("a"); });
        Fake b = new Fake("b", true, n -> { throw retryable("b"); });

        assertThatThrownBy(() -> invoker(a, b).invoke(LlmTier.TIER_1_FAST_FREE, "oi"))
                .isInstanceOfSatisfying(ProviderException.class, e -> assertThat(e.provider()).isEqualTo("b"));
    }

    @Test
    @DisplayName("circuito abre após falhas e passa a rejeitar sem chamar o provedor")
    void opensCircuitAfterFailures() {
        Fake bad = new Fake("bad", true, n -> { throw new ProviderException("HTTP 500", "bad", "m", false, null); });
        TierInvoker invoker = invoker(bad);
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> invoker.invoke(LlmTier.TIER_1_FAST_FREE, "oi")).isInstanceOf(ProviderException.class);
        }
        int callsBefore = bad.calls.get();

        assertThatThrownBy(() -> invoker.invoke(LlmTier.TIER_1_FAST_FREE, "oi")).isInstanceOf(CallNotPermittedException.class);

        assertThat(bad.calls.get()).isEqualTo(callsBefore);
        assertThat(cbRegistry.circuitBreaker("tier1").getState()).isEqualTo(CircuitBreaker.State.OPEN);
    }

    @Test
    @DisplayName("429 não é retentado: passa direto ao próximo modelo do tier sem esgotar as 3 tentativas")
    void rateLimitMovesToNextModelWithoutRetrying() {
        Fake limited = new Fake("limited", true, n -> { throw new ProviderException("HTTP 429", "limited", "m", true, 429, null); });
        Fake next = new Fake("next", true, n -> ok("next"));

        ProviderResult r = invoker(limited, next).invoke(LlmTier.TIER_1_FAST_FREE, "oi");

        assertThat(limited.calls.get()).isEqualTo(1);
        assertThat(r.provider()).isEqualTo("next");
    }

    @Test
    @DisplayName("pior caso do Tier 2 com 5 modelos: 429 em todos custa 5 chamadas (e não 15)")
    void allModelsRateLimitedCostsOneCallEach() {
        List<Fake> models = java.util.stream.IntStream.range(0, 5)
                .mapToObj(i -> new Fake("m" + i, true, n -> { throw new ProviderException("HTTP 429", "openrouter", "m", true, 429, null); }))
                .toList();

        assertThatThrownBy(() -> invoker(models.toArray(LlmProviderClient[]::new)).invoke(LlmTier.TIER_1_FAST_FREE, "oi"))
                .isInstanceOf(ProviderException.class);

        assertThat(models.stream().mapToInt(f -> f.calls.get()).sum()).isEqualTo(5);
    }

    @Test
    @DisplayName("erros 4xx não retentáveis (400/401/404) não contam como falha do circuit breaker")
    void clientErrorsDoNotOpenTheBreaker() {
        cbRegistry = CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                .slidingWindowSize(2).minimumNumberOfCalls(2).failureRateThreshold(50)
                .ignoreExceptions(ProviderClientErrorException.class).build());
        Fake unauthorized = new Fake("bad", true, n -> { throw new ProviderClientErrorException("HTTP 401", "bad", "m", 401); });
        TierInvoker invoker = invoker(unauthorized);

        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> invoker.invoke(LlmTier.TIER_1_FAST_FREE, "oi")).isInstanceOf(ProviderClientErrorException.class);
        }

        assertThat(cbRegistry.circuitBreaker("tier1").getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(unauthorized.calls.get()).isEqualTo(5);
    }

    private TierInvoker invoker(LlmProviderClient... clients) {
        return new TierInvoker(List.of(clients), cbRegistry, retryRegistry);
    }

    private static ProviderResult ok(String provider) {
        return new ProviderResult(provider, provider + "-model", "texto", 1, 1);
    }

    private static ProviderException retryable(String provider) {
        return new ProviderException("HTTP 503", provider, provider + "-model", true, null);
    }

    private static final class Fake implements LlmProviderClient {
        final String name;
        final boolean enabled;
        final Function<Integer, ProviderResult> behavior;
        final AtomicInteger calls = new AtomicInteger();

        Fake(String name, boolean enabled, Function<Integer, ProviderResult> behavior) {
            this.name = name;
            this.enabled = enabled;
            this.behavior = behavior;
        }

        @Override public LlmTier tier() { return LlmTier.TIER_1_FAST_FREE; }
        @Override public String provider() { return name; }
        @Override public String model() { return name + "-model"; }
        @Override public boolean enabled() { return enabled; }
        @Override public ProviderResult complete(String prompt) { return behavior.apply(calls.incrementAndGet()); }
    }
}
