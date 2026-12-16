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

@Entity
@Table(name = "llm_audit_logs")
public class LlmAuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String traceId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private LlmTier tierUsed;

    @Column(nullable = false)
    private String provider;

    @Column(nullable = false)
    private String model;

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

    @Column(nullable = false)
    private Instant createdAt;

    public LlmAuditLog() {}

    public LlmAuditLog(
            String traceId,
            LlmTier tierUsed,
            String provider,
            String model,
            long latencyMs,
            double estimatedCostUsd,
            double finopsSavingsUsd,
            boolean fallbackTriggered,
            boolean blockedPromptInjection,
            Instant createdAt
    ) {
        this.traceId = traceId;
        this.tierUsed = tierUsed;
        this.provider = provider;
        this.model = model;
        this.latencyMs = latencyMs;
        this.estimatedCostUsd = estimatedCostUsd;
        this.finopsSavingsUsd = finopsSavingsUsd;
        this.fallbackTriggered = fallbackTriggered;
        this.blockedPromptInjection = blockedPromptInjection;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public String getTraceId() { return traceId; }
    public LlmTier getTierUsed() { return tierUsed; }
    public String getProvider() { return provider; }
    public String getModel() { return model; }
    public long getLatencyMs() { return latencyMs; }
    public double getEstimatedCostUsd() { return estimatedCostUsd; }
    public double getFinopsSavingsUsd() { return finopsSavingsUsd; }
    public boolean isFallbackTriggered() { return fallbackTriggered; }
    public boolean isBlockedPromptInjection() { return blockedPromptInjection; }
    public Instant getCreatedAt() { return createdAt; }
}
