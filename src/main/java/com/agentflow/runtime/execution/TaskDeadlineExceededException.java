package com.agentflow.runtime.execution;

public class TaskDeadlineExceededException extends RuntimeException {

    public TaskDeadlineExceededException(String stage) {
        super("Task timeout budget exhausted during " + stage);
    }
}
