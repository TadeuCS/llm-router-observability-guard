package com.tadeu.llmrouter.model;

/** Error body shared by every endpoint (ErrorResponse in openapi.yaml). */
public record ApiError(String error, String code, String traceId) {}
