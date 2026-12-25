-- 115. Indexes on the creation of the builds, of the validation run statuses and of the starts (#2293)
--
-- The scan of the stuck validations looks only at the branches having a build created, or a
-- validation run reported, or a validation started, within the activity window of its settings.

CREATE INDEX CONCURRENTLY IF NOT EXISTS BUILDS_IX_CREATION ON BUILDS (CREATION);
CREATE INDEX CONCURRENTLY IF NOT EXISTS VALIDATION_RUN_STATUSES_IX_CREATION ON VALIDATION_RUN_STATUSES (CREATION);
CREATE INDEX CONCURRENTLY IF NOT EXISTS VALIDATION_RUN_STARTS_IX_CREATION ON VALIDATION_RUN_STARTS (CREATION);
