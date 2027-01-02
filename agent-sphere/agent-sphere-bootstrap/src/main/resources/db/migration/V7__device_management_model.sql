-- Device-centric management model: machine state is independent from runtime drivers.

ALTER TABLE agent_device ADD COLUMN IF NOT EXISTS app_version character varying(32);
ALTER TABLE agent_device ADD COLUMN IF NOT EXISTS local_tools_ready boolean;
ALTER TABLE agent_device ADD COLUMN IF NOT EXISTS local_runtime_version character varying(64);
ALTER TABLE agent_device ADD COLUMN IF NOT EXISTS local_tools_sync_at timestamp without time zone;

ALTER TABLE agent_session ADD COLUMN IF NOT EXISTS device_id bigint;
ALTER TABLE agent_session ADD COLUMN IF NOT EXISTS runtime_connection_id bigint;

UPDATE agent_session s
SET device_id = COALESCE(s.device_id, c.device_id),
    runtime_connection_id = COALESCE(s.runtime_connection_id, c.id)
FROM agent_device_connection c
WHERE s.device_connection_id = c.id
  AND s.device_id IS NULL;

UPDATE agent_device_tool t
SET device_id = COALESCE(t.device_id, c.device_id)
FROM agent_device_connection c
WHERE t.connection_id = c.id
  AND t.device_id IS NULL;

CREATE INDEX IF NOT EXISTS idx_agent_session_device_id ON agent_session (device_id);
CREATE INDEX IF NOT EXISTS idx_agent_device_tool_device ON agent_device_tool (device_id, name);

CREATE TABLE IF NOT EXISTS agent_device_policy (
    device_id bigint PRIMARY KEY,
    tenant_id bigint NOT NULL,
    local_tools_enabled boolean,
    shell_enabled boolean,
    computer_enabled boolean,
    media_enabled boolean,
    max_concurrent_jobs integer,
    policy_version bigint NOT NULL DEFAULT 1,
    updated_by character varying(64),
    updated_at timestamp without time zone NOT NULL DEFAULT now()
);
