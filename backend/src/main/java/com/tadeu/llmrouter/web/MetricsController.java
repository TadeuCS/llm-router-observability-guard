package com.tadeu.llmrouter.web;

import com.tadeu.llmrouter.model.CircuitBreakersResponse;
import com.tadeu.llmrouter.model.GuardEventsResponse;
import com.tadeu.llmrouter.model.MetricsSummaryResponse;
import com.tadeu.llmrouter.model.ModelMetricsResponse;
import com.tadeu.llmrouter.service.MetricsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class MetricsController {

    private final MetricsService metrics;

    public MetricsController(MetricsService metrics) {
        this.metrics = metrics;
    }

    @GetMapping("/metrics/summary")
    public MetricsSummaryResponse summary() {
        return metrics.summary();
    }

    @GetMapping("/metrics/models")
    public ModelMetricsResponse models(@RequestParam(defaultValue = "24h") String window) {
        return metrics.models(window);
    }

    @GetMapping("/circuit-breakers")
    public CircuitBreakersResponse circuitBreakers() {
        return metrics.breakers();
    }

    @GetMapping("/guard/events")
    public GuardEventsResponse guardEvents(@RequestParam(defaultValue = "20") int limit) {
        return metrics.guardEvents(limit);
    }
}
