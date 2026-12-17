package com.tadeu.llmrouter.web;

import com.tadeu.llmrouter.exception.BadRequestException;
import com.tadeu.llmrouter.model.*;
import com.tadeu.llmrouter.service.MetricsService;
import com.tadeu.llmrouter.service.RouterService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(MetricsController.class)
@ActiveProfiles("test")
@DisplayName("Endpoints de telemetria")
class MetricsControllerTest {

    @Autowired MockMvc mvc;
    @MockitoBean MetricsService metrics;
    @MockitoBean RouterService router;

    @Test
    @DisplayName("GET /api/v1/metrics/summary segue o contrato")
    void summaryMatchesContract() throws Exception {
        when(metrics.summary()).thenReturn(new MetricsSummaryResponse(10, 2, 3, 1.5, 4.5, 820.0, 0.7, 5.0, 2500,
                Map.of("TIER_0_COMPLEX", "CLOSED", "TIER_3_LOCAL", "DISABLED"), Map.of("TIER_1_FAST_FREE", 8L)));

        String body = mvc.perform(get("/api/v1/metrics/summary")).andExpect(status().isOk())
                .andExpect(jsonPath("$.dailyCostThresholdUsd").value(5.0)).andReturn().getResponse().getContentAsString();

        OpenApiContract.assertResponse("/api/v1/metrics/summary", "get", 200, body);
    }

    @Test
    @DisplayName("GET /api/v1/metrics/models usa 24h por padrão e repassa a janela")
    void modelsDefaultsTo24h() throws Exception {
        var m = new ModelMetric("groq", "llama", LlmTier.TIER_1_FAST_FREE, 5, 1, 100.0, 300.0, 0.0, 0.5);
        when(metrics.models("24h")).thenReturn(new ModelMetricsResponse("24h", List.of(m)));
        when(metrics.models("7d")).thenReturn(new ModelMetricsResponse("7d", List.of()));

        String body = mvc.perform(get("/api/v1/metrics/models")).andExpect(status().isOk())
                .andExpect(jsonPath("$.window").value("24h")).andReturn().getResponse().getContentAsString();
        OpenApiContract.assertResponse("/api/v1/metrics/models", "get", 200, body);
        mvc.perform(get("/api/v1/metrics/models").param("window", "7d")).andExpect(jsonPath("$.window").value("7d"));
    }

    @Test
    @DisplayName("janela inválida devolve 400")
    void invalidWindowIs400() throws Exception {
        when(metrics.models("1y")).thenThrow(new BadRequestException("INVALID_WINDOW", "window must be 1h, 24h or 7d"));

        String body = mvc.perform(get("/api/v1/metrics/models").param("window", "1y")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_WINDOW")).andReturn().getResponse().getContentAsString();
        OpenApiContract.assertResponse("/api/v1/metrics/models", "get", 400, body);
    }

    @Test
    @DisplayName("GET /api/v1/circuit-breakers segue o contrato")
    void breakersMatchContract() throws Exception {
        when(metrics.breakers()).thenReturn(new CircuitBreakersResponse(List.of(
                new CircuitBreakerInfo("tier1", LlmTier.TIER_1_FAST_FREE, "OPEN", 60.0, 0.0, 10, 6, 2))));

        String body = mvc.perform(get("/api/v1/circuit-breakers")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        OpenApiContract.assertResponse("/api/v1/circuit-breakers", "get", 200, body);
    }

    @Test
    @DisplayName("GET /api/v1/guard/events usa limit 20 por padrão e segue o contrato")
    void guardEventsMatchContract() throws Exception {
        when(metrics.guardEvents(20)).thenReturn(new GuardEventsResponse(List.of(
                new GuardEvent("t1", "JAILBREAK_DAN_MODE", Instant.parse("2026-01-01T00:00:00Z"), "ignore all"))));

        String body = mvc.perform(get("/api/v1/guard/events")).andExpect(status().isOk())
                .andExpect(jsonPath("$.events[0].createdAt").value("2026-01-01T00:00:00Z")).andReturn().getResponse().getContentAsString();

        OpenApiContract.assertResponse("/api/v1/guard/events", "get", 200, body);
        mvc.perform(get("/api/v1/guard/events").param("limit", "5"));
        verify(metrics).guardEvents(5);
    }

    @Test
    @DisplayName("limit fora de 1-100 ou não numérico devolve 400")
    void invalidLimitIs400() throws Exception {
        when(metrics.guardEvents(0)).thenThrow(new BadRequestException("INVALID_LIMIT", "limit must be between 1 and 100"));

        mvc.perform(get("/api/v1/guard/events").param("limit", "0")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/guard/events").param("limit", "abc")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").exists());
    }
}
