package com.agentflow.runtime.execution;

import com.agentflow.runtime.observability.RuntimeMetrics;
import com.agentflow.runtime.task.domain.AgentTask;
import com.agentflow.runtime.task.domain.TaskLeaseLostException;
import com.agentflow.runtime.task.port.TaskRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class TaskLeaseManager {

    private static final Logger log = LoggerFactory.getLogger(TaskLeaseManager.class);

    private final TaskRepository taskRepository;
    private final RuntimeMetrics metrics;
    private final String ownerId;
    private final Duration leaseDuration;
    private final Set<String> activeTasks = ConcurrentHashMap.newKeySet();
    private final Clock clock = Clock.systemUTC();

    public TaskLeaseManager(TaskRepository taskRepository, RuntimeMetrics metrics,
                            @Value("${agentflow.worker.instance-id:${random.uuid}}") String ownerId,
                            @Value("${agentflow.worker.lease-duration-ms:5000}") long leaseDurationMs) {
        if (ownerId == null || ownerId.isBlank() || leaseDurationMs < 100) {
            throw new IllegalArgumentException("Worker instance id and lease duration are invalid");
        }
        this.taskRepository = taskRepository;
        this.metrics = metrics;
        this.ownerId = ownerId;
        this.leaseDuration = Duration.ofMillis(leaseDurationMs);
    }

    public Optional<AgentTask> claim(String taskId, Instant now) {
        return taskRepository.claimQueued(taskId, ownerId, now, now.plus(leaseDuration));
    }

    public void track(String taskId) {
        activeTasks.add(taskId);
    }

    public AgentTask updateOwned(AgentTask task, Instant now) {
        try {
            return taskRepository.updateOwned(task, ownerId, now);
        } catch (TaskLeaseLostException exception) {
            markLost(task.taskId());
            throw exception;
        }
    }

    public void assertAndRenew(String taskId, Instant now) {
        if (taskRepository.renewLease(taskId, ownerId, now, now.plus(leaseDuration))) {
            metrics.leaseRenewed();
            return;
        }
        markLost(taskId);
        throw new TaskLeaseLostException(taskId, ownerId);
    }

    public void release(String taskId) {
        activeTasks.remove(taskId);
    }

    public String ownerId() {
        return ownerId;
    }

    @Scheduled(fixedDelayString = "${agentflow.worker.lease-heartbeat-ms:1000}",
            initialDelayString = "${agentflow.worker.lease-heartbeat-ms:1000}")
    public void heartbeat() {
        Instant now = clock.instant();
        for (String taskId : activeTasks) {
            try {
                if (taskRepository.renewLease(taskId, ownerId, now, now.plus(leaseDuration))) {
                    metrics.leaseRenewed();
                } else {
                    markLost(taskId);
                    log.warn("Worker lease was lost taskId={} ownerId={}", taskId, ownerId);
                }
            } catch (RuntimeException exception) {
                log.error("Worker lease heartbeat failed taskId={} ownerId={}",
                        taskId, ownerId, exception);
            }
        }
    }

    private void markLost(String taskId) {
        if (activeTasks.remove(taskId)) {
            metrics.leaseLost();
        }
    }
}
