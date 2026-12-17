package com.tadeu.llmrouter.service;

import com.tadeu.llmrouter.entity.LlmAuditLog;
import com.tadeu.llmrouter.repository.LlmAuditLogRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("AuditService")
class AuditServiceTest {

    private final LlmAuditLogRepository repo = mock(LlmAuditLogRepository.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final AuditService audit = new AuditService(repo, meters);
    private final LlmAuditLog entry = LlmAuditLog.blocked("t", "general", "R", "p", Instant.now());

    @Test
    @DisplayName("persiste a entrada")
    void persistsEntry() {
        audit.record(entry);

        verify(repo).save(entry);
    }

    @Test
    @DisplayName("falha do banco não propaga e é contada")
    void databaseFailureNeverPropagates() {
        when(repo.save(entry)).thenThrow(new IllegalStateException("db down"));

        assertThatCode(() -> audit.record(entry)).doesNotThrowAnyException();
        assertThat(meters.counter("llm.audit.failures").count()).isEqualTo(1.0);
    }
}
