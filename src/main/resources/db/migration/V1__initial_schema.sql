-- Portable bootstrap for H2 PostgreSQL mode and PostgreSQL 17.
CREATE TABLE IF NOT EXISTS agent_task (
    task_id VARCHAR(64) PRIMARY KEY,
    request_id VARCHAR(128) NOT NULL UNIQUE,
    user_id VARCHAR(128) NOT NULL,
    goal VARCHAR(4000) NOT NULL,
    status VARCHAR(32) NOT NULL,
    current_step INTEGER NOT NULL,
    max_steps INTEGER NOT NULL,
    retry_count INTEGER NOT NULL,
    max_retries INTEGER NOT NULL,
    timeout_seconds INTEGER NOT NULL,
    failure_mode VARCHAR(64) NOT NULL,
    result_text TEXT,
    error_code VARCHAR(128),
    prompt_version VARCHAR(128) NOT NULL,
    model_name VARCHAR(128) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_agent_task_status ON agent_task(status);
CREATE INDEX IF NOT EXISTS idx_agent_task_created_at ON agent_task(created_at);

CREATE TABLE IF NOT EXISTS task_outbox (
    event_id VARCHAR(64) PRIMARY KEY,
    task_id VARCHAR(64) NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    status VARCHAR(32) NOT NULL,
    attempt_count INTEGER NOT NULL,
    next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL,
    last_error VARCHAR(1000),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    dispatched_at TIMESTAMP WITH TIME ZONE,
    consumed_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT fk_outbox_task FOREIGN KEY (task_id) REFERENCES agent_task(task_id)
);

CREATE INDEX IF NOT EXISTS idx_outbox_due ON task_outbox(status, next_attempt_at);
CREATE INDEX IF NOT EXISTS idx_outbox_task ON task_outbox(task_id, status);

CREATE TABLE IF NOT EXISTS task_step (
    step_id VARCHAR(64) PRIMARY KEY,
    task_id VARCHAR(64) NOT NULL,
    sequence_number INTEGER NOT NULL,
    action_type VARCHAR(32) NOT NULL,
    tool_name VARCHAR(128),
    input_summary VARCHAR(2000),
    output_summary VARCHAR(4000),
    status VARCHAR(32) NOT NULL,
    duration_ms BIGINT NOT NULL,
    retry_count INTEGER NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_task_step_task FOREIGN KEY (task_id) REFERENCES agent_task(task_id),
    CONSTRAINT uq_task_step_sequence UNIQUE (task_id, sequence_number, retry_count)
);

CREATE INDEX IF NOT EXISTS idx_task_step_task ON task_step(task_id, sequence_number);

CREATE TABLE IF NOT EXISTS model_call_audit (
    call_id VARCHAR(64) PRIMARY KEY,
    task_id VARCHAR(64) NOT NULL,
    model_name VARCHAR(128) NOT NULL,
    outcome VARCHAR(32) NOT NULL,
    decision_type VARCHAR(32),
    prompt_tokens INTEGER NOT NULL,
    completion_tokens INTEGER NOT NULL,
    total_tokens INTEGER NOT NULL,
    duration_ms BIGINT NOT NULL,
    error_code VARCHAR(128),
    retryable BOOLEAN NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_model_call_task FOREIGN KEY (task_id) REFERENCES agent_task(task_id)
);

CREATE INDEX IF NOT EXISTS idx_model_call_task ON model_call_audit(task_id, created_at);

CREATE TABLE IF NOT EXISTS evaluation_result (
    evaluation_id VARCHAR(64) PRIMARY KEY,
    task_id VARCHAR(64) NOT NULL UNIQUE,
    passed BOOLEAN NOT NULL,
    result_not_empty BOOLEAN NOT NULL,
    required_tool_used BOOLEAN NOT NULL,
    contains_evidence BOOLEAN NOT NULL,
    contains_advice BOOLEAN NOT NULL,
    within_step_budget BOOLEAN NOT NULL,
    failure_reasons VARCHAR(2000),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_evaluation_task FOREIGN KEY (task_id) REFERENCES agent_task(task_id)
);

CREATE TABLE IF NOT EXISTS bad_case (
    bad_case_id VARCHAR(64) PRIMARY KEY,
    task_id VARCHAR(64) NOT NULL UNIQUE,
    category VARCHAR(64) NOT NULL,
    reason VARCHAR(2000) NOT NULL,
    trace_snapshot TEXT,
    prompt_version VARCHAR(128) NOT NULL,
    model_name VARCHAR(128) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_bad_case_task FOREIGN KEY (task_id) REFERENCES agent_task(task_id)
);

CREATE INDEX IF NOT EXISTS idx_bad_case_category ON bad_case(category);
