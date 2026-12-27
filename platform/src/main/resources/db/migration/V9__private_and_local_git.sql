-- Local Git never links a requirement to a remote. Real local work still needs Codex.
ALTER TABLE agentship_design.device DROP CONSTRAINT device_mode_check,
    ADD CONSTRAINT device_mode_check CHECK (mode IN ('demo','local','codex'));
ALTER TABLE agentship_design.run DROP CONSTRAINT run_mode_check,
    ADD CONSTRAINT run_mode_check CHECK (mode IN ('demo','local','codex')),
    ADD COLUMN repository_operation_key text;
ALTER TABLE agentship_design.artifact DROP CONSTRAINT artifact_mode_check,
    ADD CONSTRAINT artifact_mode_check CHECK (mode IN ('demo','local','codex'));
ALTER TABLE agentship_design.external_operation DROP CONSTRAINT external_operation_mode_check,
    ADD CONSTRAINT external_operation_mode_check CHECK (mode IN ('demo','local','codex'));

-- Keep the original operation for in-flight jobs and historical audit views.
UPDATE agentship_design.run
SET repository_operation_key = 'git:' || mode || ':requirement:' || requirement_id || ':repository'
WHERE github_namespace IS NOT NULL;

-- A remote has one shared live intent. Local repositories are isolated by the device
-- in the operation key. Confirmed failures remain immutable when a new run retries.
DROP INDEX agentship_design.external_repository_intent_idx;
CREATE UNIQUE INDEX external_repository_intent_idx ON agentship_design.external_operation (requirement_id, provider, mode)
    WHERE effect='create_repository' AND mode='codex' AND state<>'failed';
