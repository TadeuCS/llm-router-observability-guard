package com.tadeu.llmrouter.entity;

import com.tadeu.llmrouter.model.LlmTier;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * One row per request outcome: a served response, a blocked injection, a failed tier attempt
 * (tier and error class set) or a terminal failure (error class set, no tier).
 */
@Entity
@Table(name = "llm_audit_logs")
public class LlmAuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String traceId;

    @Enumerated(EnumType.STRING)
    private LlmTier tierUsed;

    private String provider;
    private String model;
    private String taskType;

    @Column(nullable = false)
    private long latencyMs;

    @Column(nullable = false)
    private double estimatedCostUsd;

    @Column(nullable = false)
    private double finopsSavingsUsd;

    @Column(nullable = false)
    private boolean fallbackTriggered;

    @Column(nullable = false)
    private boolean blockedPromptInjection;

    private String ruleTriggered;
    private String promptPreview;
    private String errorClass;

    @Column(nullable = false)
    private Instant createdAt;

    protected LlmAuditLog() {}

    public static LlmAuditLog success(String traceId, LlmTier tier, String provider, String model, String taskType,
                                      long latencyMs, double costUsd, double savingsUsd, boolean fallback, Instant at) {
        LlmAuditLog l = new LlmAuditLog();
        l.traceId = traceId;
        l.tierUsed = tier;
        l.provider = provider;
        l.model = model;
        l.taskType = taskType;
        l.latencyMs = latencyMs;
        l.estimatedCostUsd = costUsd;
        l.finopsSavingsUsd = savingsUsd;
        l.fallbackTriggered = fallback;
        l.createdAt = at;
        return l;
    }

    /** A failed attempt on a tier (tier set) or a terminal failure of the whole request (tier null). */
    public static LlmAuditLog failure(String traceId, LlmTier tier, String provider, String model, String taskType,
                                      long latencyMs, String errorClass, Instant at) {
        LlmAuditLog l = success(traceId, tier, provider, model, taskType, latencyMs, 0, 0, false, at);
        l.errorClass = errorClass;
        return l;
    }

    public static LlmAuditLog blocked(String traceId, String taskType, String rule, String promptPreview, Instant at) {
        LlmAuditLog l = success(traceId, null, null, null, taskType, 0, 0, 0, false, at);
        l.blockedPromptInjection = true;
        l.ruleTriggered = rule;
        l.promptPreview = promptPreview;
        return l;
    }

    public Long getId() { return id; }
    public String getTraceId() { return traceId; }
    public LlmTier getTierUsed() { return tierUsed; }
    public String getProvider() { return provider; }
    public String getModel() { return model; }
    public String getTaskType() { return taskType; }
    public long getLatencyMs() { return latencyMs; }
    public double getEstimatedCostUsd() { return estimatedCostUsd; }
    public double getFinopsSavingsUsd() { return finopsSavingsUsd; }
    public boolean isFallbackTriggered() { return fallbackTriggered; }
    public boolean isBlockedPromptInjection() { return blockedPromptInjection; }
    public String getRuleTriggered() { return ruleTriggered; }
    public String getPromptPreview() { return promptPreview; }
    public String getErrorClass() { return errorClass; }
    public Instant getCreatedAt() { return createdAt; }
}
