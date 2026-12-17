package com.tadeu.llmrouter.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

@Configuration
public class AppConfig {

    /** Shared builder: every outbound call (providers, Discord, LangSmith) gets the configured timeouts. */
    @Bean
    public RestClient.Builder restClientBuilder(LlmRouterProperties props) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(props.http().connectTimeoutMs()));
        factory.setReadTimeout(Duration.ofMillis(props.http().readTimeoutMs()));
        return RestClient.builder().requestFactory(factory);
    }
}
