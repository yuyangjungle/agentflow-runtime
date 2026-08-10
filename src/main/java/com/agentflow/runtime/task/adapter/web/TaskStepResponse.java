package com.agentflow.runtime.task.adapter.web;

import com.agentflow.runtime.task.domain.TaskActionType;
import com.agentflow.runtime.task.domain.TaskStep;

import java.time.Instant;

public record TaskStepResponse(
        String stepId,
        int sequence,
        TaskActionType actionType,
        String toolName,
        String inputSummary,
        String outputSummary,
        String status,
        long durationMs,
        int retryCount,
        Instant createdAt) {

    public static TaskStepResponse from(TaskStep step) {
        return new TaskStepResponse(step.stepId(), step.sequence(), step.actionType(), step.toolName(),
                step.inputSummary(), step.outputSummary(), step.status(), step.durationMs(),
                step.retryCount(), step.createdAt());
    }
}
