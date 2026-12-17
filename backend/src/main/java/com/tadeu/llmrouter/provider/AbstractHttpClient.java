package com.tadeu.llmrouter.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.tadeu.llmrouter.model.LlmTier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConversionException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.ResourceAccessException;

import java.util.function.Consumer;

/** Shared HTTP plumbing: base URL comes only from configuration (no user-controlled URLs, hence no SSRF). */
abstract class AbstractHttpClient implements LlmProviderClient {

    private final LlmTier tier;
    private final String provider;
    private final String model;
    private final boolean enabled;
    private final RestClient client;

    AbstractHttpClient(RestClient.Builder builder, LlmTier tier, String provider, String baseUrl, String model, boolean enabled) {
        this.tier = tier;
        this.provider = provider;
        this.model = model;
        this.enabled = enabled;
        RestClient.Builder b = builder.clone();
        this.client = (baseUrl == null || baseUrl.isBlank() ? b : b.baseUrl(baseUrl)).build();
    }

    @Override public LlmTier tier() { return tier; }
    @Override public String provider() { return provider; }
    @Override public String model() { return model; }
    @Override public boolean enabled() { return enabled; }

    protected JsonNode post(String uri, Consumer<HttpHeaders> headers, Object body) {
        try {
            JsonNode node = client.post().uri(uri)
                    .contentType(MediaType.APPLICATION_JSON)
                    .headers(headers)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
            return node == null ? com.fasterxml.jackson.databind.node.MissingNode.getInstance() : node;
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            String message = provider + " returned HTTP " + status;
            if (status >= 400 && status < 500 && status != 429) {
                throw new ProviderClientErrorException(message, provider, model, status);
            }
            throw new ProviderException(message, provider, model, status == 429 || status >= 500, status, null);
        } catch (ResourceAccessException e) {
            throw new ProviderException(provider + " I/O failure: " + e.getClass().getSimpleName(), provider, model, true, null);
        } catch (RestClientException | HttpMessageConversionException e) {
            // 200 with an unparseable body (HTML from a gateway, truncated JSON, wrong content type). Not retried:
            // the body is deterministic garbage, so the router moves on to the next client/tier. Body is never echoed.
            throw new ProviderException(provider + " returned an unreadable response: " + e.getClass().getSimpleName(),
                    provider, model, false, null);
        }
    }

    protected ProviderResult result(String content, long in, long out) {
        if (content == null || content.isBlank()) {
            throw new ProviderException(provider + " returned an empty response", provider, model, false, null);
        }
        return new ProviderResult(provider, model, content, in, out);
    }
}
