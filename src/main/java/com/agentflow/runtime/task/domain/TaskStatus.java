package com.agentflow.runtime.task.domain;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

public enum TaskStatus {
    CREATED,
    QUEUED,
    RUNNING,
    WAITING_MODEL,
    WAITING_TOOL,
    RETRYING,
    SUCCEEDED,
    FAILED,
    CANCELLED;

    private static final Map<TaskStatus, Set<TaskStatus>> ALLOWED_TRANSITIONS = Map.of(
            CREATED, EnumSet.of(QUEUED, CANCELLED),
            QUEUED, EnumSet.of(RUNNING, CANCELLED),
            RUNNING, EnumSet.of(WAITING_MODEL, WAITING_TOOL, RETRYING, SUCCEEDED, FAILED, CANCELLED),
            WAITING_MODEL, EnumSet.of(RUNNING, RETRYING, FAILED, CANCELLED),
            WAITING_TOOL, EnumSet.of(RUNNING, RETRYING, FAILED, CANCELLED),
            RETRYING, EnumSet.of(QUEUED, RUNNING, FAILED, CANCELLED),
            SUCCEEDED, EnumSet.noneOf(TaskStatus.class),
            FAILED, EnumSet.noneOf(TaskStatus.class),
            CANCELLED, EnumSet.noneOf(TaskStatus.class)
    );

    public boolean canTransitionTo(TaskStatus target) {
        return ALLOWED_TRANSITIONS.get(this).contains(target);
    }

    public boolean isTerminal() {
        return this == SUCCEEDED || this == FAILED || this == CANCELLED;
    }
}
