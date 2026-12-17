package com.tadeu.llmrouter.service;

import com.tadeu.llmrouter.model.LlmTier;
import com.tadeu.llmrouter.provider.LlmProviderClient;
import com.tadeu.llmrouter.provider.ProviderException;
import com.tadeu.llmrouter.provider.ProviderResult;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Calls a tier: each client is wrapped in a Retry (only retryable errors, exponential backoff with jitter from
 * {@code resilience4j.retry.instances.llmProvider}); clients of the tier are tried in order; the whole tier sits behind
 * one circuit breaker ({@code tier0..tier3}), so a breaker outcome is "the tier served" or "the tier failed".
 * HTTP 429 is never retried against the same model (the next model/tier is tried at once). Worst-case calls per tier:
 * 429 everywhere = one call per model (5 in Tier 2); 5xx/timeouts everywhere = 3 attempts per model (15 in Tier 2),
 * each bounded by the read timeout plus backoff.
 */
@Component
public class TierInvoker {

    private final List<LlmProviderClient> clients;
    private final CircuitBreakerRegistry breakers;
    private final Retry retry;

    public TierInvoker(List<LlmProviderClient> clients, CircuitBreakerRegistry breakers, RetryRegistry retries) {
        this.clients = clients;
        this.breakers = breakers;
        RetryConfig base = retries.retry("llmProvider").getRetryConfig();
        this.retry = Retry.of("llmProvider", RetryConfig.from(base)
                .retryOnException(t -> t instanceof ProviderException p && p.isRetryable() && !p.isRateLimited()).build());
    }

    public boolean hasEnabled(LlmTier tier) {
        return !enabled(tier).isEmpty();
    }

    public List<String> enabledModels(LlmTier tier) {
        return enabled(tier).stream().map(LlmProviderClient::model).toList();
    }

    /** @throws ProviderException when every client of the tier failed; CallNotPermittedException when the breaker is open */
    public ProviderResult invoke(LlmTier tier, String prompt) {
        List<LlmProviderClient> candidates = enabled(tier);
        return breakers.circuitBreaker(tier.breakerName()).executeSupplier(() -> firstSuccess(tier, candidates, prompt));
    }

    private ProviderResult firstSuccess(LlmTier tier, List<LlmProviderClient> candidates, String prompt) {
        ProviderException last = new ProviderException("No enabled client for " + tier, tier.name(), "-", false, null);
        for (LlmProviderClient client : candidates) {
            try {
                return Retry.decorateSupplier(retry, () -> client.complete(prompt)).get();
            } catch (ProviderException e) {
                last = e;
            }
        }
        throw last;
    }

    private List<LlmProviderClient> enabled(LlmTier tier) {
        return clients.stream().filter(c -> c.tier() == tier && c.enabled()).toList();
    }
}
