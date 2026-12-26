-- 117. Index on the component of the observations (#2302)
--
-- The components of the findings - for the filter on a component, the components of a finding and
-- the components of a project - are read from the tagged observations of the findings only.

CREATE INDEX CONCURRENTLY IF NOT EXISTS FINDING_OBSERVATIONS_IX_FINDING_COMPONENT
    ON FINDING_OBSERVATIONS (FINDING_ID, COMPONENT)
    WHERE COMPONENT IS NOT NULL;
