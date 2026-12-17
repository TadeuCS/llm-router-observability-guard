package com.tadeu.llmrouter.provider;

/** Never carries the prompt, keys or response bodies in its message. */
public class ProviderException extends RuntimeException {

    private final String provider;
    private final String model;
    private final boolean retryable;
    private final int status;

    public ProviderException(String message, String provider, String model, boolean retryable, Throwable cause) {
        this(message, provider, model, retryable, 0, cause);
    }

    /** @param status HTTP status of the provider answer, or 0 when there was none (I/O failure, unreadable body) */
    public ProviderException(String message, String provider, String model, boolean retryable, int status, Throwable cause) {
        super(message, cause);
        this.provider = provider;
        this.model = model;
        this.retryable = retryable;
        this.status = status;
    }

    public String provider() { return provider; }

    public String model() { return model; }

    public boolean isRetryable() { return retryable; }

    /** HTTP 429: not retried against the same model (see TierInvoker); the router moves to the next model/tier. */
    public boolean isRateLimited() { return status == 429; }
}
