package com.agentflow.runtime.task.adapter.persistence;

import com.agentflow.runtime.task.domain.AgentTask;
import com.agentflow.runtime.task.domain.FailureMode;
import com.agentflow.runtime.task.domain.TaskStatus;
import com.agentflow.runtime.task.domain.TaskLeaseLostException;
import com.agentflow.runtime.task.port.TaskRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Optional;
import java.util.List;

import static com.agentflow.runtime.persistence.JdbcTime.instant;
import static com.agentflow.runtime.persistence.JdbcTime.timestamp;

@Repository
public class JdbcTaskRepository implements TaskRepository {

    private static final String SELECT_COLUMNS = """
            SELECT task_id, request_id, user_id, goal, status, current_step, max_steps,
                   retry_count, max_retries, timeout_seconds, failure_mode, result_text,
                   error_code, prompt_version, model_name, created_at, updated_at
              FROM agent_task
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcTaskRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public AgentTask insert(AgentTask task) {
        int rows = jdbcTemplate.update("""
                INSERT INTO agent_task (
                    task_id, request_id, user_id, goal, status, current_step, max_steps,
                    retry_count, max_retries, timeout_seconds, failure_mode, result_text,
                    error_code, prompt_version, model_name, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT DO NOTHING
                """,
                task.taskId(), task.requestId(), task.userId(), task.goal(), task.status().name(),
                task.currentStep(), task.maxSteps(), task.retryCount(), task.maxRetries(),
                task.timeoutSeconds(), task.failureMode().name(), task.result(), task.errorCode(),
                task.promptVersion(), task.modelName(), timestamp(task.createdAt()),
                timestamp(task.updatedAt()));
        if (rows == 1) {
            return task;
        }
        return findByRequestId(task.requestId())
                .orElseThrow(() -> new IllegalStateException(
                        "Insert conflicted but existing task was not found for requestId=" + task.requestId()));
    }

    @Override
    public AgentTask update(AgentTask task) {
        int rows = jdbcTemplate.update("""
                UPDATE agent_task
                   SET status = ?, current_step = ?, retry_count = ?, result_text = ?,
                       error_code = ?, prompt_version = ?, model_name = ?, updated_at = ?
                 WHERE task_id = ?
                """,
                task.status().name(), task.currentStep(), task.retryCount(), task.result(),
                task.errorCode(), task.promptVersion(), task.modelName(), timestamp(task.updatedAt()),
                task.taskId());
        if (rows != 1) {
            throw new IllegalStateException("Expected to update one task, updated=" + rows);
        }
        return task;
    }

    @Override
    public Optional<AgentTask> claimQueued(String taskId, String ownerId,
                                           Instant claimedAt, Instant leaseUntil) {
        int rows = jdbcTemplate.update("""
                UPDATE agent_task
                   SET status = ?, owner_id = ?, lease_until = ?, updated_at = ?
                 WHERE task_id = ? AND status = ?
                """, TaskStatus.RUNNING.name(), ownerId, timestamp(leaseUntil),
                timestamp(claimedAt), taskId, TaskStatus.QUEUED.name());
        return rows == 1 ? findById(taskId) : Optional.empty();
    }

    @Override
    public AgentTask updateOwned(AgentTask task, String ownerId, Instant checkedAt) {
        boolean release = task.status() == TaskStatus.QUEUED || task.status().isTerminal();
        int rows;
        if (release) {
            rows = jdbcTemplate.update("""
                    UPDATE agent_task
                       SET status = ?, current_step = ?, retry_count = ?, result_text = ?,
                           error_code = ?, prompt_version = ?, model_name = ?, updated_at = ?,
                           owner_id = NULL, lease_until = NULL
                     WHERE task_id = ? AND owner_id = ? AND lease_until > ?
                    """, task.status().name(), task.currentStep(), task.retryCount(), task.result(),
                    task.errorCode(), task.promptVersion(), task.modelName(), timestamp(task.updatedAt()),
                    task.taskId(), ownerId, timestamp(checkedAt));
        } else {
            rows = jdbcTemplate.update("""
                    UPDATE agent_task
                       SET status = ?, current_step = ?, retry_count = ?, result_text = ?,
                           error_code = ?, prompt_version = ?, model_name = ?, updated_at = ?
                     WHERE task_id = ? AND owner_id = ? AND lease_until > ?
                    """, task.status().name(), task.currentStep(), task.retryCount(), task.result(),
                    task.errorCode(), task.promptVersion(), task.modelName(), timestamp(task.updatedAt()),
                    task.taskId(), ownerId, timestamp(checkedAt));
        }
        if (rows != 1) throw new TaskLeaseLostException(task.taskId(), ownerId);
        return task;
    }

    @Override
    public boolean renewLease(String taskId, String ownerId, Instant checkedAt, Instant leaseUntil) {
        return jdbcTemplate.update("""
                UPDATE agent_task
                   SET lease_until = ?
                 WHERE task_id = ? AND owner_id = ? AND lease_until > ?
                   AND status IN (?, ?, ?, ?)
                """, timestamp(leaseUntil), taskId, ownerId, timestamp(checkedAt),
                TaskStatus.RUNNING.name(), TaskStatus.WAITING_MODEL.name(),
                TaskStatus.WAITING_TOOL.name(), TaskStatus.RETRYING.name()) == 1;
    }

    @Override
    public List<String> recoverExpired(Instant recoveredAt) {
        List<String> candidates = jdbcTemplate.queryForList("""
                SELECT task_id FROM agent_task
                 WHERE status IN (?, ?, ?, ?)
                   AND (lease_until IS NULL OR lease_until <= ?)
                """, String.class, TaskStatus.RUNNING.name(), TaskStatus.WAITING_MODEL.name(),
                TaskStatus.WAITING_TOOL.name(), TaskStatus.RETRYING.name(), timestamp(recoveredAt));
        return candidates.stream().filter(taskId -> jdbcTemplate.update("""
                UPDATE agent_task
                   SET status = ?, owner_id = NULL, lease_until = NULL, updated_at = ?
                 WHERE task_id = ? AND status IN (?, ?, ?, ?)
                   AND (lease_until IS NULL OR lease_until <= ?)
                """, TaskStatus.QUEUED.name(), timestamp(recoveredAt), taskId, TaskStatus.RUNNING.name(),
                TaskStatus.WAITING_MODEL.name(), TaskStatus.WAITING_TOOL.name(),
                TaskStatus.RETRYING.name(), timestamp(recoveredAt)) == 1).toList();
    }

    @Override
    public Optional<AgentTask> findById(String taskId) {
        return jdbcTemplate.query(SELECT_COLUMNS + " WHERE task_id = ?", this::mapTask, taskId)
                .stream().findFirst();
    }

    @Override
    public Optional<AgentTask> findByRequestId(String requestId) {
        return jdbcTemplate.query(SELECT_COLUMNS + " WHERE request_id = ?", this::mapTask, requestId)
                .stream().findFirst();
    }

    private AgentTask mapTask(ResultSet rs, int rowNumber) throws SQLException {
        return AgentTask.rehydrate(
                rs.getString("task_id"),
                rs.getString("request_id"),
                rs.getString("user_id"),
                rs.getString("goal"),
                rs.getInt("max_steps"),
                rs.getInt("max_retries"),
                rs.getInt("timeout_seconds"),
                FailureMode.valueOf(rs.getString("failure_mode")),
                rs.getString("prompt_version"),
                rs.getString("model_name"),
                instant(rs, "created_at"),
                instant(rs, "updated_at"),
                TaskStatus.valueOf(rs.getString("status")),
                rs.getInt("current_step"),
                rs.getInt("retry_count"),
                rs.getString("result_text"),
                rs.getString("error_code"));
    }
}
