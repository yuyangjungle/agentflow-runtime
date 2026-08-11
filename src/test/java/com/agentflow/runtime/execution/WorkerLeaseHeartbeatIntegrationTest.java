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
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "agentflow.model.provider=lease-heartbeat-probe",
        "agentflow.worker.instance-id=heartbeat-worker-a",
        "agentflow.worker.poll-delay-ms=10",
        "agentflow.worker.lease-duration-ms=300",
        "agentflow.worker.lease-heartbeat-ms=50",
        "agentflow.worker.recovery-delay-ms=50",
        "agentflow.worker.recovery-initial-delay-ms=50"
})
class WorkerLeaseHeartbeatIntegrationTest {

    @Autowired
    private TaskApplicationService taskService;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private AtomicInteger modelCalls;

    @Test
    void heartbeatPreventsRecoveryFromStealingAHealthySlowTask() {
        AgentTask created = taskService.create(new CreateTaskCommand(
                "lease-heartbeat-001", "candidate", "explain worker leases",
                2, 5, FailureMode.NONE, null));

        AgentTask completed = awaitTerminal(created.taskId(), Duration.ofSeconds(5));

        assertThat(completed.status().name()).isEqualTo("SUCCEEDED");
        assertThat(completed.retryCount()).isZero();
        assertThat(modelCalls).hasValue(1);
    }

    private AgentTask awaitTerminal(String taskId, Duration timeout) {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            AgentTask task = taskRepository.findById(taskId).orElseThrow();
            if (task.status().isTerminal()) {
                return task;
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while awaiting task", exception);
            }
        }
        throw new AssertionError("Task did not reach a terminal state");
    }

    @TestConfiguration
    static class LeaseHeartbeatProbeConfiguration {

        @Bean
        AtomicInteger leaseHeartbeatModelCalls() {
            return new AtomicInteger();
        }

        @Bean
        ModelClient leaseHeartbeatProbeModelClient(AtomicInteger modelCalls) {
            return new ModelClient() {
                @Override
                public String name() {
                    return "lease-heartbeat-probe";
                }

                @Override
                public String chooseTool(String goal) {
                    return "calculator";
                }

                @Override
                public String generateAnswer(String goal, String toolName, String toolOutput,
                                             String promptVersion, Duration timeout) {
                    return "unused";
                }

                @Override
                public ModelCallResult decideWithUsage(String goal, List<ToolObservation> observations,
                                                       String promptVersion, Duration timeout) {
                    modelCalls.incrementAndGet();
                    try {
                        Thread.sleep(800);
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("Slow model call was interrupted", exception);
                    }
                    return ModelCallResult.withoutUsage(
                            AgentDecision.finalAnswer("Lease heartbeat kept this task owned safely."));
                }
            };
        }
    }
}
