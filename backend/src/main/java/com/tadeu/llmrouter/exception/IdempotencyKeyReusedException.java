package com.tadeu.llmrouter.exception;

/** Same client and Idempotency-Key, different payload: replaying the first answer would be wrong and unsafe. */
public class IdempotencyKeyReusedException extends RuntimeException {

    public IdempotencyKeyReusedException() {
        super("Idempotency-Key was already used with a different request payload");
    }
}
