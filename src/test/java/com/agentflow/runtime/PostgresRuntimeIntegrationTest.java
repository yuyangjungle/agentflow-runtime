package com.agentflow.runtime;

import com.agentflow.runtime.execution.ModelCallAuditRepository;
import com.agentflow.runtime.outbox.OutboxRepository;
import com.agentflow.runtime.task.application.CreateTaskCommand;
import com.agentflow.runtime.task.application.TaskApplicationService;
import com.agentflow.runtime.task.domain.AgentTask;
import com.agentflow.runtime.task.domain.FailureMode;
import com.agentflow.runtime.task.port.TaskRepository;
import com.agentflow.runtime.task.port.TaskStepRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PostgresRuntimeIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine")
            .withDatabaseName("agentflow")
            .withUsername("agentflow")
            .withPassword("test-password");

    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
    }

    @Autowired private TaskApplicationService taskService;
    @Autowired private TaskRepository taskRepository;
    @Autowired private TaskStepRepository stepRepository;
    @Autowired private ModelCallAuditRepository modelCallAuditRepository;
    @Autowired private OutboxRepository outboxRepository;

    @Test
    void executesAndPersistsTheRuntimeContractOnRealPostgres() {
        String requestId = "postgres-" + UUID.randomUUID();
        AgentTask created = taskService.create(new CreateTaskCommand(
                requestId, "postgres-test", "查询杭州天气并计算 17 * 23，再给出出行建议",
                4, 30, FailureMode.NONE, null));

        AgentTask completed = awaitTerminal(created.taskId(), Duration.ofSeconds(10));

        assertThat(completed.status().name()).isEqualTo("SUCCEEDED");
        assertThat(completed.currentStep()).isEqualTo(2);
        assertThat(taskService.create(new CreateTaskCommand(
                requestId, "postgres-test", "ignored duplicate", 4, 30, FailureMode.NONE, null))
                .taskId()).isEqualTo(created.taskId());
        assertThat(stepRepository.findByTaskId(created.taskId())).hasSize(2);
        assertThat(modelCallAuditRepository.findByTaskId(created.taskId())).hasSize(3);
        assertThat(outboxRepository.snapshot(Instant.now()).consumedEvents()).isGreaterThanOrEqualTo(1);
    }

    private AgentTask awaitTerminal(String taskId, Duration timeout) {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            AgentTask task = taskRepository.findById(taskId).orElseThrow();
            if (task.status().isTerminal()) return task;
            try {
                Thread.sleep(25);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while awaiting PostgreSQL task", exception);
            }
        }
        throw new AssertionError("PostgreSQL task did not reach terminal state");
    }
}
