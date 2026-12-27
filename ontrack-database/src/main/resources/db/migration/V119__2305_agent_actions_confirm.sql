-- 119. Confirm mode of the agent actions (#2305, ADR 0026)
--
-- Additive only: two nullable columns on AGENT_ACTIONS, which V118 created.

-- When a PENDING action expires, in the Time.forStorage format: set when the action is recorded in
-- confirm mode (ontrack.config.extension.ai.agent-actions.expiry), null for an action of the auto mode
ALTER TABLE AGENT_ACTIONS ADD COLUMN EXPIRES VARCHAR(24) NULL;

-- Actor of the call (Actor, JSON): how the requester got in - its token, its agent session. An
-- approved action runs as its requester, with this actor. Null for the actions recorded before #2305.
ALTER TABLE AGENT_ACTIONS ADD COLUMN ACTOR JSONB NULL;
