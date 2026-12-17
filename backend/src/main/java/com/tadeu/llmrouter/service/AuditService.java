package com.tadeu.llmrouter.service;

import com.tadeu.llmrouter.entity.LlmAuditLog;
import com.tadeu.llmrouter.repository.LlmAuditLogRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Audit is best-effort: a database failure must not turn a served response into an error. */
@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    private final LlmAuditLogRepository repository;
    private final MeterRegistry meters;

    public AuditService(LlmAuditLogRepository repository, MeterRegistry meters) {
        this.repository = repository;
        this.meters = meters;
    }

    public void record(LlmAuditLog entry) {
        try {
            repository.save(entry);
        } catch (RuntimeException e) {
            meters.counter("llm.audit.failures").increment();
            log.warn("Audit write failed: {}", e.getClass().getSimpleName());
        }
    }
}
