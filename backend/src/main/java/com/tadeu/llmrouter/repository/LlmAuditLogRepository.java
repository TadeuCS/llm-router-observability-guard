package com.tadeu.llmrouter.repository;

import com.tadeu.llmrouter.entity.LlmAuditLog;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;

/**
 * Aggregations run in the database. Percentiles use nearest-rank: the caller asks for the page of
 * size 1 at index {@code rank - 1} of the ordered latencies, so no table is loaded into memory.
 */
public interface LlmAuditLogRepository extends JpaRepository<LlmAuditLog, Long> {

    String SERVED = "l.blockedPromptInjection = false AND l.errorClass IS NULL";

    @Query("SELECT COALESCE(SUM(l.estimatedCostUsd), 0.0) FROM LlmAuditLog l WHERE l.createdAt >= :since")
    double sumCostSince(Instant since);

    @Query("SELECT COALESCE(SUM(l.estimatedCostUsd), 0.0) FROM LlmAuditLog l")
    double sumCost();

    @Query("SELECT COALESCE(SUM(l.finopsSavingsUsd), 0.0) FROM LlmAuditLog l")
    double sumSavings();

    /** Client requests: everything except failed tier attempts (those have tier and error class). */
    @Query("SELECT COUNT(l) FROM LlmAuditLog l WHERE NOT (l.errorClass IS NOT NULL AND l.tierUsed IS NOT NULL)")
    long countRequests();

    long countByBlockedPromptInjectionTrue();

    @Query("SELECT COUNT(l) FROM LlmAuditLog l WHERE " + SERVED + " AND l.fallbackTriggered = true")
    long countFallbacks();

    @Query("SELECT COUNT(l) FROM LlmAuditLog l WHERE " + SERVED + " AND l.createdAt >= :since")
    long countServedSince(Instant since);

    @Query("SELECT new com.tadeu.llmrouter.repository.TierCount(l.tierUsed, COUNT(l)) FROM LlmAuditLog l "
            + "WHERE " + SERVED + " AND l.tierUsed IS NOT NULL GROUP BY l.tierUsed")
    List<TierCount> countServedByTier();

    @Query("SELECT l.latencyMs FROM LlmAuditLog l WHERE " + SERVED + " AND l.createdAt >= :since ORDER BY l.latencyMs ASC")
    List<Long> servedLatenciesSince(Instant since, Pageable page);

    @Query("SELECT new com.tadeu.llmrouter.repository.ModelAggregate(l.provider, l.model, l.tierUsed, COUNT(l), "
            + "SUM(CASE WHEN l.errorClass IS NULL THEN 0L ELSE 1L END), "
            + "COALESCE(SUM(l.estimatedCostUsd), 0.0), COALESCE(SUM(l.finopsSavingsUsd), 0.0)) "
            + "FROM LlmAuditLog l WHERE l.createdAt >= :since AND l.blockedPromptInjection = false "
            + "AND l.tierUsed IS NOT NULL GROUP BY l.provider, l.model, l.tierUsed ORDER BY l.provider, l.model")
    List<ModelAggregate> aggregateByModel(Instant since);

    @Query("SELECT COUNT(l) FROM LlmAuditLog l WHERE " + SERVED + " AND l.provider = :provider AND l.model = :model "
            + "AND l.createdAt >= :since")
    long countServedForModel(String provider, String model, Instant since);

    @Query("SELECT l.latencyMs FROM LlmAuditLog l WHERE " + SERVED + " AND l.provider = :provider AND l.model = :model "
            + "AND l.createdAt >= :since ORDER BY l.latencyMs ASC")
    List<Long> servedLatenciesForModel(String provider, String model, Instant since, Pageable page);

    List<LlmAuditLog> findByBlockedPromptInjectionTrueOrderByCreatedAtDesc(Pageable page);
}
