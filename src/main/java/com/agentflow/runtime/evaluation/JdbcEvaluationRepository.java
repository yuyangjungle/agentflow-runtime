package com.agentflow.runtime.evaluation;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static com.agentflow.runtime.persistence.JdbcTime.instant;
import static com.agentflow.runtime.persistence.JdbcTime.timestamp;

@Repository
public class JdbcEvaluationRepository implements EvaluationRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcEvaluationRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public EvaluationResult insert(EvaluationResult result) {
        jdbcTemplate.update("""
                INSERT INTO evaluation_result (
                    evaluation_id, task_id, passed, result_not_empty, required_tool_used,
                    contains_evidence, contains_advice, within_step_budget, failure_reasons, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, result.evaluationId(), result.taskId(), result.passed(), result.resultNotEmpty(),
                result.requiredToolUsed(), result.containsEvidence(), result.containsAdvice(),
                result.withinStepBudget(), String.join("|", result.failureReasons()),
                timestamp(result.createdAt()));
        return result;
    }

    @Override
    public Optional<EvaluationResult> findByTaskId(String taskId) {
        return jdbcTemplate.query("""
                SELECT evaluation_id, task_id, passed, result_not_empty, required_tool_used,
                       contains_evidence, contains_advice, within_step_budget, failure_reasons, created_at
                  FROM evaluation_result WHERE task_id = ?
                """, (rs, rowNum) -> new EvaluationResult(
                rs.getString("evaluation_id"), rs.getString("task_id"), rs.getBoolean("passed"),
                rs.getBoolean("result_not_empty"), rs.getBoolean("required_tool_used"),
                rs.getBoolean("contains_evidence"), rs.getBoolean("contains_advice"),
                rs.getBoolean("within_step_budget"), split(rs.getString("failure_reasons")),
                instant(rs, "created_at")), taskId).stream().findFirst();
    }

    private List<String> split(String value) {
        return value == null || value.isBlank() ? List.of() : Arrays.asList(value.split("\\|"));
    }
}
