-- 112. Expired sessions of the AI assistant (#2265)
--
-- A session starts with its first message: a context - a draft of the widget designer - with no
-- session left may never have had a conversation. When the retention deletes a session about a
-- context, having had at least one turn, a row here records it for its owner, so that the feature
-- can say the previous conversation no longer exists.
--
-- A row is deleted when its owner starts a session about the context, when the feature closes the
-- sessions about it, and by the retention once it is older than the retention of the sessions.
--
-- Times are stored as VARCHAR(24), in the Time.forStorage format, as in every other table.

CREATE TABLE AI_ASSISTANT_EXPIRED_SESSIONS
(
    -- Owner of the session which expired
    ACCOUNT_ID   INTEGER      NOT NULL,
    CONTEXT_TYPE VARCHAR(100) NOT NULL,
    CONTEXT_ID   VARCHAR(200) NOT NULL,
    -- When the session was deleted by the retention
    EXPIRED      VARCHAR(24)  NOT NULL,
    CONSTRAINT AI_ASSISTANT_EXPIRED_SESSIONS_PK PRIMARY KEY (ACCOUNT_ID, CONTEXT_TYPE, CONTEXT_ID),
    CONSTRAINT AI_ASSISTANT_EXPIRED_SESSIONS_FK_ACCOUNT FOREIGN KEY (ACCOUNT_ID) REFERENCES ACCOUNTS (ID) ON DELETE CASCADE
);

CREATE INDEX AI_ASSISTANT_EXPIRED_SESSIONS_IX_CONTEXT ON AI_ASSISTANT_EXPIRED_SESSIONS (CONTEXT_TYPE, CONTEXT_ID);
CREATE INDEX AI_ASSISTANT_EXPIRED_SESSIONS_IX_EXPIRED ON AI_ASSISTANT_EXPIRED_SESSIONS (EXPIRED);
