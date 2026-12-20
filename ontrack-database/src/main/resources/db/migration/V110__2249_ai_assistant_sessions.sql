-- 110. Assistant sessions of the AI assistant (#2249)
--
-- A session and its steps are stored here, and nothing about them is kept in memory (ADR 0021):
-- any replica processes the next turn of a session from what this table holds.
--
-- Times are stored as VARCHAR(24), in the Time.forStorage format, as in every other table.

CREATE TABLE AI_ASSISTANT_SESSIONS
(
    ID             VARCHAR(36)  NOT NULL PRIMARY KEY,
    -- Owner of the session, the only one who sees it
    ACCOUNT_ID     INTEGER      NOT NULL,
    -- ID of the assistant definition
    ASSISTANT      VARCHAR(100) NOT NULL,
    MODEL          VARCHAR(200) NOT NULL,
    -- IDLE, RUNNING
    STATE          VARCHAR(20)  NOT NULL,
    CREATED        VARCHAR(24)  NOT NULL,
    LAST_ACTIVITY  VARCHAR(24)  NOT NULL,
    INPUT_TOKENS   BIGINT       NOT NULL DEFAULT 0,
    OUTPUT_TOKENS  BIGINT       NOT NULL DEFAULT 0,
    -- Optional link to what the session is about: a type and an ID within that type, both or none
    CONTEXT_TYPE   VARCHAR(100) NULL,
    CONTEXT_ID     VARCHAR(200) NULL,
    -- Number of the last turn, and of the last turn which is over: the session is running while
    -- the second one is lower than the first one
    LAST_TURN      INTEGER      NOT NULL DEFAULT 0,
    COMPLETED_TURN INTEGER      NOT NULL DEFAULT 0,
    -- Number of the last step, the steps being numbered per session in the order they are stored
    LAST_STEP      INTEGER      NOT NULL DEFAULT 0,
    CONSTRAINT AI_ASSISTANT_SESSIONS_FK_ACCOUNT FOREIGN KEY (ACCOUNT_ID) REFERENCES ACCOUNTS (ID) ON DELETE CASCADE
);

CREATE INDEX AI_ASSISTANT_SESSIONS_IX_ACCOUNT ON AI_ASSISTANT_SESSIONS (ACCOUNT_ID, LAST_ACTIVITY);
CREATE INDEX AI_ASSISTANT_SESSIONS_IX_CONTEXT ON AI_ASSISTANT_SESSIONS (CONTEXT_TYPE, CONTEXT_ID);
CREATE INDEX AI_ASSISTANT_SESSIONS_IX_LAST_ACTIVITY ON AI_ASSISTANT_SESSIONS (LAST_ACTIVITY);

-- Steps of a session: a turn is the message of the user (its first step) and everything done to
-- answer it - the replies of the model, the results of the tools, an error.
CREATE TABLE AI_ASSISTANT_SESSION_STEPS
(
    SESSION_ID    VARCHAR(36) NOT NULL,
    -- Order in which the steps were stored, from 1, per session
    NUMBER        INTEGER     NOT NULL,
    -- Turn the step belongs to, from 1
    TURN          INTEGER     NOT NULL,
    -- USER_MESSAGE, MODEL_REPLY, TOOL_RESULTS, ERROR
    KIND          VARCHAR(20) NOT NULL,
    TIMESTAMP     VARCHAR(24) NOT NULL,
    TEXT          TEXT        NULL,
    -- Data of the kind: the tool calls of a model reply, the results of the tools
    DATA          JSONB       NULL,
    -- Tokens used by the call to the model which gave this step (a model reply)
    INPUT_TOKENS  BIGINT      NOT NULL DEFAULT 0,
    OUTPUT_TOKENS BIGINT      NOT NULL DEFAULT 0,
    CONSTRAINT AI_ASSISTANT_SESSION_STEPS_PK PRIMARY KEY (SESSION_ID, NUMBER),
    CONSTRAINT AI_ASSISTANT_SESSION_STEPS_FK_SESSION FOREIGN KEY (SESSION_ID) REFERENCES AI_ASSISTANT_SESSIONS (ID) ON DELETE CASCADE
);

CREATE INDEX AI_ASSISTANT_SESSION_STEPS_IX_TURN ON AI_ASSISTANT_SESSION_STEPS (SESSION_ID, TURN, NUMBER);
CREATE INDEX AI_ASSISTANT_SESSION_STEPS_IX_TIMESTAMP ON AI_ASSISTANT_SESSION_STEPS (TIMESTAMP);
