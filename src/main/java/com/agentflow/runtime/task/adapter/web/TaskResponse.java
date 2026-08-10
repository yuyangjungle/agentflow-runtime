package com.agentflow.runtime.task.adapter.web;

import com.agentflow.runtime.task.domain.AgentTask;
import com.agentflow.runtime.task.domain.TaskStatus;

import java.time.Instant;

public record TaskResponse(
        String taskId,
        String requestId,
        String userId,
        String goal,
        TaskStatus status,
        int currentStep,
        int maxSteps,
        int retryCount,
        String result,
        String errorCode,
        String promptVersion,
        String modelName,
        Instant createdAt,
        Instant updatedAt) {

    public static TaskResponse from(AgentTask task) {
        return new TaskResponse(task.taskId(), task.requestId(), task.userId(), task.goal(),
                task.status(), task.currentStep(), task.maxSteps(), task.retryCount(), task.result(),
                task.errorCode(), task.promptVersion(), task.modelName(), task.createdAt(), task.updatedAt());
    }
}
