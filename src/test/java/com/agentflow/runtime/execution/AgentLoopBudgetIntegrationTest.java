package com.agentflow.runtime.execution;

import com.agentflow.runtime.task.application.CreateTaskCommand;
import com.agentflow.runtime.task.application.TaskApplicationService;
import com.agentflow.runtime.task.domain.AgentTask;
import com.agentflow.runtime.task.domain.FailureMode;
import com.agentflow.runtime.task.domain.TaskActionType;
import com.agentflow.runtime.task.port.TaskRepository;
import com.agentflow.runtime.task.port.TaskStepRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "agentflow.model.provider=never-final-probe")
class AgentLoopBudgetIntegrationTest {

    @Autowired private TaskApplicationService taskService;
    @Autowired private TaskRepository taskRepository;
    @Autowired private TaskStepRepository stepRepository;

    @Test
    void stopsAContinuationLoopAtTheConfiguredToolBudget() {
        AgentTask created = taskService.create(new CreateTaskCommand(
                "budget-" + UUID.randomUUID(), "candidate", "keep using tools",
                2, 30, FailureMode.NONE, null));

        AgentTask completed = awaitTerminal(created.taskId(), Duration.ofSeconds(5));

        assertThat(completed.status().name()).isEqualTo("FAILED");
        assertThat(completed.errorCode()).isEqualTo("STEP_BUDGET_EXCEEDED");
        assertThat(completed.currentStep()).isEqualTo(2);
        assertThat(stepRepository.findByTaskId(completed.taskId()))
                .filteredOn(step -> step.actionType() == TaskActionType.TOOL)
                .hasSize(2);
    }

    private AgentTask awaitTerminal(String taskId, Duration timeout) {
        long deadline = System.nanoTime() + timeout.toNanos();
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
        ModelClient neverFinalModelClient() {
            return new ModelClient() {
                @Override public String name() { return "never-final-probe"; }
                @Override public String chooseTool(String goal) { return "calculator"; }
                @Override
                public String generateAnswer(String goal, String toolName, String toolOutput,
                                             String promptVersion, Duration timeout) {
                    return "unused";
                }
                @Override
                public AgentDecision decide(String goal, List<ToolObservation> observations,
                                            String promptVersion, Duration timeout) {
                    return AgentDecision.tool("calculator", "calculate 17 * 23");
                }
            };
        }
    }
}
