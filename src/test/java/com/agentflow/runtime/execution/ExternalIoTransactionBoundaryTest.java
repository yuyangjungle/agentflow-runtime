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
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "agentflow.model.provider=transaction-probe",
        "agentflow.worker.poll-delay-ms=10"
})
class ExternalIoTransactionBoundaryTest {

    @Autowired
    private TaskApplicationService taskService;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private TransactionProbe probe;

    @Test
    void modelAndToolCallsRunOutsideDatabaseTransactions() {
        AgentTask created = taskService.create(new CreateTaskCommand(
                "transaction-boundary-001",
                "candidate",
                "calculate 17 * 23",
                4,
                10,
                FailureMode.NONE,
                null));

        AgentTask completed = awaitTerminal(created.taskId(), Duration.ofSeconds(5));

        assertThat(completed.status().name()).isEqualTo("SUCCEEDED");
        assertThat(probe.modelObservedTransaction()).isFalse();
        assertThat(probe.toolObservedTransaction()).isFalse();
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
    static class ProbeConfiguration {

        @Bean
        TransactionProbe transactionProbe() {
            return new TransactionProbe();
        }

        @Bean
        ModelClient probeModelClient(TransactionProbe probe) {
            return new ModelClient() {
                @Override
                public String name() {
                    return "transaction-probe";
                }

                @Override
                public String chooseTool(String goal) {
                    probe.recordModelCall();
                    return "probe";
                }

                @Override
                public String generateAnswer(String goal, String toolName, String toolOutput,
                                             String promptVersion, Duration timeout) {
                    probe.recordModelCall();
                    return "answer based on " + toolOutput;
                }
            };
        }

        @Bean
        @Primary
        ToolRegistry probeToolRegistry(TransactionProbe probe) {
            Tool tool = new Tool() {
                @Override
                public String name() {
                    return "probe";
                }

                @Override
                public String execute(String input) {
                    probe.recordToolCall();
                    return "tool output";
                }
            };
            return new ToolRegistry(List.of(tool));
        }
    }

    static final class TransactionProbe {
        private final AtomicBoolean modelObservedTransaction = new AtomicBoolean();
        private final AtomicBoolean toolObservedTransaction = new AtomicBoolean();

        void recordModelCall() {
            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                modelObservedTransaction.set(true);
            }
        }

        void recordToolCall() {
            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                toolObservedTransaction.set(true);
            }
        }

        boolean modelObservedTransaction() {
            return modelObservedTransaction.get();
        }

        boolean toolObservedTransaction() {
            return toolObservedTransaction.get();
        }
    }
}
