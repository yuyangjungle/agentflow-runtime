package com.agentflow.runtime.execution;

import com.agentflow.runtime.task.application.CreateTaskCommand;
import com.agentflow.runtime.task.application.TaskApplicationService;
import com.agentflow.runtime.task.domain.AgentTask;
import com.agentflow.runtime.task.domain.FailureMode;
import com.agentflow.runtime.task.port.TaskRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "agentflow.model.provider=failure-governance-probe")
class ModelFailureGovernanceIntegrationTest {

    @Autowired private TaskApplicationService taskService;
    @Autowired private TaskRepository taskRepository;
    @Autowired private ModelCallAuditRepository auditRepository;

    @Test
    void retriesTransientModelFailureButTerminatesPermanentFailure() {
        AgentTask retryTask = create("retry rate limit");
        AgentTask retried = awaitTerminal(retryTask.taskId());

        assertThat(retried.status().name()).isEqualTo("SUCCEEDED");
        assertThat(retried.retryCount()).isEqualTo(1);
        List<ModelCallAudit> retryCalls = auditRepository.findByTaskId(retried.taskId());
        assertThat(retryCalls).hasSize(2);
        assertThat(retryCalls.get(0).outcome()).isEqualTo("FAILED");
        assertThat(retryCalls.get(0).errorCode()).isEqualTo("MODEL_RATE_LIMITED");
        assertThat(retryCalls.get(0).retryable()).isTrue();
        assertThat(retryCalls.get(1).totalTokens()).isEqualTo(10);
        assertThat(Duration.between(retryCalls.get(0).createdAt(), retryCalls.get(1).createdAt()))
                .isGreaterThanOrEqualTo(Duration.ofMillis(200));

        AgentTask permanentTask = create("permanent bad request");
        AgentTask failed = awaitTerminal(permanentTask.taskId());

        assertThat(failed.status().name()).isEqualTo("FAILED");
        assertThat(failed.retryCount()).isZero();
        assertThat(failed.errorCode()).isEqualTo("MODEL_REQUEST_REJECTED");
        assertThat(auditRepository.findByTaskId(failed.taskId()))
                .singleElement()
                .satisfies(call -> {
                    assertThat(call.outcome()).isEqualTo("FAILED");
                    assertThat(call.retryable()).isFalse();
                });

        AgentTask unsafeTask = create("credential leak");
        AgentTask blocked = awaitTerminal(unsafeTask.taskId());
        assertThat(blocked.status().name()).isEqualTo("FAILED");
        assertThat(blocked.errorCode()).isEqualTo("CONTENT_POLICY_VIOLATION");
        assertThat(auditRepository.findByTaskId(blocked.taskId()))
                .singleElement()
                .satisfies(call -> assertThat(call.outcome()).isEqualTo("SUCCEEDED"));
    }

    private AgentTask create(String goal) {
        return taskService.create(new CreateTaskCommand(
                "model-governance-" + UUID.randomUUID(), "candidate", goal,
                2, 30, FailureMode.NONE, null));
    }

    private AgentTask awaitTerminal(String taskId) {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (System.nanoTime() < deadline) {
            AgentTask task = taskRepository.findById(taskId).orElseThrow();
            if (task.status().isTerminal()) return task;
            try {
                Thread.sleep(20);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while awaiting task", exception);
            }
        }
        throw new AssertionError("Task did not reach terminal state");
    }

    @TestConfiguration
    static class ProbeConfiguration {
        @Bean
        ModelClient failureGovernanceModelClient() {
            AtomicInteger retryCalls = new AtomicInteger();
            return new ModelClient() {
                @Override public String name() { return "failure-governance-probe"; }
                @Override public String chooseTool(String goal) { return "calculator"; }
                @Override
                public String generateAnswer(String goal, String toolName, String toolOutput,
                                             String promptVersion, Duration timeout) {
                    return "unused";
                }
                @Override
                public ModelCallResult decideWithUsage(String goal, List<ToolObservation> observations,
                                                       String promptVersion, Duration timeout) {
                    if (goal.contains("permanent")) {
                        throw new ModelClientException("MODEL_REQUEST_REJECTED",
                                "bad request", false, 400, null);
                    }
                    if (goal.contains("credential")) {
                        return ModelCallResult.withoutUsage(
                                AgentDecision.finalAnswer("secret sk-abcdefghijklmnop1234"));
                    }
                    if (retryCalls.getAndIncrement() == 0) {
                        throw new ModelClientException("MODEL_RATE_LIMITED",
                                "rate limited", true, 429, null);
                    }
                    return new ModelCallResult(AgentDecision.finalAnswer("safe answer"),
                            new ModelUsage(7, 3, 10));
                }
            };
        }
    }
}
