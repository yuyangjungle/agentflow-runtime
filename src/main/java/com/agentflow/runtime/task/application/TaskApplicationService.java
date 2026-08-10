package com.agentflow.runtime.task.application;

import com.agentflow.runtime.task.domain.AgentTask;
import com.agentflow.runtime.task.domain.FailureMode;
import com.agentflow.runtime.task.domain.TaskStatus;
import com.agentflow.runtime.task.port.TaskRepository;
import com.agentflow.runtime.execution.ModelClient;
import com.agentflow.runtime.outbox.OutboxRepository;
import com.agentflow.runtime.observability.RuntimeMetrics;
import com.agentflow.runtime.prompt.PromptDefinition;
import com.agentflow.runtime.prompt.PromptRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class TaskApplicationService {

    private static final int DEFAULT_MAX_RETRIES = 2;
    private final TaskRepository taskRepository;
    private final Clock clock;
    private final OutboxRepository outboxRepository;
    private final PromptRegistry promptRegistry;
    private final ModelClient modelClient;
    private final RuntimeMetrics metrics;

    @Autowired
    public TaskApplicationService(TaskRepository taskRepository, OutboxRepository outboxRepository,
                                  PromptRegistry promptRegistry, ModelClient modelClient,
                                  RuntimeMetrics metrics) {
        this(taskRepository, outboxRepository, promptRegistry, modelClient, metrics, Clock.systemUTC());
    }

    TaskApplicationService(TaskRepository taskRepository, OutboxRepository outboxRepository,
                           PromptRegistry promptRegistry, ModelClient modelClient,
                           RuntimeMetrics metrics, Clock clock) {
        this.taskRepository = taskRepository;
        this.outboxRepository = outboxRepository;
        this.promptRegistry = promptRegistry;
        this.modelClient = modelClient;
        this.metrics = metrics;
        this.clock = clock;
    }

    @Transactional
    public AgentTask create(CreateTaskCommand command) {
        return taskRepository.findByRequestId(command.requestId()).map(existing -> {
            metrics.idempotentHit();
            return existing;
        }).orElseGet(() -> createNew(command));
    }

    public AgentTask get(String taskId) {
        return taskRepository.findById(taskId).orElseThrow(() -> new TaskNotFoundException(taskId));
    }

    private AgentTask createNew(CreateTaskCommand command) {
        Instant now = clock.instant();
        PromptDefinition prompt = command.promptVersion() == null || command.promptVersion().isBlank()
                ? promptRegistry.active("travel-agent")
                : promptRegistry.required(command.promptVersion());
        AgentTask task = new AgentTask(
                UUID.randomUUID().toString(),
                command.requestId(),
                command.userId(),
                command.goal(),
                command.maxSteps(),
                DEFAULT_MAX_RETRIES,
                command.timeoutSeconds(),
                command.failureMode() == null ? FailureMode.NONE : command.failureMode(),
                prompt.qualifiedVersion(),
                modelClient.name(),
                now);
        task.transitionTo(TaskStatus.QUEUED, now);
        AgentTask persisted = taskRepository.insert(task);
        if (persisted.taskId().equals(task.taskId())) {
            outboxRepository.appendTaskDispatch(persisted.taskId(), now);
            metrics.taskAccepted();
        } else {
            metrics.idempotentHit();
        }
        return persisted;
    }
}
