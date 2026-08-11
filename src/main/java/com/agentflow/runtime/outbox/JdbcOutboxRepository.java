package com.agentflow.runtime.outbox;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static com.agentflow.runtime.persistence.JdbcTime.instant;
import static com.agentflow.runtime.persistence.JdbcTime.timestamp;

@Repository
public class JdbcOutboxRepository implements OutboxRepository {

    static final String TASK_DISPATCH = "TASK_DISPATCH";
    private final JdbcTemplate jdbcTemplate;

    public JdbcOutboxRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public OutboxEvent appendTaskDispatch(String taskId, Instant now) {
        OutboxEvent event = new OutboxEvent(UUID.randomUUID().toString(), taskId, TASK_DISPATCH,
                OutboxStatus.PENDING, 0, now, null, now, null, null);
        jdbcTemplate.update("""
                INSERT INTO task_outbox (
                    event_id, task_id, event_type, status, attempt_count, next_attempt_at,
                    last_error, created_at, dispatched_at, consumed_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, event.eventId(), event.taskId(), event.eventType(), event.status().name(),
                event.attemptCount(), timestamp(event.nextAttemptAt()), event.lastError(),
                timestamp(event.createdAt()), timestamp(event.dispatchedAt()),
                timestamp(event.consumedAt()));
        return event;
    }

    @Override
    public List<OutboxEvent> findDue(Instant now, int limit) {
        return jdbcTemplate.query("""
                SELECT event_id, task_id, event_type, status, attempt_count, next_attempt_at,
                       last_error, created_at, dispatched_at, consumed_at
                  FROM task_outbox
                 WHERE status IN (?, ?) AND next_attempt_at <= ?
                 ORDER BY next_attempt_at, created_at
                 LIMIT ?
                """, this::mapEvent, OutboxStatus.PENDING.name(), OutboxStatus.DISPATCHED.name(),
                timestamp(now), limit);
    }

    @Override
    public void markDispatched(String eventId, Instant dispatchedAt, Instant redeliverAt) {
        jdbcTemplate.update("""
                UPDATE task_outbox
                   SET status = ?, attempt_count = attempt_count + 1, next_attempt_at = ?,
                       last_error = NULL, dispatched_at = ?
                 WHERE event_id = ? AND status <> ?
                """, OutboxStatus.DISPATCHED.name(), timestamp(redeliverAt), timestamp(dispatchedAt), eventId,
                OutboxStatus.CONSUMED.name());
    }

    @Override
    public void markFailed(String eventId, String error, Instant retryAt) {
        jdbcTemplate.update("""
                UPDATE task_outbox
                   SET status = ?, attempt_count = attempt_count + 1, next_attempt_at = ?, last_error = ?
                 WHERE event_id = ? AND status <> ?
                """, OutboxStatus.PENDING.name(), timestamp(retryAt), summarize(error), eventId,
                OutboxStatus.CONSUMED.name());
    }

    @Override
    public void markConsumedForTask(String taskId, Instant consumedAt) {
        jdbcTemplate.update("""
                UPDATE task_outbox
                   SET status = ?, consumed_at = ?, next_attempt_at = ?
                 WHERE task_id = ? AND status <> ?
                """, OutboxStatus.CONSUMED.name(), timestamp(consumedAt), timestamp(consumedAt), taskId,
                OutboxStatus.CONSUMED.name());
    }

    @Override
    public List<String> findQueuedTasksWithoutActiveEvent() {
        return jdbcTemplate.queryForList("""
                SELECT task.task_id
                  FROM agent_task task
                 WHERE task.status = 'QUEUED'
                   AND NOT EXISTS (
                       SELECT 1 FROM task_outbox event
                        WHERE event.task_id = task.task_id AND event.status <> 'CONSUMED')
                """, String.class);
    }

    @Override
    public OutboxSnapshot snapshot(Instant observedAt) {
        return jdbcTemplate.queryForObject("""
                SELECT
                    SUM(CASE WHEN status = 'PENDING' THEN 1 ELSE 0 END) AS pending_events,
                    SUM(CASE WHEN status = 'DISPATCHED' THEN 1 ELSE 0 END) AS dispatched_events,
                    SUM(CASE WHEN status = 'CONSUMED' THEN 1 ELSE 0 END) AS consumed_events,
                    SUM(CASE WHEN last_error IS NOT NULL THEN 1 ELSE 0 END) AS failed_events,
                    COALESCE(SUM(attempt_count), 0) AS total_attempts,
                    MIN(CASE WHEN status <> 'CONSUMED' THEN created_at END) AS oldest_outstanding_at
                  FROM task_outbox
                """, (rs, rowNumber) -> {
            Instant oldest = instant(rs, "oldest_outstanding_at");
            long ageMs = oldest == null ? 0 : Math.max(0, Duration.between(oldest, observedAt).toMillis());
            return new OutboxSnapshot(rs.getLong("pending_events"), rs.getLong("dispatched_events"),
                    rs.getLong("consumed_events"), rs.getLong("failed_events"),
                    rs.getLong("total_attempts"), oldest, ageMs, observedAt);
        });
    }

    private OutboxEvent mapEvent(ResultSet rs, int rowNumber) throws SQLException {
        return new OutboxEvent(rs.getString("event_id"), rs.getString("task_id"),
                rs.getString("event_type"), OutboxStatus.valueOf(rs.getString("status")),
                rs.getInt("attempt_count"), instant(rs, "next_attempt_at"),
                rs.getString("last_error"), instant(rs, "created_at"),
                instant(rs, "dispatched_at"), instant(rs, "consumed_at"));
    }

    private String summarize(String error) {
        if (error == null || error.isBlank()) {
            return "Unknown dispatch failure";
        }
        return error.length() <= 1_000 ? error : error.substring(0, 999) + "…";
    }
}
