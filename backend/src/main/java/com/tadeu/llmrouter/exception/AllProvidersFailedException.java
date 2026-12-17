package com.tadeu.llmrouter.exception;

public class AllProvidersFailedException extends RuntimeException {

    public AllProvidersFailedException() {
        super("All LLM providers failed or are unavailable");
    }
}
