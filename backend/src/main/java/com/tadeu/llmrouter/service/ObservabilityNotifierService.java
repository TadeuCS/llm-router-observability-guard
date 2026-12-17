package com.tadeu.llmrouter.service;

import com.tadeu.llmrouter.config.LlmRouterProperties;
import com.tadeu.llmrouter.model.LlmTier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Sends structured traces to LangSmith and rich Embed alerts to Discord Webhooks.
 */
@Service
public class ObservabilityNotifierService {

    private static final Logger log = LoggerFactory.getLogger(ObservabilityNotifierService.class);

    private static final int COLOR_RED = 15158332;
    private static final int COLOR_ORANGE = 15105570;
    private static final int COLOR_YELLOW = 16776960;

    private final LlmRouterProperties properties;
    private final RestClient restClient;

    public ObservabilityNotifierService(LlmRouterProperties properties, RestClient.Builder restClientBuilder) {
        this.properties = properties;
        this.restClient = restClientBuilder.build();
    }

    public void sendLangSmithTrace(
            String traceId,
            LlmTier tier,
            String provider,
            String model,
            long latencyMs,
            double estimatedCostUsd,
            boolean fallbackTriggered
    ) {
        String apiKey = properties.observability() != null ? properties.observability().langsmithApiKey() : null;
        if (apiKey == null || apiKey.isBlank()) {
            log.debug("LangSmith API key not configured; skipping trace dispatch for traceId={}", traceId);
            return;
        }

        Map<String, Object> payload = Map.of(
                "id", traceId,
                "name", "llm-router-completion",
                "run_type", "llm",
                "start_time", Instant.now().minusMillis(latencyMs).toString(),
                "end_time", Instant.now().toString(),
                "session_name", properties.observability().langsmithProject(),
                "extra", Map.of(
                        "tier", tier.name(),
                        "provider", provider,
                        "model", model,
                        "latency_ms", latencyMs,
                        "estimated_cost_usd", estimatedCostUsd,
                        "fallback_triggered", fallbackTriggered
                )
        );

        try {
            restClient.post()
                    .uri(properties.observability().langsmithEndpoint())
                    .header("x-api-key", apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            // class name only: HTTP client messages can embed the request URL
            log.warn("Failed to dispatch LangSmith trace {}: {}", traceId, ex.getClass().getSimpleName());
        }
    }

    public void alertDailyCostThreshold(double currentDailyCostUsd, double thresholdUsd) {
        sendDiscordEmbed(
                "FinOps Alert: Daily Cost Threshold Exceeded",
                String.format("Current daily LLM spend **$%.4f** exceeded configured threshold **$%.2f**.",
                        currentDailyCostUsd, thresholdUsd),
                COLOR_ORANGE,
                List.of(
                        Map.of("name", "Daily Spend", "value", String.format("$%.4f", currentDailyCostUsd), "inline", true),
                        Map.of("name", "Threshold", "value", String.format("$%.2f", thresholdUsd), "inline", true)
                )
        );
    }

    public void alertCircuitBreakerOpen(String circuitBreakerName, String reason) {
        sendDiscordEmbed(
                "Resilience Alert: Circuit Breaker Opened",
                String.format("Circuit breaker **%s** transitioned to OPEN. Traffic diverted to next fallback tier.",
                        circuitBreakerName),
                COLOR_RED,
                List.of(
                        Map.of("name", "Circuit Breaker", "value", circuitBreakerName, "inline", true),
                        Map.of("name", "Reason", "value", reason, "inline", false)
                )
        );
    }

    public void alertPromptInjectionDetected(String traceId, String ruleTriggered) {
        sendDiscordEmbed(
                "Security Alert: Prompt Injection Blocked",
                "A malicious prompt injection attempt was intercepted and blocked before reaching any LLM provider.",
                COLOR_RED,
                List.of(
                        Map.of("name", "Trace ID", "value", traceId, "inline", true),
                        Map.of("name", "Rule Triggered", "value", ruleTriggered, "inline", true)
                )
        );
    }

    public void alertP95LatencyExceeded(double p95LatencyMs, long slaMs) {
        sendDiscordEmbed(
                "SLA Alert: P95 Latency Exceeded",
                String.format("Observed P95 latency **%.0f ms** exceeded SLA target **%d ms**.",
                        p95LatencyMs, slaMs),
                COLOR_YELLOW,
                List.of(
                        Map.of("name", "Observed P95", "value", String.format("%.0f ms", p95LatencyMs), "inline", true),
                        Map.of("name", "SLA Target", "value", slaMs + " ms", "inline", true)
                )
        );
    }

    protected void sendDiscordEmbed(String title, String description, int color, List<Map<String, Object>> fields) {
        String webhookUrl = properties.observability() != null ? properties.observability().discordWebhookUrl() : null;
        if (webhookUrl == null || webhookUrl.isBlank()) {
            log.debug("Discord webhook URL not configured; skipping alert: {}", title);
            return;
        }

        Map<String, Object> embed = Map.of(
                "title", title,
                "description", description,
                "color", color,
                "fields", fields,
                "timestamp", Instant.now().toString()
        );

        Map<String, Object> payload = Map.of(
                "username", "LLM Router Guard",
                "embeds", List.of(embed)
        );

        try {
            restClient.post()
                    .uri(webhookUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            // class name only: the exception message would contain the webhook URL (a secret)
            log.warn("Failed to send Discord webhook alert '{}': {}", title, ex.getClass().getSimpleName());
        }
    }
}
