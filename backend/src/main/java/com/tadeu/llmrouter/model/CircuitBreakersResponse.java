package com.tadeu.llmrouter.model;

import java.util.List;

public record CircuitBreakersResponse(List<CircuitBreakerInfo> breakers) {}
