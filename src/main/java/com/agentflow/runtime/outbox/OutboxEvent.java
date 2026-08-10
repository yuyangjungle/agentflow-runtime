package com.agentflow.runtime.outbox;

import java.time.Instant;

public record OutboxEvent(
        String eventId,
        String taskId,
        String eventType,
        OutboxStatus status,
        int attemptCount,
        Instant nextAttemptAt,
        String lastError,
        Instant createdAt,
        Instant dispatchedAt,
        Instant consumedAt) {
}
