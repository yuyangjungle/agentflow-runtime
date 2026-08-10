package com.agentflow.runtime.execution;

import com.agentflow.runtime.outbox.OutboxStatus;
import com.agentflow.runtime.task.application.CreateTaskCommand;
import com.agentflow.runtime.task.application.TaskApplicationService;
import com.agentflow.runtime.task.domain.AgentTask;
import com.agentflow.runtime.task.domain.FailureMode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "agentflow.worker.initial-delay-ms=3600000",
        "agentflow.outbox.initial-delay-ms=3600000"
})
class WorkerOutboxAcknowledgementIntegrationTest {

    @Autowired private TaskApplicationService taskService;
    @Autowired private AgentWorker worker;
    @Autowired private JdbcTemplate jdbcTemplate;

    @Test
    void successfulAtomicClaimConsumesAllOutstandingDispatchEvents() {
        AgentTask task = taskService.create(new CreateTaskCommand(
                "worker-ack-" + UUID.randomUUID(), "candidate", "calculate 17 * 23",
                4, 60, FailureMode.NONE, null));

        worker.process(task.taskId());

        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM task_outbox
                 WHERE task_id = ? AND status = ?
                """, Integer.class, task.taskId(), OutboxStatus.CONSUMED.name())).isEqualTo(1);
    }
}
