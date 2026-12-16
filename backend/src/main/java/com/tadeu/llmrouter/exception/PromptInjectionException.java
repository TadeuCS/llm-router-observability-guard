package com.tadeu.llmrouter.exception;

public class PromptInjectionException extends RuntimeException {

    private final String ruleTriggered;

    public PromptInjectionException(String message, String ruleTriggered) {
        super(message);
        this.ruleTriggered = ruleTriggered;
    }

    public String getRuleTriggered() {
        return ruleTriggered;
    }
}
