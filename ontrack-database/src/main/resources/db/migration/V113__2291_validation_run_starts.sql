-- 113. Starts of validations, reported by the pipelines (#2291)
--
-- A pipeline reports that it has started a validation of a build, before its result. One row per
-- build and validation stamp: a new start of the same validation (a retry, a re-run) replaces it.
-- The row is kept once the run reports - the time between the starts and the runs is what the
-- limit of a started validation is learned from - and goes with its build or its validation stamp.
--
-- Times are stored as VARCHAR(24), in the Time.forStorage format, as in every other table.

CREATE TABLE VALIDATION_RUN_STARTS
(
    BUILD_ID            INTEGER      NOT NULL,
    VALIDATION_STAMP_ID INTEGER      NOT NULL,
    -- When the validation started, and who reported it
    CREATION            VARCHAR(24)  NOT NULL,
    CREATOR             VARCHAR(100) NOT NULL,
    -- Link to the pipeline run, if any
    URL                 VARCHAR(500) NULL,
    CONSTRAINT VALIDATION_RUN_STARTS_PK PRIMARY KEY (BUILD_ID, VALIDATION_STAMP_ID),
    CONSTRAINT VALIDATION_RUN_STARTS_FK_BUILD FOREIGN KEY (BUILD_ID) REFERENCES BUILDS (ID) ON DELETE CASCADE,
    CONSTRAINT VALIDATION_RUN_STARTS_FK_VALIDATION_STAMP FOREIGN KEY (VALIDATION_STAMP_ID) REFERENCES VALIDATION_STAMPS (ID) ON DELETE CASCADE
);

CREATE INDEX VALIDATION_RUN_STARTS_IX_VALIDATION_STAMP ON VALIDATION_RUN_STARTS (VALIDATION_STAMP_ID);
