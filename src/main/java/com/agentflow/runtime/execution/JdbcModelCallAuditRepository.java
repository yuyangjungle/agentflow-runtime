package com.agentflow.runtime.execution;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

import static com.agentflow.runtime.persistence.JdbcTime.instant;
import static com.agentflow.runtime.persistence.JdbcTime.timestamp;

@Repository
public class JdbcModelCallAuditRepository implements ModelCallAuditRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcModelCallAuditRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public ModelCallAudit insert(ModelCallAudit audit) {
        jdbcTemplate.update("""
                INSERT INTO model_call_audit (
                    call_id, task_id, model_name, outcome, decision_type, prompt_tokens,
                    completion_tokens, total_tokens, duration_ms, error_code, retryable, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, audit.callId(), audit.taskId(), audit.modelName(), audit.outcome(),
                audit.decisionType(), audit.promptTokens(), audit.completionTokens(),
                audit.totalTokens(), audit.durationMs(), audit.errorCode(), audit.retryable(),
                timestamp(audit.createdAt()));
        return audit;
    }

    @Override
    public List<ModelCallAudit> findByTaskId(String taskId) {
        return jdbcTemplate.query("""
                SELECT call_id, task_id, model_name, outcome, decision_type, prompt_tokens,
                       completion_tokens, total_tokens, duration_ms, error_code, retryable, created_at
                  FROM model_call_audit
                 WHERE task_id = ?
                 ORDER BY created_at, call_id
                """, (rs, rowNum) -> new ModelCallAudit(
                rs.getString("call_id"), rs.getString("task_id"), rs.getString("model_name"),
                rs.getString("outcome"), rs.getString("decision_type"), rs.getInt("prompt_tokens"),
                rs.getInt("completion_tokens"), rs.getInt("total_tokens"), rs.getLong("duration_ms"),
                rs.getString("error_code"), rs.getBoolean("retryable"),
                instant(rs, "created_at")), taskId);
    }
}
