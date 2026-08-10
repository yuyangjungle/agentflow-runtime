package com.agentflow.runtime.outbox;

import java.time.Instant;
import java.util.List;

public interface OutboxRepository {

    OutboxEvent appendTaskDispatch(String taskId, Instant now);

    List<OutboxEvent> findDue(Instant now, int limit);

    void markDispatched(String eventId, Instant dispatchedAt, Instant redeliverAt);

    void markFailed(String eventId, String error, Instant retryAt);

    void markConsumedForTask(String taskId, Instant consumedAt);

    List<String> findQueuedTasksWithoutActiveEvent();

    OutboxSnapshot snapshot(Instant observedAt);
}
