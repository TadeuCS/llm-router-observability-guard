package com.tadeu.llmrouter;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** No Redis server runs in this test, so the Redis health indicator is DOWN: exactly the outage we must survive. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DisplayName("Probes de liveness e readiness")
class HealthProbesTest {

    @MockitoBean StringRedisTemplate redis;
    @Autowired MockMvc mvc;

    @Test
    @DisplayName("liveness responde 200 UP")
    void livenessIsUp() throws Exception {
        mvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    @DisplayName("readiness responde 200 UP e depende do banco, não do Redis")
    void readinessIsUpAndChecksDatabaseOnly() throws Exception {
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
    }

    @Test
    @DisplayName("o health agregado não vaza nomes de componentes de infraestrutura")
    void aggregateHealthDoesNotLeakComponentNames() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(result -> {
            String body = result.getResponse().getContentAsString();
            for (String leaked : new String[] {"redis", "db", "diskSpace", "components"}) {
                org.assertj.core.api.Assertions.assertThat(body).doesNotContain(leaked);
            }
        });
    }

    @Test
    @DisplayName("com o Redis DOWN o health agregado cai, mas o readiness continua UP (rate limit e cache são fail-open)")
    void readinessSurvivesRedisOutage() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("DOWN"))
                .andExpect(jsonPath("$.components").doesNotExist())
                .andExpect(jsonPath("$.details").doesNotExist());
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
    }
}
