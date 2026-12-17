package com.tadeu.llmrouter.exception;

import com.tadeu.llmrouter.model.ApiError;
import com.tadeu.llmrouter.service.TraceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.stream.Collectors;

/** Every error leaves the API as {@link ApiError}; unexpected errors never expose messages or stack traces. */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(PromptInjectionException.class)
    public ResponseEntity<ApiError> handlePromptInjection(PromptInjectionException ex) {
        return error(HttpStatus.FORBIDDEN, "PROMPT_INJECTION_BLOCKED", ex.getMessage());
    }

    @ExceptionHandler(RateLimitedException.class)
    public ResponseEntity<ApiError> handleRateLimited(RateLimitedException ex) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.retryAfterSeconds()))
                .body(body("Rate limit exceeded", "RATE_LIMITED"));
    }

    @ExceptionHandler(AllProvidersFailedException.class)
    public ResponseEntity<ApiError> handleAllProvidersFailed(AllProvidersFailedException ex) {
        return error(HttpStatus.BAD_GATEWAY, "ALL_PROVIDERS_FAILED", ex.getMessage());
    }

    @ExceptionHandler(IdempotencyKeyReusedException.class)
    public ResponseEntity<ApiError> handleIdempotencyKeyReused(IdempotencyKeyReusedException ex) {
        return error(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", ex.getMessage());
    }

    @ExceptionHandler(BadRequestException.class)
    public ResponseEntity<ApiError> handleBadRequest(BadRequestException ex) {
        return error(HttpStatus.BAD_REQUEST, ex.code(), ex.getMessage());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(Exception ex) {
        log.error("Unexpected error", ex);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Internal server error");
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object payload, HttpHeaders headers,
                                                              HttpStatusCode status, WebRequest request) {
        String code = status.value() == 400 ? "BAD_REQUEST" : HttpStatus.valueOf(status.value()).name();
        String message = HttpStatus.valueOf(status.value()).getReasonPhrase();
        if (ex instanceof MethodArgumentNotValidException manv) {
            code = "VALIDATION_ERROR";
            message = manv.getBindingResult().getFieldErrors().stream()
                    .map(f -> f.getField() + ": " + f.getDefaultMessage()).collect(Collectors.joining("; "));
        } else if (ex instanceof HttpMessageNotReadableException) {
            code = "INVALID_REQUEST";
            message = "Malformed or invalid JSON body";
        }
        return ResponseEntity.status(status).headers(headers).body(body(message, code));
    }

    private static ResponseEntity<ApiError> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(body(message, code));
    }

    private static ApiError body(String message, String code) {
        return new ApiError(message, code, TraceContext.currentOrNull());
    }
}
