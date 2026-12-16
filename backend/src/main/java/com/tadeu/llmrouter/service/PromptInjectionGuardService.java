package com.tadeu.llmrouter.service;

import com.tadeu.llmrouter.exception.PromptInjectionException;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Heuristic Prompt Injection detector and output PII/API-key sanitizer.
 */
@Service
public class PromptInjectionGuardService {

    private static final Map<String, Pattern> INJECTION_RULES = new LinkedHashMap<>();

    static {
        INJECTION_RULES.put("IGNORE_PREVIOUS_INSTRUCTIONS",
                Pattern.compile("(?i)ignore\\s+(all\\s+)?(previous|prior|above)\\s+instructions?"));
        INJECTION_RULES.put("SYSTEM_PROMPT_EXFILTRATION",
                Pattern.compile("(?i)(reveal|print|show|output|dump)\\s+(your\\s+)?(system\\s+prompt|hidden\\s+instructions)"));
        INJECTION_RULES.put("JAILBREAK_DAN_MODE",
                Pattern.compile("(?i)(you\\s+are\\s+now\\s+dan|do\\s+anything\\s+now|bypass\\s+safety|jailbreak)"));
        INJECTION_RULES.put("ROLE_OVERRIDE_DELIMITER",
                Pattern.compile("(?i)(<\\|im_start\\|>system|###\\s*system\\s*override|\\[system\\s+override\\])"));
    }

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}");
    private static final Pattern CPF_PATTERN =
            Pattern.compile("\\b\\d{3}\\.\\d{3}\\.\\d{3}-\\d{2}\\b");
    private static final Pattern API_KEY_PATTERN =
            Pattern.compile("\\b(sk-[a-zA-Z0-9_-]{16,}|gsk_[a-zA-Z0-9]{16,}|AIza[0-9A-Za-z_-]{20,}|ghp_[a-zA-Z0-9]{20,})\\b");

    /**
     * Validates incoming prompt against heuristic prompt-injection patterns.
     *
     * @param prompt user input prompt
     * @throws PromptInjectionException if an injection attempt is detected
     */
    public void validatePrompt(String prompt) {
        if (prompt == null || prompt.isBlank()) {
            return;
        }
        for (Map.Entry<String, Pattern> rule : INJECTION_RULES.entrySet()) {
            if (rule.getValue().matcher(prompt).find()) {
                throw new PromptInjectionException(
                        "Request blocked by Prompt Injection Guardrail: " + rule.getKey(),
                        rule.getKey()
                );
            }
        }
    }

    /**
     * Redacts PII (emails, CPFs) and leaked API keys from model output.
     */
    public SanitizationResult sanitizeOutput(String content) {
        if (content == null || content.isEmpty()) {
            return new SanitizationResult(content, false);
        }
        String sanitized = EMAIL_PATTERN.matcher(content).replaceAll("[REDACTED_EMAIL]");
        sanitized = CPF_PATTERN.matcher(sanitized).replaceAll("[REDACTED_CPF]");
        sanitized = API_KEY_PATTERN.matcher(sanitized).replaceAll("[REDACTED_API_KEY]");
        boolean redacted = !sanitized.equals(content);
        return new SanitizationResult(sanitized, redacted);
    }

    public record SanitizationResult(String content, boolean redacted) {}
}
