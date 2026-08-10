package com.agentflow.runtime.task.domain;

public class InvalidTaskTransitionException extends RuntimeException {

    public InvalidTaskTransitionException(TaskStatus current, TaskStatus target) {
        super("Task cannot transition from " + current + " to " + target);
    }
}
