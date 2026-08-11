package com.agentflow.runtime.outbox;

import com.agentflow.runtime.task.application.CreateTaskCommand;
import com.agentflow.runtime.task.application.TaskApplicationService;
import com.agentflow.runtime.task.domain.AgentTask;
import com.agentflow.runtime.task.domain.FailureMode;
import com.agentflow.runtime.task.domain.TaskStatus;
import com.agentflow.runtime.task.domain.TaskLeaseLostException;
import com.agentflow.runtime.task.port.TaskRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
        "agentflow.worker.initial-delay-ms=3600000",
        "agentflow.outbox.initial-delay-ms=3600000"
})
class ReliableDispatchIntegrationTest {

    @Autowired private TaskApplicationService taskService;
    @Autowired private TaskRepository taskRepository;
    @Autowired private OutboxRepository outboxRepository;
    @Autowired private InterruptedTaskRecovery recovery;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private PlatformTransactionManager transactionManager;

    @Test
    void taskAndOutboxEventRollBackTogether() {
        String taskId = UUID.randomUUID().toString();
        String requestId = "outbox-rollback-" + UUID.randomUUID();
        Instant now = Instant.now();
        AgentTask task = new AgentTask(taskId, requestId, "candidate", "calculate 17 * 23",
                4, 2, 60, FailureMode.NONE, "travel-agent:1.1.0", "mock", now);
        task.transitionTo(TaskStatus.QUEUED, now);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        assertThatThrownBy(() -> transaction.executeWithoutResult(ignored -> {
            taskRepository.insert(task);
            outboxRepository.appendTaskDispatch(taskId, now);
            throw new IllegalStateException("force rollback after both writes");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(taskRepository.findById(taskId)).isEmpty();
        assertThat(countEvents(taskId)).isZero();
    }

    @Test
    void taskAndDispatchEventArePersistedOnceForAnIdempotentRequest() {
        String requestId = "outbox-idempotent-" + UUID.randomUUID();
        AgentTask first = taskService.create(command(requestId));
        AgentTask second = taskService.create(command(requestId));

        assertThat(second.taskId()).isEqualTo(first.taskId());
        assertThat(countEvents(first.taskId())).isEqualTo(1);
    }

    @Test
    void expiredDispatchLeaseMakesUnacknowledgedEventEligibleAgain() {
        String requestId = "outbox-redelivery-" + UUID.randomUUID();
        AgentTask task = taskService.create(command(requestId));
        Instant now = Instant.now();
        OutboxEvent event = outboxRepository.findDue(now.plusSeconds(1), 10).stream()
                .filter(candidate -> candidate.taskId().equals(task.taskId()))
                .findFirst().orElseThrow();

        outboxRepository.markDispatched(event.eventId(), now, now.plusSeconds(5));

        assertThat(outboxRepository.findDue(now.plusSeconds(4), 100))
                .noneMatch(candidate -> candidate.eventId().equals(event.eventId()));
        assertThat(outboxRepository.findDue(now.plusSeconds(6), 100))
                .anyMatch(candidate -> candidate.eventId().equals(event.eventId()));
    }

    @Test
    void duplicateDeliveriesAllowExactlyOneAtomicWorkerClaim() {
        AgentTask task = insertQueuedTask("claim-" + UUID.randomUUID());
        ExecutorService executor = Executors.newFixedThreadPool(8);
        try {
            List<CompletableFuture<Boolean>> claims = java.util.stream.IntStream.range(0, 8)
                    .mapToObj(ignored -> CompletableFuture.supplyAsync(
                            () -> {
                                Instant now = Instant.now();
                                return taskRepository.claimQueued(task.taskId(), UUID.randomUUID().toString(),
                                        now, now.plusSeconds(10)).isPresent();
                            }, executor))
                    .toList();

            long successfulClaims = claims.stream().map(CompletableFuture::join)
                    .filter(Boolean::booleanValue).count();
            assertThat(successfulClaims).isEqualTo(1);
            assertThat(taskRepository.findById(task.taskId()).orElseThrow().status())
                    .isEqualTo(TaskStatus.RUNNING);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void startupRecoveryRequeuesInterruptedTaskAndCreatesNewDispatchEvent() {
        AgentTask task = insertQueuedTask("recover-" + UUID.randomUUID());
        Instant now = Instant.now();
        assertThat(taskRepository.claimQueued(task.taskId(), "expired-owner",
                now.minusSeconds(10), now.minusSeconds(1))).isPresent();

        recovery.recover();

        assertThat(taskRepository.findById(task.taskId()).orElseThrow().status())
                .isEqualTo(TaskStatus.QUEUED);
        assertThat(countEvents(task.taskId())).isEqualTo(1);
    }

    @Test
    void activeLeaseCannotBeRecoveredAndExpiredLeaseFencesTheOldOwner() {
        AgentTask task = insertQueuedTask("lease-fencing-" + UUID.randomUUID());
        Instant now = Instant.now();
        AgentTask ownerATask = taskRepository.claimQueued(task.taskId(), "owner-a",
                now, now.plusSeconds(5)).orElseThrow();

        assertThat(taskRepository.recoverExpired(now.plusSeconds(4))).isEmpty();
        assertThat(taskRepository.claimQueued(task.taskId(), "owner-b",
                now.plusSeconds(4), now.plusSeconds(9))).isEmpty();

        assertThat(taskRepository.recoverExpired(now.plusSeconds(6))).containsExactly(task.taskId());
        assertThat(taskRepository.claimQueued(task.taskId(), "owner-b",
                now.plusSeconds(6), now.plusSeconds(11))).isPresent();
        assertThatThrownBy(() -> taskRepository.updateOwned(
                ownerATask, "owner-a", now.plusSeconds(6)))
                .isInstanceOf(TaskLeaseLostException.class);
    }

    @Test
    void startupRecoveryBackfillsOutboxForQueuedTaskFromPreviousVersion() {
        AgentTask task = insertQueuedTask("legacy-queued-" + UUID.randomUUID());

        recovery.recover();

        assertThat(taskRepository.findById(task.taskId()).orElseThrow().status())
                .isEqualTo(TaskStatus.QUEUED);
        assertThat(countEvents(task.taskId())).isEqualTo(1);
    }

    private AgentTask insertQueuedTask(String requestId) {
        Instant now = Instant.now();
        AgentTask task = new AgentTask(UUID.randomUUID().toString(), requestId, "candidate",
                "calculate 17 * 23", 4, 2, 60, FailureMode.NONE,
                "travel-agent:1.1.0", "mock", now);
        task.transitionTo(TaskStatus.QUEUED, now);
        return taskRepository.insert(task);
    }

    private CreateTaskCommand command(String requestId) {
        return new CreateTaskCommand(requestId, "candidate", "calculate 17 * 23",
                4, 60, FailureMode.NONE, null);
    }

    private int countEvents(String taskId) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM task_outbox WHERE task_id = ?", Integer.class, taskId);
    }
}
