package com.tadeu.llmrouter.web;

import com.tadeu.llmrouter.exception.BadRequestException;
import com.tadeu.llmrouter.model.ChatCompletionRequest;
import com.tadeu.llmrouter.model.ChatCompletionResponse;
import com.tadeu.llmrouter.service.RouterService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class ChatController {

    private static final int MAX_IDEMPOTENCY_KEY = 128;
    private static final int MAX_CLIENT_ID = 64;


    private final RouterService router;
    private final ClientIpResolver clientIps;

    public ChatController(RouterService router, ClientIpResolver clientIps) {
        this.router = router;
        this.clientIps = clientIps;
    }

    /**
     * X-Client-Id is client-supplied and therefore spoofable: it only identifies well-behaved callers. Without it the
     * client is the real IP, resolved by {@link ClientIpResolver} (X-Forwarded-For only from trusted proxies).
     */
    @PostMapping("/chat/completions")
    public ChatCompletionResponse complete(@Valid @RequestBody ChatCompletionRequest request,
                                           @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                           @RequestHeader(value = "X-Client-Id", required = false) String clientId,
                                           HttpServletRequest http) {
        if (idempotencyKey != null && idempotencyKey.length() > MAX_IDEMPOTENCY_KEY) {
            throw new BadRequestException("INVALID_HEADER", "Idempotency-Key must have at most " + MAX_IDEMPOTENCY_KEY + " characters");
        }
        if (clientId != null && clientId.length() > MAX_CLIENT_ID) {
            throw new BadRequestException("INVALID_HEADER", "X-Client-Id must have at most " + MAX_CLIENT_ID + " characters");
        }
        String client = clientId == null || clientId.isBlank() ? clientIps.resolve(http) : clientId.strip();
        return router.complete(request, client, idempotencyKey);
    }
}
