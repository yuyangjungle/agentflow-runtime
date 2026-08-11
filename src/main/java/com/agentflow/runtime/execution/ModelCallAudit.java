package com.agentflow.runtime.execution;

import java.time.Instant;

public record ModelCallAudit(
        String callId,
        String taskId,
        String modelName,
        String outcome,
        String decisionType,
        int promptTokens,
        int completionTokens,
        int totalTokens,
        long durationMs,
        String errorCode,
        boolean retryable,
        Instant createdAt) {
}
