package com.tadeu.llmrouter.repository;

import com.tadeu.llmrouter.entity.LlmAuditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;

public interface LlmAuditLogRepository extends JpaRepository<LlmAuditLog, Long> {

    @Query("SELECT COALESCE(SUM(l.estimatedCostUsd), 0.0) FROM LlmAuditLog l WHERE l.createdAt >= :since")
    double sumCostSince(Instant since);

    @Query("SELECT l.latencyMs FROM LlmAuditLog l WHERE l.blockedPromptInjection = false ORDER BY l.latencyMs ASC")
    List<Long> findAllLatenciesOrdered();
}
