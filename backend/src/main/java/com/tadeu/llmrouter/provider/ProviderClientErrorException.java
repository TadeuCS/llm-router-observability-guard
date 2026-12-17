package com.tadeu.llmrouter.provider;

/**
 * Non-retryable 4xx answer other than 429 (400/401/404...): a configuration or request problem, not provider
 * ill-health, so the circuit breakers ignore it (see {@code ignoreExceptions} in application.yml).
 */
public class ProviderClientErrorException extends ProviderException {

    public ProviderClientErrorException(String message, String provider, String model, int status) {
        super(message, provider, model, false, status, null);
    }
}
