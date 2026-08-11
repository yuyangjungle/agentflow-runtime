package com.agentflow.runtime.task.domain;

public class TaskLeaseLostException extends RuntimeException {
    public TaskLeaseLostException(String taskId, String ownerId) {
        super("Task lease is no longer owned: taskId=" + taskId + ", ownerId=" + ownerId);
    }
}
