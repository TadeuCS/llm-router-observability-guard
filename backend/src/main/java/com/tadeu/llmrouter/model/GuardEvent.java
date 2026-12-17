package com.tadeu.llmrouter.model;

import java.time.Instant;

public record GuardEvent(String traceId, String rule, Instant createdAt, String promptPreview) {}
