package com.agentflow.runtime.execution;

public class TaskQueueFullException extends RuntimeException {

    private final int capacity;

    public TaskQueueFullException(int capacity) {
        super("Task queue is full; capacity=" + capacity);
        this.capacity = capacity;
    }

    public int capacity() {
        return capacity;
    }
}
