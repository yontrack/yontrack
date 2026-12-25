-- 114. Alerts on stuck validations (#2293)
--
-- One row per build and validation stamp whose stuck validation was alerted - or recorded without
-- an alert, when it had been stuck for too long. The same build and stamp are alerted again only
-- when a run or a start of the stamp on the build is newer than RECORDED_AT. The row goes with its
-- build or its validation stamp.
--
-- Times are stored as VARCHAR(24), in the Time.forStorage format, as in every other table.

CREATE TABLE VALIDATION_STUCK_ALERTS
(
    BUILD_ID            INTEGER     NOT NULL,
    VALIDATION_STAMP_ID INTEGER     NOT NULL,
    -- Why the validation was stuck (ValidationExpectationStuckReason)
    REASON              VARCHAR(40) NOT NULL,
    RECORDED_AT         VARCHAR(24) NOT NULL,
    -- Whether the validation_stuck event was posted
    NOTIFIED            BOOLEAN     NOT NULL,
    CONSTRAINT VALIDATION_STUCK_ALERTS_PK PRIMARY KEY (BUILD_ID, VALIDATION_STAMP_ID),
    CONSTRAINT VALIDATION_STUCK_ALERTS_FK_BUILD FOREIGN KEY (BUILD_ID) REFERENCES BUILDS (ID) ON DELETE CASCADE,
    CONSTRAINT VALIDATION_STUCK_ALERTS_FK_VALIDATION_STAMP FOREIGN KEY (VALIDATION_STAMP_ID) REFERENCES VALIDATION_STAMPS (ID) ON DELETE CASCADE
);

CREATE INDEX VALIDATION_STUCK_ALERTS_IX_VALIDATION_STAMP ON VALIDATION_STUCK_ALERTS (VALIDATION_STAMP_ID);
