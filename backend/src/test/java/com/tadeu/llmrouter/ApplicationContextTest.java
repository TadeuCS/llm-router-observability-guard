package com.tadeu.llmrouter;

import com.tadeu.llmrouter.provider.ProviderClientErrorException;
import com.tadeu.llmrouter.provider.ProviderException;
import com.tadeu.llmrouter.service.RouterService;
import com.tadeu.llmrouter.web.ChatController;
import com.tadeu.llmrouter.web.MetricsController;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@DisplayName("Contexto Spring real")
class ApplicationContextTest {

    @MockitoBean StringRedisTemplate redis;
    @Autowired RouterService router;
    @Autowired ChatController chat;
    @Autowired MetricsController metrics;
    @Autowired CircuitBreakerRegistry breakers;
    @Autowired org.springframework.core.env.Environment env;

    @Test
    @DisplayName("sobe todos os beans, aplica Flyway+validate e registra os breakers dos 4 tiers")
    void contextLoadsWithFlywayAndBreakers() {
        assertThat(router).isNotNull();
        assertThat(chat).isNotNull();
        assertThat(metrics).isNotNull();
        assertThat(breakers.getAllCircuitBreakers()).extracting(b -> b.getName())
                .contains("tier0", "tier1", "tier2", "tier3");
    }

    @Test
    @DisplayName("Flyway adota bancos legados: baseline-on-migrate com baseline-version 1")
    void flywayBaselinesLegacyDatabases() {
        assertThat(env.getProperty("spring.flyway.baseline-on-migrate", Boolean.class)).isTrue();
        assertThat(env.getProperty("spring.flyway.baseline-version")).isEqualTo("1");
    }

    @Test
    @DisplayName("breakers dos 4 tiers ignoram erros 4xx não retentáveis (YAML) e continuam contando 5xx")
    void breakersIgnoreClientErrorsFromYaml() {
        for (String name : new String[]{"tier0", "tier1", "tier2", "tier3"}) {
            var predicate = breakers.circuitBreaker(name).getCircuitBreakerConfig().getRecordExceptionPredicate();
            var ignore = breakers.circuitBreaker(name).getCircuitBreakerConfig().getIgnoreExceptionPredicate();
            assertThat(ignore.test(new ProviderClientErrorException("HTTP 401", "p", "m", 401))).isTrue();
            assertThat(ignore.test(new ProviderException("HTTP 503", "p", "m", true, null))).isFalse();
            assertThat(predicate.test(new ProviderException("HTTP 503", "p", "m", true, null))).isTrue();
        }
    }
}
