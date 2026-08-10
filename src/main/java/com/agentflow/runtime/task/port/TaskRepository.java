package com.agentflow.runtime.task.port;

import com.agentflow.runtime.task.domain.AgentTask;

import java.util.Optional;
import java.time.Instant;
import java.util.List;

public interface TaskRepository {

    AgentTask insert(AgentTask task);

    AgentTask update(AgentTask task);

    Optional<AgentTask> claimQueued(String taskId, Instant claimedAt);

    List<String> recoverInterrupted(Instant recoveredAt);

    Optional<AgentTask> findById(String taskId);

    Optional<AgentTask> findByRequestId(String requestId);
}
