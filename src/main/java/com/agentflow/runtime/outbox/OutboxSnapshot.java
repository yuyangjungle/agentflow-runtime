package com.agentflow.runtime.outbox;

import java.time.Instant;

public record OutboxSnapshot(
        long pendingEvents,
        long dispatchedEvents,
        long consumedEvents,
        long failedEvents,
        long totalDispatchAttempts,
        Instant oldestOutstandingAt,
        long oldestOutstandingAgeMs,
        Instant observedAt) {
}
