package com.tadeu.llmrouter.web;

import com.tadeu.llmrouter.exception.AllProvidersFailedException;
import com.tadeu.llmrouter.exception.PromptInjectionException;
import com.tadeu.llmrouter.exception.RateLimitedException;
import com.tadeu.llmrouter.model.ChatCompletionRequest;
import com.tadeu.llmrouter.model.ChatCompletionResponse;
import com.tadeu.llmrouter.model.LlmTier;
import com.tadeu.llmrouter.service.MetricsService;
import com.tadeu.llmrouter.service.RouterService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({ChatController.class})
@org.springframework.context.annotation.Import(ClientIpResolver.class)
@org.springframework.boot.context.properties.EnableConfigurationProperties(com.tadeu.llmrouter.config.LlmRouterProperties.class)
@ActiveProfiles("test")
@DisplayName("POST /api/v1/chat/completions")
class ChatControllerTest {

    private static final String URL = "/api/v1/chat/completions";

    @Autowired MockMvc mvc;
    @MockitoBean RouterService router;
    @MockitoBean MetricsService metrics;

    @Test
    @DisplayName("200 devolve ChatCompletionResponse conforme o contrato e repassa headers ao roteador")
    void returnsContractShapedResponse() throws Exception {
        when(router.complete(any(), any(), any())).thenReturn(new ChatCompletionResponse("t1", "groq", "llama",
                LlmTier.TIER_1_FAST_FREE, "ola", 12, 0.0, 0.01, false, false, false, Instant.parse("2026-01-01T00:00:00Z")));

        MvcResult r = mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", "k-1").header("X-Client-Id", "web")
                        .content("{\"prompt\":\"oi\",\"taskType\":\"code\",\"preferredTier\":\"TIER_2_CODE_FREE\",\"maxBudgetUsd\":0.5}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tierUsed").value("TIER_1_FAST_FREE"))
                .andReturn();

        OpenApiContract.assertResponse("/api/v1/chat/completions", "post", 200, r.getResponse().getContentAsString());
        ArgumentCaptor<ChatCompletionRequest> req = ArgumentCaptor.forClass(ChatCompletionRequest.class);
        verify(router).complete(req.capture(), eq("web"), eq("k-1"));
        assertThat(req.getValue().taskType()).isEqualTo("code");
        assertThat(req.getValue().preferredTier()).isEqualTo(LlmTier.TIER_2_CODE_FREE);
    }

    @Test
    @DisplayName("sem X-Client-Id e sem X-Forwarded-For usa o IP remoto como cliente")
    void fallsBackToRemoteAddress() throws Exception {
        when(router.complete(any(), any(), any())).thenReturn(null);

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"prompt\":\"oi\"}").with(r -> {
            r.setRemoteAddr("10.1.2.3");
            return r;
        }));

        verify(router).complete(any(), eq("10.1.2.3"), isNull());
    }

    @Test
    @DisplayName("atrás de proxy confiável deriva o cliente do IP real em X-Forwarded-For")
    void usesForwardedForFromTrustedProxy() throws Exception {
        when(router.complete(any(), any(), any())).thenReturn(null);

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).header("X-Forwarded-For", "203.0.113.9")
                .content("{\"prompt\":\"oi\"}").with(r -> {
                    r.setRemoteAddr("127.0.0.1");
                    return r;
                }));

        verify(router).complete(any(), eq("203.0.113.9"), isNull());
    }

    @Test
    @DisplayName("por padrão, peer de rede privada não é proxy confiável e não forja X-Forwarded-For")
    void ignoresForwardedForFromPrivateNetworkPeerByDefault() throws Exception {
        when(router.complete(any(), any(), any())).thenReturn(null);

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).header("X-Forwarded-For", "203.0.113.9")
                .content("{\"prompt\":\"oi\"}").with(r -> {
                    r.setRemoteAddr("172.28.0.9");
                    return r;
                }));

        verify(router).complete(any(), eq("172.28.0.9"), isNull());
    }

    @Test
    @DisplayName("X-Forwarded-For de peer não confiável é ignorado")
    void ignoresForwardedForFromUntrustedPeer() throws Exception {
        when(router.complete(any(), any(), any())).thenReturn(null);

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).header("X-Forwarded-For", "203.0.113.9")
                .content("{\"prompt\":\"oi\"}").with(r -> {
                    r.setRemoteAddr("198.51.100.7");
                    return r;
                }));

        verify(router).complete(any(), eq("198.51.100.7"), isNull());
    }

    @Test
    @DisplayName("400 para prompt vazio, JSON inválido, tier inválido e Idempotency-Key longa, no formato de erro")
    void validationErrors() throws Exception {
        for (String body : new String[]{"{\"prompt\":\"\"}", "{}", "{nao json", "{\"prompt\":\"x\",\"preferredTier\":\"TIER_9\"}"}) {
            MvcResult r = mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").exists()).andReturn();
            OpenApiContract.assertResponse("/api/v1/chat/completions", "post", 400, r.getResponse().getContentAsString());
        }
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key", "k".repeat(129))
                .content("{\"prompt\":\"oi\"}")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_HEADER"));
    }

    @Test
    @DisplayName("403 PROMPT_INJECTION_BLOCKED")
    void injectionBlocked() throws Exception {
        when(router.complete(any(), any(), any())).thenThrow(new PromptInjectionException("blocked", "JAILBREAK_DAN_MODE"));

        MvcResult r = mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"prompt\":\"oi\"}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PROMPT_INJECTION_BLOCKED")).andReturn();
        OpenApiContract.assertResponse("/api/v1/chat/completions", "post", 403, r.getResponse().getContentAsString());
    }

    @Test
    @DisplayName("429 RATE_LIMITED com header Retry-After")
    void rateLimited() throws Exception {
        when(router.complete(any(), any(), any())).thenThrow(new RateLimitedException(17));

        MvcResult r = mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"prompt\":\"oi\"}"))
                .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After", "17"))
                .andExpect(jsonPath("$.code").value("RATE_LIMITED")).andReturn();
        OpenApiContract.assertResponse("/api/v1/chat/completions", "post", 429, r.getResponse().getContentAsString());
    }

    @Test
    @DisplayName("502 ALL_PROVIDERS_FAILED, conforme o contrato")
    void allProvidersFailed() throws Exception {
        when(router.complete(any(), any(), any())).thenThrow(new AllProvidersFailedException());

        MvcResult r = mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"prompt\":\"oi\"}"))
                .andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("ALL_PROVIDERS_FAILED")).andReturn();
        OpenApiContract.assertResponse("/api/v1/chat/completions", "post", 502, r.getResponse().getContentAsString());
    }

    @Test
    @DisplayName("409 IDEMPOTENCY_KEY_REUSED quando a mesma Idempotency-Key chega com outro payload")
    void idempotencyKeyReused() throws Exception {
        when(router.complete(any(), any(), any())).thenThrow(new com.tadeu.llmrouter.exception.IdempotencyKeyReusedException());

        MvcResult r = mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key", "k-1")
                        .content("{\"prompt\":\"outro\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED")).andReturn();
        OpenApiContract.assertResponse("/api/v1/chat/completions", "post", 409, r.getResponse().getContentAsString());
    }

    @Test
    @DisplayName("500 genérico não vaza mensagem nem stack")
    void unexpectedErrorIsGeneric() throws Exception {
        when(router.complete(any(), any(), any())).thenThrow(new IllegalStateException("jdbc:postgresql://segredo senha=123"));

        MvcResult r = mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"prompt\":\"oi\"}"))
                .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.code").value("INTERNAL_ERROR")).andReturn();

        String body = r.getResponse().getContentAsString();
        assertThat(body).doesNotContain("segredo").doesNotContain("senha").doesNotContain("at com.");
        OpenApiContract.assertResponse("/api/v1/chat/completions", "post", 500, body);
    }

    @Test
    @DisplayName("método não suportado devolve 405 no formato de erro")
    void methodNotAllowedUsesErrorShape() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(URL))
                .andExpect(status().isMethodNotAllowed()).andExpect(jsonPath("$.error").exists()).andExpect(jsonPath("$.code").exists());
    }

    @Test
    @DisplayName("propaga o traceId do filtro no header e no corpo de erro")
    void traceIdPresentInHeaderAndError() throws Exception {
        when(router.complete(any(), any(), any())).thenThrow(new AllProvidersFailedException());

        MvcResult r = mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"prompt\":\"oi\"}")).andReturn();

        String header = r.getResponse().getHeader("X-Trace-Id");
        assertThat(header).isNotBlank();
        assertThat(r.getResponse().getContentAsString()).contains(header);
    }
}
