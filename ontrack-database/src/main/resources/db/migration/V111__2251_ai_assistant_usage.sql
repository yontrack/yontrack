-- 111. Usage of the AI assistant (#2251)
--
-- One row per call to the model, written in the transaction which stores its reply. The daily token
-- budget of a user is computed from these rows, never from memory (ADR 0021).
--
-- Not linked to the sessions on purpose: deleting a session - by its user, by the feature owning it,
-- or by the retention - must not give its tokens back to the budget. Only the rows of the current
-- budget window are needed: the retention job of the sessions purges the older ones.
--
-- Times are stored as VARCHAR(24), in the Time.forStorage format, as in every other table.

CREATE TABLE AI_ASSISTANT_USAGE
(
    ID            SERIAL PRIMARY KEY NOT NULL,
    -- Owner of the session the call was made for
    ACCOUNT_ID    INTEGER            NOT NULL,
    -- Session the call was made for, kept as a plain value: the session may be gone
    SESSION_ID    VARCHAR(36)        NOT NULL,
    TIMESTAMP     VARCHAR(24)        NOT NULL,
    -- ID of the assistant definition
    ASSISTANT     VARCHAR(100)       NOT NULL,
    -- Kind of the provider
    PROVIDER      VARCHAR(100)       NOT NULL,
    MODEL         VARCHAR(200)       NOT NULL,
    INPUT_TOKENS  BIGINT             NOT NULL DEFAULT 0,
    OUTPUT_TOKENS BIGINT             NOT NULL DEFAULT 0,
    CONSTRAINT AI_ASSISTANT_USAGE_FK_ACCOUNT FOREIGN KEY (ACCOUNT_ID) REFERENCES ACCOUNTS (ID) ON DELETE CASCADE
);

CREATE INDEX AI_ASSISTANT_USAGE_IX_ACCOUNT ON AI_ASSISTANT_USAGE (ACCOUNT_ID, TIMESTAMP);
CREATE INDEX AI_ASSISTANT_USAGE_IX_TIMESTAMP ON AI_ASSISTANT_USAGE (TIMESTAMP);
