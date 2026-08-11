ALTER TABLE agent_task ADD COLUMN IF NOT EXISTS owner_id VARCHAR(128);
ALTER TABLE agent_task ADD COLUMN IF NOT EXISTS lease_until TIMESTAMP WITH TIME ZONE;

CREATE INDEX IF NOT EXISTS idx_agent_task_lease
    ON agent_task(status, lease_until);
