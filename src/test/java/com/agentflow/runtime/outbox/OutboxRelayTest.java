package com.agentflow.runtime.outbox;

import com.agentflow.runtime.execution.TaskQueue;
import com.agentflow.runtime.execution.TaskQueueFullException;
import com.agentflow.runtime.observability.RuntimeMetrics;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OutboxRelayTest {

    private static final Instant NOW = Instant.parse("2026-08-11T10:00:00Z");

    @Test
    void dispatchesDueEventAndLeasesItUntilWorkerAcknowledges() {
        OutboxRepository repository = mock(OutboxRepository.class);
        TaskQueue queue = mock(TaskQueue.class);
        RuntimeMetrics metrics = mock(RuntimeMetrics.class);
        OutboxEvent event = pendingEvent(0);
        when(repository.findDue(NOW, 10)).thenReturn(List.of(event));
        OutboxRelay relay = new OutboxRelay(repository, queue, Duration.ofSeconds(5), 10,
                Clock.fixed(NOW, ZoneOffset.UTC), metrics);

        relay.relay();

        verify(queue).publish("task-1");
        verify(repository).markDispatched("event-1", NOW, NOW.plusSeconds(5));
        verify(metrics).relayAttempted(false);
    }

    @Test
    void queueFailureKeepsEventPendingWithExponentialBackoff() {
        OutboxRepository repository = mock(OutboxRepository.class);
        TaskQueue queue = mock(TaskQueue.class);
        RuntimeMetrics metrics = mock(RuntimeMetrics.class);
        OutboxEvent event = pendingEvent(2);
        when(repository.findDue(NOW, 10)).thenReturn(List.of(event));
        org.mockito.Mockito.doThrow(new TaskQueueFullException(1)).when(queue).publish("task-1");
        OutboxRelay relay = new OutboxRelay(repository, queue, Duration.ofSeconds(5), 10,
                Clock.fixed(NOW, ZoneOffset.UTC), metrics);

        relay.relay();

        verify(repository).markFailed(eq("event-1"), any(), eq(NOW.plusMillis(400)));
        verify(metrics).relayFailed();
    }

    private OutboxEvent pendingEvent(int attempts) {
        return new OutboxEvent("event-1", "task-1", "TASK_DISPATCH", OutboxStatus.PENDING,
                attempts, NOW, null, NOW, null, null);
    }
}
