package com.agentflow.runtime.task.application;

import com.agentflow.runtime.task.domain.FailureMode;

public record CreateTaskCommand(
        String requestId,
        String userId,
        String goal,
        int maxSteps,
        int timeoutSeconds,
        FailureMode failureMode,
        String promptVersion) {
}
