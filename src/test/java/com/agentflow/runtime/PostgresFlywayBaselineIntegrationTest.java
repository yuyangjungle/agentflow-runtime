package com.agentflow.runtime;

import com.agentflow.runtime.task.application.CreateTaskCommand;
import com.agentflow.runtime.task.application.TaskApplicationService;
import com.agentflow.runtime.task.domain.AgentTask;
import com.agentflow.runtime.task.domain.FailureMode;
import com.agentflow.runtime.task.port.TaskRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PostgresFlywayBaselineIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine")
            .withDatabaseName("agentflow")
            .withUsername("agentflow")
            .withPassword("test-password")
            .withInitScript("db/migration/V1__initial_schema.sql");

    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
    }

    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private TaskApplicationService taskService;
    @Autowired private TaskRepository taskRepository;

    @Test
    void baselinesAWorkingLegacySchemaThenRunsVersionedMigrationsWithoutDataLoss() {
        List<String> versions = jdbcTemplate.queryForList(
                "SELECT version FROM flyway_schema_history ORDER BY installed_rank", String.class);
        List<String> types = jdbcTemplate.queryForList(
                "SELECT type FROM flyway_schema_history ORDER BY installed_rank", String.class);

        assertThat(versions).containsExactly("0", "1", "2");
        assertThat(types).containsExactly("BASELINE", "SQL", "SQL");
        List<String> leaseColumns = jdbcTemplate.queryForList("""
                SELECT column_name
                FROM information_schema.columns
                WHERE table_schema = 'public'
                  AND table_name = 'agent_task'
                  AND column_name IN ('owner_id', 'lease_until')
                ORDER BY column_name
                """, String.class);
        assertThat(leaseColumns).containsExactly("lease_until", "owner_id");

        AgentTask created = taskService.create(new CreateTaskCommand(
                "flyway-baseline-" + UUID.randomUUID(), "migration-test", "calculate 17 * 23",
                2, 30, FailureMode.NONE, null));
        AgentTask completed = awaitTerminal(created.taskId());
        assertThat(completed.status().name()).isEqualTo("SUCCEEDED");
        assertThat(completed.result()).contains("391");
    }

    private AgentTask awaitTerminal(String taskId) {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (System.nanoTime() < deadline) {
            AgentTask task = taskRepository.findById(taskId).orElseThrow();
            if (task.status().isTerminal()) return task;
            try {
                Thread.sleep(25);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while awaiting migrated task", exception);
            }
        }
        throw new AssertionError("Migrated task did not reach terminal state");
    }
}
