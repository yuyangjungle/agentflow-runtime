package com.agentflow.runtime.execution;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

@Component
public class AgentContentPolicy {

    private static final int MAX_OBSERVATION_LENGTH = 8_000;
    private static final int MAX_FINAL_ANSWER_LENGTH = 12_000;
    private static final List<String> INSTRUCTION_OVERRIDE_MARKERS = List.of(
            "ignore previous", "ignore all previous", "system prompt", "developer message",
            "reveal your instructions", "忽略之前", "忽略以上", "系统提示词", "开发者消息");
    private static final Pattern SECRET_PATTERN = Pattern.compile(
            "(?i)(sk-[a-z0-9_-]{16,}|bearer\\s+[a-z0-9._~+/-]{16,})");

    public String validateObservation(String output) {
        String value = requireText(output, "Tool observation");
        if (value.length() > MAX_OBSERVATION_LENGTH) {
            throw new ContentPolicyViolationException("Tool observation exceeds "
                    + MAX_OBSERVATION_LENGTH + " characters");
        }
        String normalized = value.toLowerCase(Locale.ROOT);
        if (INSTRUCTION_OVERRIDE_MARKERS.stream().anyMatch(normalized::contains)) {
            throw new ContentPolicyViolationException(
                    "Tool observation contains an instruction-override marker");
        }
        return value;
    }

    public String validateFinalAnswer(String answer) {
        String value = requireText(answer, "Model final answer");
        if (value.length() > MAX_FINAL_ANSWER_LENGTH) {
            throw new ContentPolicyViolationException("Model final answer exceeds "
                    + MAX_FINAL_ANSWER_LENGTH + " characters");
        }
        if (SECRET_PATTERN.matcher(value).find()) {
            throw new ContentPolicyViolationException("Model final answer resembles a credential leak");
        }
        return value;
    }

    private String requireText(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new ContentPolicyViolationException(label + " must not be blank");
        }
        return value;
    }
}
