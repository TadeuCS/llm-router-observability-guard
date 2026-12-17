package com.tadeu.llmrouter.service;

import org.slf4j.MDC;

import java.util.UUID;

public final class TraceContext {

    public static final String KEY = "traceId";

    private TraceContext() {}

    public static String currentOrNull() {
        return MDC.get(KEY);
    }

    public static String current() {
        String id = MDC.get(KEY);
        return id != null ? id : UUID.randomUUID().toString();
    }
}
