package com.tadeu.llmrouter.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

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

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    /** Bounded pool for notifications; when the queue is full the task is rejected and counted, never blocking requests. */
    @Bean(destroyMethod = "shutdown")
    public Executor alertExecutor() {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(2, 4, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(500));
        pool.setThreadFactory(r -> {
            Thread t = new Thread(r, "alert-dispatch");
            t.setDaemon(true);
            return t;
        });
        return pool;
    }
}
