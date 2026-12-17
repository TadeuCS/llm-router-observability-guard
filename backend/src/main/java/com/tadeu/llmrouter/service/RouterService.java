package com.tadeu.llmrouter.service;

import com.tadeu.llmrouter.config.LlmRouterProperties;
import com.tadeu.llmrouter.entity.LlmAuditLog;
import com.tadeu.llmrouter.exception.AllProvidersFailedException;
import com.tadeu.llmrouter.exception.BadRequestException;
import com.tadeu.llmrouter.exception.PromptInjectionException;
import com.tadeu.llmrouter.exception.RateLimitedException;
import com.tadeu.llmrouter.model.ChatCompletionRequest;
import com.tadeu.llmrouter.model.ChatCompletionResponse;
import com.tadeu.llmrouter.model.LlmTier;
import com.tadeu.llmrouter.provider.ProviderException;
import com.tadeu.llmrouter.provider.ProviderResult;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.Optional;

/**
 * Request flow: size check, rate limit, injection guard, idempotency cache, tier selection by the routing matrix,
 * provider call (retry + circuit breaker), output sanitizing, audit, cache write, telemetry.
 */
@Service
public class RouterService {

    private static final int PREVIEW_MAX = 80;

    private final LlmRouterProperties props;
    private final PromptInjectionGuardService guard;
    private final RateLimiter limiter;
    private final IdempotencyCache cache;
    private final TierInvoker invoker;
    private final PricingService pricing;
    private final AuditService audit;
    private final AlertService alerts;
    private final ObservabilityNotifierService notifier;
    private final Clock clock;

    @SuppressWarnings("java:S107") // plain constructor injection of the flow's collaborators
    public RouterService(LlmRouterProperties props, PromptInjectionGuardService guard, RateLimiter limiter,
                         IdempotencyCache cache, TierInvoker invoker, PricingService pricing, AuditService audit,
                         AlertService alerts, ObservabilityNotifierService notifier, Clock clock) {
        this.props = props;
        this.guard = guard;
        this.limiter = limiter;
        this.cache = cache;
        this.invoker = invoker;
        this.pricing = pricing;
        this.audit = audit;
        this.alerts = alerts;
        this.notifier = notifier;
        this.clock = clock;
    }

    public ChatCompletionResponse complete(ChatCompletionRequest req, String clientId, String idempotencyKey) {
        String traceId = TraceContext.current();
        String prompt = req.prompt();
        if (prompt.getBytes(StandardCharsets.UTF_8).length > props.maxPromptBytes()) {
            throw new BadRequestException("PROMPT_TOO_LARGE", "Prompt exceeds " + props.maxPromptBytes() + " bytes");
        }
        // Rate limit runs before the guard so that blocked prompts also consume quota (no free probing).
        RateLimiter.Decision decision = limiter.check(clientId);
        if (!decision.allowed()) {
            throw new RateLimitedException(decision.retryAfterSeconds());
        }
        checkInjection(traceId, req);

        String fingerprint = IdempotencyCache.fingerprint(req);
        String cacheKey = IdempotencyCache.keyFor(clientId, idempotencyKey, fingerprint);
        Optional<ChatCompletionResponse> hit = cache.find(cacheKey, fingerprint);
        if (hit.isPresent()) {
            return hit.get().asCached();
        }
        ChatCompletionResponse response = route(traceId, req);
        cache.store(cacheKey, fingerprint, response);
        return response;
    }

    private void checkInjection(String traceId, ChatCompletionRequest req) {
        try {
            guard.validatePrompt(req.prompt());
        } catch (PromptInjectionException e) {
            String rule = e.getRuleTriggered();
            audit.record(LlmAuditLog.blocked(traceId, req.taskType(), rule, preview(req.prompt()), clock.instant()));
            alerts.dispatch("injection:" + rule, () -> notifier.alertPromptInjectionDetected(traceId, rule));
            throw e;
        }
    }

    private ChatCompletionResponse route(String traceId, ChatCompletionRequest req) {
        String prompt = req.prompt();
        long promptTokens = PricingService.estimateTokens(prompt);
        boolean fallback = false;
        for (LlmTier tier : RoutingMatrix.order(req.taskType(), req.preferredTier())) {
            if (!invoker.hasEnabled(tier) || overBudget(tier, promptTokens, req.maxBudgetUsd())) {
                continue; // disabled or too expensive: skipped, not a failure
            }
            long start = System.nanoTime();
            try {
                return success(traceId, req, tier, invoker.invoke(tier, prompt), elapsedMs(start), fallback);
            } catch (CallNotPermittedException e) {
                fallback = true;
            } catch (ProviderException e) {
                fallback = true;
                audit.record(LlmAuditLog.failure(traceId, tier, e.provider(), e.model(), req.taskType(),
                        elapsedMs(start), e.getClass().getSimpleName(), clock.instant()));
            }
        }
        audit.record(LlmAuditLog.failure(traceId, null, null, null, req.taskType(), 0, "ALL_PROVIDERS_FAILED", clock.instant()));
        throw new AllProvidersFailedException();
    }

    /** Budget check only compares the estimated input cost; output cost is unknown before the call. */
    private boolean overBudget(LlmTier tier, long promptTokens, Double maxBudgetUsd) {
        if (maxBudgetUsd == null) {
            return false;
        }
        List<String> models = invoker.enabledModels(tier);
        return models.stream().noneMatch(m -> pricing.cost(m, promptTokens, 0) <= maxBudgetUsd);
    }

    private ChatCompletionResponse success(String traceId, ChatCompletionRequest req, LlmTier tier, ProviderResult result,
                                           long latencyMs, boolean fallback) {
        var sanitized = guard.sanitizeOutput(result.content());
        boolean usageKnown = result.inputTokens() > 0 || result.outputTokens() > 0;
        long in = usageKnown ? result.inputTokens() : PricingService.estimateTokens(req.prompt());
        long out = usageKnown ? result.outputTokens() : PricingService.estimateTokens(result.content());
        double cost = pricing.cost(result.model(), in, out);
        double savings = pricing.savings(tier, cost, in, out);

        var response = new ChatCompletionResponse(traceId, result.provider(), result.model(), tier, sanitized.content(),
                latencyMs, cost, savings, fallback, sanitized.redacted(), false, clock.instant());
        audit.record(LlmAuditLog.success(traceId, tier, result.provider(), result.model(), req.taskType(),
                latencyMs, cost, savings, fallback, response.timestamp()));
        alerts.dispatch(null, () -> notifier.sendLangSmithTrace(traceId, tier, result.provider(), result.model(),
                latencyMs, cost, fallback));
        return response;
    }

    private String preview(String prompt) {
        String clean = guard.sanitizeOutput(prompt).content().replaceAll("\\s+", " ").strip();
        return clean.length() <= PREVIEW_MAX ? clean : clean.substring(0, PREVIEW_MAX);
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }
}
