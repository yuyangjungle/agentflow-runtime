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

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "agentflow.model.provider=deadline-probe",
        "agentflow.worker.poll-delay-ms=10"
})
class TaskDeadlineIntegrationTest {

    @Autowired
    private TaskApplicationService taskService;

    @Autowired
    private TaskRepository taskRepository;

    @Test
    void taskDeadlineCancelsSlowModelAndPersistsTimeoutFailure() {
        long started = System.nanoTime();
        AgentTask created = taskService.create(new CreateTaskCommand(
                "task-deadline-001",
                "candidate",
                "calculate 17 * 23",
                4,
                1,
                FailureMode.NONE,
                null));

        AgentTask completed = awaitTerminal(created.taskId(), Duration.ofSeconds(4));

        assertThat(completed.status().name()).isEqualTo("FAILED");
        assertThat(completed.errorCode()).isEqualTo("TASK_TIMEOUT");
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(3));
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
    static class DeadlineProbeConfiguration {

        @Bean
        ModelClient deadlineProbeModelClient() {
            return new ModelClient() {
                @Override
                public String name() {
                    return "deadline-probe";
                }

                @Override
                public String chooseTool(String goal) {
                    return "calculator";
                }

                @Override
                public String generateAnswer(String goal, String toolName, String toolOutput,
                                             String promptVersion, Duration timeout) {
                    try {
                        Thread.sleep(5_000);
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("Slow model call was cancelled", exception);
                    }
                    return "too late";
                }
            };
        }
    }
}
