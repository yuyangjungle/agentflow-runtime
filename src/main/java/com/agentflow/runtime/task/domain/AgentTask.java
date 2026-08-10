package com.agentflow.runtime.task.domain;

import java.time.Instant;
import java.util.Objects;

public final class AgentTask {

    private final String taskId;
    private final String requestId;
    private final String userId;
    private final String goal;
    private final int maxSteps;
    private final int maxRetries;
    private final int timeoutSeconds;
    private final FailureMode failureMode;
    private final Instant createdAt;

    private TaskStatus status;
    private int currentStep;
    private int retryCount;
    private String result;
    private String errorCode;
    private String promptVersion;
    private String modelName;
    private Instant updatedAt;

    public AgentTask(
            String taskId,
            String requestId,
            String userId,
            String goal,
            int maxSteps,
            int maxRetries,
            int timeoutSeconds,
            FailureMode failureMode,
            String promptVersion,
            String modelName,
            Instant now) {
        this.taskId = requireText(taskId, "taskId");
        this.requestId = requireText(requestId, "requestId");
        this.userId = requireText(userId, "userId");
        this.goal = requireText(goal, "goal");
        if (maxSteps < 1 || maxSteps > 8) {
            throw new IllegalArgumentException("maxSteps must be between 1 and 8");
        }
        if (maxRetries < 0 || maxRetries > 3) {
            throw new IllegalArgumentException("maxRetries must be between 0 and 3");
        }
        if (timeoutSeconds < 1 || timeoutSeconds > 300) {
            throw new IllegalArgumentException("timeoutSeconds must be between 1 and 300");
        }
        this.maxSteps = maxSteps;
        this.maxRetries = maxRetries;
        this.timeoutSeconds = timeoutSeconds;
        this.failureMode = Objects.requireNonNull(failureMode, "failureMode");
        this.promptVersion = requireText(promptVersion, "promptVersion");
        this.modelName = requireText(modelName, "modelName");
        this.createdAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
        this.status = TaskStatus.CREATED;
    }

    public static AgentTask rehydrate(
            String taskId,
            String requestId,
            String userId,
            String goal,
            int maxSteps,
            int maxRetries,
            int timeoutSeconds,
            FailureMode failureMode,
            String promptVersion,
            String modelName,
            Instant createdAt,
            Instant updatedAt,
            TaskStatus status,
            int currentStep,
            int retryCount,
            String result,
            String errorCode) {
        AgentTask task = new AgentTask(taskId, requestId, userId, goal, maxSteps, maxRetries,
                timeoutSeconds, failureMode, promptVersion, modelName, createdAt);
        task.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        task.status = Objects.requireNonNull(status, "status");
        task.currentStep = currentStep;
        task.retryCount = retryCount;
        task.result = result;
        task.errorCode = errorCode;
        return task;
    }

    public void transitionTo(TaskStatus target, Instant now) {
        Objects.requireNonNull(target, "target");
        if (!status.canTransitionTo(target)) {
            throw new InvalidTaskTransitionException(status, target);
        }
        status = target;
        updatedAt = Objects.requireNonNull(now, "now");
    }

    public void advanceStep(Instant now) {
        if (status.isTerminal()) {
            throw new IllegalStateException("Terminal task cannot advance");
        }
        if (currentStep >= maxSteps) {
            throw new IllegalStateException("Task exceeded maxSteps=" + maxSteps);
        }
        currentStep++;
        updatedAt = Objects.requireNonNull(now, "now");
    }

    public void recordRetry(String errorCode, Instant now) {
        if (retryCount >= maxRetries) {
            throw new IllegalStateException("Task exceeded maxRetries=" + maxRetries);
        }
        this.retryCount++;
        this.errorCode = requireText(errorCode, "errorCode");
        transitionTo(TaskStatus.RETRYING, now);
    }

    public void complete(String result, Instant now) {
        this.result = requireText(result, "result");
        this.errorCode = null;
        transitionTo(TaskStatus.SUCCEEDED, now);
    }

    public void fail(String errorCode, Instant now) {
        this.errorCode = requireText(errorCode, "errorCode");
        transitionTo(TaskStatus.FAILED, now);
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value;
    }

    public String taskId() { return taskId; }
    public String requestId() { return requestId; }
    public String userId() { return userId; }
    public String goal() { return goal; }
    public int maxSteps() { return maxSteps; }
    public int maxRetries() { return maxRetries; }
    public int timeoutSeconds() { return timeoutSeconds; }
    public FailureMode failureMode() { return failureMode; }
    public Instant createdAt() { return createdAt; }
    public TaskStatus status() { return status; }
    public int currentStep() { return currentStep; }
    public int retryCount() { return retryCount; }
    public String result() { return result; }
    public String errorCode() { return errorCode; }
    public String promptVersion() { return promptVersion; }
    public String modelName() { return modelName; }
    public Instant updatedAt() { return updatedAt; }
}
