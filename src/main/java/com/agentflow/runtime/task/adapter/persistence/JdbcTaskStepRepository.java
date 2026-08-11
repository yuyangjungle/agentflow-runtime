package com.agentflow.runtime.task.adapter.persistence;

import com.agentflow.runtime.task.domain.TaskActionType;
import com.agentflow.runtime.task.domain.TaskStep;
import com.agentflow.runtime.task.port.TaskStepRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

import static com.agentflow.runtime.persistence.JdbcTime.instant;
import static com.agentflow.runtime.persistence.JdbcTime.timestamp;

@Repository
public class JdbcTaskStepRepository implements TaskStepRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcTaskStepRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public TaskStep insert(TaskStep step) {
        jdbcTemplate.update("""
                INSERT INTO task_step (
                    step_id, task_id, sequence_number, action_type, tool_name, input_summary,
                    output_summary, status, duration_ms, retry_count, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                step.stepId(), step.taskId(), step.sequence(), step.actionType().name(), step.toolName(),
                step.inputSummary(), step.outputSummary(), step.status(), step.durationMs(),
                step.retryCount(), timestamp(step.createdAt()));
        return step;
    }

    @Override
    public List<TaskStep> findByTaskId(String taskId) {
        return jdbcTemplate.query("""
                SELECT step_id, task_id, sequence_number, action_type, tool_name, input_summary,
                       output_summary, status, duration_ms, retry_count, created_at
                  FROM task_step
                 WHERE task_id = ?
                 ORDER BY retry_count, sequence_number
                """, (rs, rowNum) -> new TaskStep(
                rs.getString("step_id"), rs.getString("task_id"), rs.getInt("sequence_number"),
                TaskActionType.valueOf(rs.getString("action_type")), rs.getString("tool_name"),
                rs.getString("input_summary"), rs.getString("output_summary"), rs.getString("status"),
                rs.getLong("duration_ms"), rs.getInt("retry_count"),
                instant(rs, "created_at")), taskId);
    }
}
