package com.tadeu.llmrouter.provider;

/** Never carries the prompt, keys or response bodies in its message. */
public class ProviderException extends RuntimeException {

    private final String provider;
    private final String model;
    private final boolean retryable;

    public ProviderException(String message, String provider, String model, boolean retryable, Throwable cause) {
        super(message, cause);
        this.provider = provider;
        this.model = model;
        this.retryable = retryable;
    }

    public String provider() { return provider; }

    public String model() { return model; }

    public boolean isRetryable() { return retryable; }
}
