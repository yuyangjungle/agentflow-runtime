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

@SpringBootTest(properties = {
        "agentflow.model.provider=concurrency-probe",
        "agentflow.worker.threads=4",
        "agentflow.worker.execution-threads=4",
        "agentflow.worker.poll-delay-ms=5"
})
class WorkerConcurrencyIntegrationTest {

    @Autowired private TaskApplicationService taskService;
    @Autowired private TaskRepository taskRepository;
    @Autowired private ConcurrencyProbe probe;

    @Test
    void executesMultipleAgentTasksConcurrently() {
        List<AgentTask> tasks = java.util.stream.IntStream.range(0, 4)
                .mapToObj(index -> taskService.create(new CreateTaskCommand(
                        "worker-concurrency-" + UUID.randomUUID(), "candidate",
                        "calculate 17 * 23", 4, 10, FailureMode.NONE, null)))
                .toList();

        tasks.forEach(task -> awaitTerminal(task.taskId(), Duration.ofSeconds(5)));

        assertThat(probe.maxConcurrentCalls()).isGreaterThanOrEqualTo(2);
    }

    private void awaitTerminal(String taskId, Duration timeout) {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            if (taskRepository.findById(taskId).orElseThrow().status().isTerminal()) return;
            try {
                Thread.sleep(20);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while awaiting task", exception);
            }
        }
        throw new AssertionError("Task did not reach terminal state taskId=" + taskId);
    }

    @TestConfiguration
    static class ProbeConfiguration {
        @Bean ConcurrencyProbe concurrencyProbe() { return new ConcurrencyProbe(); }

        @Bean ModelClient concurrencyProbeModelClient(ConcurrencyProbe probe) {
            return new ModelClient() {
                @Override public String name() { return "concurrency-probe"; }
                @Override public String chooseTool(String goal) { return "calculator"; }
                @Override
                public String generateAnswer(String goal, String toolName, String toolOutput,
                                             String promptVersion, Duration timeout) {
                    probe.enter();
                    try {
                        Thread.sleep(250);
                        return "answer based on " + toolOutput;
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("Probe interrupted", exception);
                    } finally {
                        probe.exit();
                    }
                }
            };
        }
    }

    static final class ConcurrencyProbe {
        private final AtomicInteger active = new AtomicInteger();
        private final AtomicInteger maximum = new AtomicInteger();
        void enter() {
            int current = active.incrementAndGet();
            maximum.accumulateAndGet(current, Math::max);
        }
        void exit() { active.decrementAndGet(); }
        int maxConcurrentCalls() { return maximum.get(); }
    }
}
