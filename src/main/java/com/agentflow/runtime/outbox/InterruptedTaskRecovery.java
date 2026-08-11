package com.agentflow.runtime.outbox;

import com.agentflow.runtime.observability.RuntimeMetrics;
import com.agentflow.runtime.task.port.TaskRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

@Component
public class InterruptedTaskRecovery {

    private static final Logger log = LoggerFactory.getLogger(InterruptedTaskRecovery.class);
    private final TaskRepository taskRepository;
    private final OutboxRepository outboxRepository;
    private final Clock clock = Clock.systemUTC();
    private final RuntimeMetrics metrics;

    public InterruptedTaskRecovery(TaskRepository taskRepository, OutboxRepository outboxRepository,
                                   RuntimeMetrics metrics) {
        this.taskRepository = taskRepository;
        this.outboxRepository = outboxRepository;
        this.metrics = metrics;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void recover() {
        Instant now = clock.instant();
        List<String> recovered = taskRepository.recoverExpired(now);
        recovered.forEach(taskId -> outboxRepository.appendTaskDispatch(taskId, now));
        List<String> orphanedQueued = outboxRepository.findQueuedTasksWithoutActiveEvent();
        orphanedQueued.forEach(taskId -> outboxRepository.appendTaskDispatch(taskId, now));
        metrics.tasksRecovered(recovered.size() + orphanedQueued.size());
        if (!recovered.isEmpty() || !orphanedQueued.isEmpty()) {
            log.warn("Recovered interrupted tasks={} orphanedQueuedTasks={}",
                    recovered.size(), orphanedQueued.size());
        }
    }

    @Scheduled(fixedDelayString = "${agentflow.worker.recovery-delay-ms:2000}",
            initialDelayString = "${agentflow.worker.recovery-initial-delay-ms:5000}")
    @Transactional
    public void recoverExpiredPeriodically() {
        recover();
    }
}
