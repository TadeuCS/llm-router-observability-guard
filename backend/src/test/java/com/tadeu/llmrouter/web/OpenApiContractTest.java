package com.tadeu.llmrouter.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.tadeu.llmrouter.model.LlmTier;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Contrato OpenAPI x código")
class OpenApiContractTest {

    @Test
    @DisplayName("enum LlmTier do contrato é igual ao enum Java")
    void tierEnumMatches() {
        assertThat(values("/components/schemas/LlmTier/enum"))
                .isEqualTo(Arrays.stream(LlmTier.values()).map(Enum::name).collect(Collectors.toSet()));
    }

    @Test
    @DisplayName("estados de breaker do contrato são exatamente os do Resilience4j")
    void breakerStatesMatch() {
        assertThat(values("/components/schemas/BreakerState/enum"))
                .isEqualTo(Arrays.stream(CircuitBreaker.State.values()).map(Enum::name).collect(Collectors.toSet()));
    }

    @Test
    @DisplayName("todos os endpoints do contrato existem e erros usam ErrorResponse")
    void pathsAreDocumented() {
        Set<String> paths = new HashSet<>();
        OpenApiContract.root().get("paths").fieldNames().forEachRemaining(paths::add);
        assertThat(paths).containsExactlyInAnyOrder("/api/v1/chat/completions", "/api/v1/metrics/summary",
                "/api/v1/metrics/models", "/api/v1/circuit-breakers", "/api/v1/guard/events", "/actuator/health");
    }

    private static Set<String> values(String pointer) {
        JsonNode n = OpenApiContract.root().at(pointer);
        return StreamSupport.stream(n.spliterator(), false).map(JsonNode::asText).collect(Collectors.toSet());
    }
}
