package com.agentflow.runtime.task.port;

import com.agentflow.runtime.task.domain.AgentTask;

import java.util.Optional;

public interface TaskRepository {

    AgentTask insert(AgentTask task);

    AgentTask update(AgentTask task);

    Optional<AgentTask> findById(String taskId);

    Optional<AgentTask> findByRequestId(String requestId);
}
