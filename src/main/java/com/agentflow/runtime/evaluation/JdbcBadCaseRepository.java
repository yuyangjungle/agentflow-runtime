package com.agentflow.runtime.evaluation;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

import static com.agentflow.runtime.persistence.JdbcTime.instant;
import static com.agentflow.runtime.persistence.JdbcTime.timestamp;

@Repository
public class JdbcBadCaseRepository implements BadCaseRepository {

    private final JdbcTemplate jdbcTemplate;

    public JdbcBadCaseRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public BadCase insert(BadCase badCase) {
        jdbcTemplate.update("""
                INSERT INTO bad_case (
                    bad_case_id, task_id, category, reason, trace_snapshot,
                    prompt_version, model_name, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, badCase.badCaseId(), badCase.taskId(), badCase.category().name(), badCase.reason(),
                badCase.traceSnapshot(), badCase.promptVersion(), badCase.modelName(),
                timestamp(badCase.createdAt()));
        return badCase;
    }

    @Override
    public List<BadCase> findAll() {
        return jdbcTemplate.query("""
                SELECT bad_case_id, task_id, category, reason, trace_snapshot,
                       prompt_version, model_name, created_at
                  FROM bad_case ORDER BY created_at DESC
                """, (rs, rowNum) -> new BadCase(
                rs.getString("bad_case_id"), rs.getString("task_id"),
                BadCaseCategory.valueOf(rs.getString("category")), rs.getString("reason"),
                rs.getString("trace_snapshot"), rs.getString("prompt_version"), rs.getString("model_name"),
                instant(rs, "created_at")));
    }
}
