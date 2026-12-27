-- 118. Write modes of the agents and agent actions (#2304, ADR 0026)
--
-- Times are stored as VARCHAR(24), in the Time.forStorage format, as in every other table.

-- Write mode chosen by an account for a channel - for an agent, by its owner. No row: read-only.
-- The ceiling is a global setting, never written here: lowering it rewrites no row.
CREATE TABLE AGENT_WRITE_MODES
(
    ACCOUNT_ID INTEGER     NOT NULL,
    -- MCP (later CHAT)
    CHANNEL    VARCHAR(20) NOT NULL,
    -- READ_ONLY, CONFIRM, AUTO
    MODE       VARCHAR(20) NOT NULL,
    CONSTRAINT AGENT_WRITE_MODES_PK PRIMARY KEY (ACCOUNT_ID, CHANNEL),
    CONSTRAINT AGENT_WRITE_MODES_FK_ACCOUNT FOREIGN KEY (ACCOUNT_ID) REFERENCES ACCOUNTS (ID) ON DELETE CASCADE
);

-- Agent actions: one write an agent asked for through a channel, whatever the mode, kept for the
-- retention period (ontrack.config.extension.ai.agent-actions.retention).
CREATE TABLE AGENT_ACTIONS
(
    ID              VARCHAR(36)   NOT NULL PRIMARY KEY,
    -- Who called: the agent, or the person
    ACCOUNT_ID      INTEGER       NOT NULL,
    -- Who is accountable: the owner of the agent, or the account itself
    OWNER_ID        INTEGER       NOT NULL,
    -- MCP (later CHAT)
    CHANNEL         VARCHAR(20)   NOT NULL,
    TOOL            VARCHAR(64)   NOT NULL,
    ARGUMENTS       JSONB         NOT NULL,
    -- SHA-256 of the tool and of its canonical arguments
    HASH            VARCHAR(64)   NOT NULL,
    SUMMARY         VARCHAR(500)  NOT NULL,
    CLIENT_NAME     VARCHAR(200)  NULL,
    AGENT_SESSION   VARCHAR(255)  NULL,
    AGENT_SESSION_LINK VARCHAR(1000) NULL,
    -- Project the arguments resolve to, if any
    PROJECT_ID      INTEGER       NULL,
    -- PENDING, APPROVED, REJECTED, EXPIRED, EXECUTED, FAILED
    STATUS          VARCHAR(20)   NOT NULL,
    CREATED         VARCHAR(24)   NOT NULL,
    DECIDED         VARCHAR(24)   NULL,
    -- Who decided: null when the mode decided (auto)
    DECIDED_BY      INTEGER       NULL,
    EXECUTED        VARCHAR(24)   NULL,
    -- Result or error, truncated as the results of the tools are
    RESULT          TEXT          NULL,
    ERROR           TEXT          NULL,
    CONSTRAINT AGENT_ACTIONS_FK_ACCOUNT FOREIGN KEY (ACCOUNT_ID) REFERENCES ACCOUNTS (ID) ON DELETE CASCADE,
    CONSTRAINT AGENT_ACTIONS_FK_OWNER FOREIGN KEY (OWNER_ID) REFERENCES ACCOUNTS (ID) ON DELETE CASCADE,
    CONSTRAINT AGENT_ACTIONS_FK_PROJECT FOREIGN KEY (PROJECT_ID) REFERENCES PROJECTS (ID) ON DELETE CASCADE,
    CONSTRAINT AGENT_ACTIONS_FK_DECIDED_BY FOREIGN KEY (DECIDED_BY) REFERENCES ACCOUNTS (ID) ON DELETE SET NULL
);

CREATE INDEX AGENT_ACTIONS_IX_OWNER ON AGENT_ACTIONS (OWNER_ID, CREATED);
CREATE INDEX AGENT_ACTIONS_IX_ACCOUNT ON AGENT_ACTIONS (ACCOUNT_ID, CREATED);
CREATE INDEX AGENT_ACTIONS_IX_PROJECT ON AGENT_ACTIONS (PROJECT_ID);
CREATE INDEX AGENT_ACTIONS_IX_STATUS ON AGENT_ACTIONS (STATUS, CREATED);
CREATE INDEX AGENT_ACTIONS_IX_CREATED ON AGENT_ACTIONS (CREATED);
