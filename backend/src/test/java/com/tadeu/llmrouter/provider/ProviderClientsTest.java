package com.tadeu.llmrouter.provider;

import com.tadeu.llmrouter.TestFixtures;
import com.tadeu.llmrouter.model.LlmTier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@DisplayName("Clientes de provedores LLM")
class ProviderClientsTest {

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final com.tadeu.llmrouter.config.LlmRouterProperties props = TestFixtures.properties();

    @Test
    @DisplayName("Anthropic envia x-api-key e extrai texto e uso de tokens")
    void anthropicParsesTextAndUsage() {
        server.expect(requestTo("https://anthropic.test/v1/messages"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("x-api-key", "ak"))
                .andExpect(header("anthropic-version", "2023-06-01"))
                .andExpect(jsonPath("$.model").value("claude-test"))
                .andExpect(jsonPath("$.messages[0].content").value("oi"))
                .andRespond(withSuccess("{\"content\":[{\"type\":\"text\",\"text\":\"ola\"}],\"usage\":{\"input_tokens\":7,\"output_tokens\":3}}",
                        MediaType.APPLICATION_JSON));

        ProviderResult r = new AnthropicClient(builder, props.tier0()).complete("oi");

        assertThat(r.content()).isEqualTo("ola");
        assertThat(r.inputTokens()).isEqualTo(7);
        assertThat(r.outputTokens()).isEqualTo(3);
        assertThat(r.provider()).isEqualTo("anthropic");
        server.verify();
    }

    @Test
    @DisplayName("Gemini envia a chave em header (nunca na URL) e extrai o texto")
    void geminiSendsKeyInHeader() {
        server.expect(requestTo("https://gemini.test/v1beta/models/gemini-test:generateContent"))
                .andExpect(header("x-goog-api-key", "gk"))
                .andRespond(withSuccess("{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"ola\"}]}}],"
                        + "\"usageMetadata\":{\"promptTokenCount\":5,\"candidatesTokenCount\":2}}", MediaType.APPLICATION_JSON));

        ProviderResult r = new GeminiClient(builder, props.tier0()).complete("oi");

        assertThat(r.content()).isEqualTo("ola");
        assertThat(r.inputTokens()).isEqualTo(5);
        assertThat(r.outputTokens()).isEqualTo(2);
    }

    @Test
    @DisplayName("Cliente OpenAI-compatível usa Bearer e o caminho configurado")
    void openAiCompatibleUsesBearer() {
        server.expect(requestTo("https://groq.test/openai/v1/chat/completions"))
                .andExpect(header("Authorization", "Bearer gsk"))
                .andExpect(jsonPath("$.model").value("llama-test"))
                .andRespond(withSuccess("{\"choices\":[{\"message\":{\"content\":\"ola\"}}],"
                        + "\"usage\":{\"prompt_tokens\":4,\"completion_tokens\":1}}", MediaType.APPLICATION_JSON));

        OpenAiCompatibleClient c = new OpenAiCompatibleClient(builder, LlmTier.TIER_1_FAST_FREE, "groq",
                "https://groq.test/openai/v1", "/chat/completions", "gsk", "llama-test", true);

        assertThat(c.complete("oi").content()).isEqualTo("ola");
    }

    @Test
    @DisplayName("Cliente local não envia Authorization")
    void localClientSendsNoAuthorization() {
        server.expect(requestTo("http://local.test:11434/v1/chat/completions"))
                .andExpect(request -> assertThat(request.getHeaders().containsKey("Authorization")).isFalse())
                .andRespond(withSuccess("{\"choices\":[{\"message\":{\"content\":\"ola\"}}]}", MediaType.APPLICATION_JSON));

        OpenAiCompatibleClient c = new OpenAiCompatibleClient(builder, LlmTier.TIER_3_LOCAL, "local",
                "http://local.test:11434", "/v1/chat/completions", null, "qwen-local", true);

        ProviderResult r = c.complete("oi");

        assertThat(r.content()).isEqualTo("ola");
        assertThat(r.inputTokens()).isZero();
    }

    @Test
    @DisplayName("HTTP 429 e 5xx geram exceção retentável")
    void rateLimitAndServerErrorsAreRetryable() {
        OpenAiCompatibleClient c = groq();
        server.expect(requestTo("https://groq.test/openai/v1/chat/completions")).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        server.expect(requestTo("https://groq.test/openai/v1/chat/completions")).andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        assertThatThrownBy(() -> c.complete("oi"))
                .isInstanceOfSatisfying(ProviderException.class, e -> {
                    assertThat(e.isRetryable()).isTrue();
                    assertThat(e.isRateLimited()).isTrue();
                });
        assertThatThrownBy(() -> c.complete("oi"))
                .isInstanceOfSatisfying(ProviderException.class, e -> {
                    assertThat(e.isRetryable()).isTrue();
                    assertThat(e.isRateLimited()).isFalse();
                });
    }

    @Test
    @DisplayName("HTTP 4xx (exceto 429) gera exceção não retentável sem vazar o prompt")
    void clientErrorIsNotRetryable() {
        server.expect(requestTo("https://groq.test/openai/v1/chat/completions")).andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThatThrownBy(() -> groq().complete("segredo-no-prompt"))
                .isInstanceOfSatisfying(ProviderClientErrorException.class, e -> {
                    assertThat(e.isRetryable()).isFalse();
                    assertThat(e.getMessage()).doesNotContain("segredo-no-prompt").contains("401");
                    assertThat(e.provider()).isEqualTo("groq");
                    assertThat(e.model()).isEqualTo("llama-test");
                });
    }

    @Test
    @DisplayName("Erro de IO (timeout/conexão) gera exceção retentável")
    void ioErrorIsRetryable() {
        server.expect(requestTo("https://groq.test/openai/v1/chat/completions")).andRespond(withException(new IOException("boom")));

        assertThatThrownBy(() -> groq().complete("oi"))
                .isInstanceOfSatisfying(ProviderException.class, e -> assertThat(e.isRetryable()).isTrue());
    }

    @Test
    @DisplayName("Resposta sem texto vira exceção não retentável")
    void emptyResponseIsNotRetryable() {
        server.expect(requestTo("https://groq.test/openai/v1/chat/completions"))
                .andRespond(withSuccess("{\"choices\":[]}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> groq().complete("oi"))
                .isInstanceOfSatisfying(ProviderException.class, e -> assertThat(e.isRetryable()).isFalse());
    }

    @Test
    @DisplayName("Provedores sem chave ou desligados reportam enabled=false")
    void clientsWithoutKeyAreDisabled() {
        var t0 = new com.tadeu.llmrouter.config.LlmRouterProperties.Tier0Config("", null, "m", "g", "https://a.test", "https://g.test");

        assertThat(new AnthropicClient(builder, t0).enabled()).isFalse();
        assertThat(new GeminiClient(builder, t0).enabled()).isFalse();
        assertThat(new OpenAiCompatibleClient(builder, LlmTier.TIER_3_LOCAL, "local", "", "/x", null, "m", false).enabled()).isFalse();
        assertThat(new AnthropicClient(builder, props.tier0()).enabled()).isTrue();
        assertThat(new AnthropicClient(builder, props.tier0()).tier()).isEqualTo(LlmTier.TIER_0_COMPLEX);
    }

    @Test
    @DisplayName("ProviderClientFactory monta os clientes na ordem Anthropic, Gemini, Groq, OpenRouter (um por modelo), Local")
    void factoryBuildsClientsInOrder() {
        var clients = new ProviderConfig().providerClients(builder, props);

        assertThat(clients).extracting(LlmProviderClient::model)
                .containsExactly("claude-test", "gemini-test", "llama-test", "m1:free", "m2:free", "qwen-local");
        assertThat(clients).extracting(LlmProviderClient::tier).containsExactly(
                LlmTier.TIER_0_COMPLEX, LlmTier.TIER_0_COMPLEX, LlmTier.TIER_1_FAST_FREE,
                LlmTier.TIER_2_CODE_FREE, LlmTier.TIER_2_CODE_FREE, LlmTier.TIER_3_LOCAL);
    }

    private record Target(String name, String url, java.util.function.Function<RestClient.Builder, LlmProviderClient> factory) {}

    private java.util.List<Target> targets() {
        return java.util.List.of(
                new Target("anthropic", "https://anthropic.test/v1/messages", b -> new AnthropicClient(b, props.tier0())),
                new Target("gemini", "https://gemini.test/v1beta/models/gemini-test:generateContent", b -> new GeminiClient(b, props.tier0())),
                new Target("groq", "https://groq.test/openai/v1/chat/completions", b -> groq(b)),
                new Target("local", "http://local.test:11434/v1/chat/completions", b -> new OpenAiCompatibleClient(b, LlmTier.TIER_3_LOCAL,
                        "local", "http://local.test:11434", "/v1/chat/completions", null, "qwen-local", true)));
    }

    @Test
    @DisplayName("200 com corpo malformado (HTML, JSON sem o campo esperado, vazio) vira ProviderException não retentável nos 4 clientes")
    void malformedSuccessBodiesBecomeNonRetryableProviderException() {
        record Body(String payload, MediaType type) {}
        var bodies = java.util.List.of(new Body("<html>bad gateway</html>", MediaType.TEXT_HTML),
                new Body("<html>nao e json</html>", MediaType.APPLICATION_JSON),
                new Body("{\"unexpected\":true}", MediaType.APPLICATION_JSON),
                new Body("", MediaType.APPLICATION_JSON));
        for (Target t : targets()) {
            for (Body b : bodies) {
                RestClient.Builder rb = RestClient.builder();
                MockRestServiceServer srv = MockRestServiceServer.bindTo(rb).build();
                srv.expect(requestTo(t.url())).andRespond(withSuccess(b.payload(), b.type()));
                LlmProviderClient client = t.factory().apply(rb);

                assertThatThrownBy(() -> client.complete("oi"))
                        .as(t.name() + " com corpo " + b.payload())
                        .isInstanceOfSatisfying(ProviderException.class, e -> {
                            assertThat(e.isRetryable()).isFalse();
                            assertThat(e.getMessage()).doesNotContain("oi\"").doesNotContain("bad gateway");
                        });
            }
        }
    }

    private OpenAiCompatibleClient groq(RestClient.Builder b) {
        return new OpenAiCompatibleClient(b, LlmTier.TIER_1_FAST_FREE, "groq",
                "https://groq.test/openai/v1", "/chat/completions", "gsk", "llama-test", true);
    }

    private OpenAiCompatibleClient groq() {
        return new OpenAiCompatibleClient(builder, LlmTier.TIER_1_FAST_FREE, "groq",
                "https://groq.test/openai/v1", "/chat/completions", "gsk", "llama-test", true);
    }
}
