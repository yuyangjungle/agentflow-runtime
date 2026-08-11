package com.agentflow.runtime.task.port;

import com.agentflow.runtime.task.domain.AgentTask;

import java.util.Optional;
import java.time.Instant;
import java.util.List;

public interface TaskRepository {

    AgentTask insert(AgentTask task);

    AgentTask update(AgentTask task);

    Optional<AgentTask> claimQueued(String taskId, String ownerId,
                                    Instant claimedAt, Instant leaseUntil);

    AgentTask updateOwned(AgentTask task, String ownerId, Instant checkedAt);

    boolean renewLease(String taskId, String ownerId, Instant checkedAt, Instant leaseUntil);

    List<String> recoverExpired(Instant recoveredAt);

    Optional<AgentTask> findById(String taskId);

    Optional<AgentTask> findByRequestId(String requestId);
}
