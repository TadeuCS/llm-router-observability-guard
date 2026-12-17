package com.tadeu.llmrouter.model;

import java.util.List;

public record ModelMetricsResponse(String window, List<ModelMetric> models) {}
