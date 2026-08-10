package com.agentflow.runtime.outbox;

public enum OutboxStatus {
    PENDING,
    DISPATCHED,
    CONSUMED
}
