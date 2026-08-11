package com.agentflow.runtime.observability;

import com.agentflow.runtime.task.application.CreateTaskCommand;
import com.agentflow.runtime.task.application.TaskApplicationService;
import com.agentflow.runtime.task.domain.AgentTask;
import com.agentflow.runtime.task.domain.FailureMode;
import com.agentflow.runtime.task.port.TaskRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
class RuntimeMetricsIntegrationTest {

    @Autowired private TaskApplicationService taskService;
    @Autowired private TaskRepository taskRepository;
    @Autowired private WebTestClient client;

    @Test
    void publishesTaskOutboxAndWorkerMetricsInPrometheusFormat() {
        AgentTask created = taskService.create(new CreateTaskCommand(
                "metrics-" + UUID.randomUUID(), "candidate", "calculate 17 * 23",
                4, 60, FailureMode.NONE, null));
        awaitTerminal(created.taskId(), Duration.ofSeconds(5));

        String metrics = client.get().uri("/actuator/prometheus")
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .returnResult().getResponseBody();

        assertThat(metrics)
                .contains("agentflow_tasks_accepted_total")
                .contains("agentflow_tasks_completion_seconds_count")
                .contains("agentflow_queue_depth")
                .contains("agentflow_worker_active")
                .contains("agentflow_outbox_relay_attempts_total")
                .contains("agentflow_agent_decisions_total")
                .contains("agentflow_agent_tool_calls_total")
                .contains("agentflow_model_calls_seconds_count")
                .contains("agentflow_model_tokens_total");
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
}
