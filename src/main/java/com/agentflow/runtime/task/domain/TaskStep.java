package com.agentflow.runtime.task.domain;

import java.time.Instant;

public record TaskStep(
        String stepId,
        String taskId,
        int sequence,
        TaskActionType actionType,
        String toolName,
        String inputSummary,
        String outputSummary,
        String status,
        long durationMs,
        int retryCount,
        Instant createdAt) {
}
