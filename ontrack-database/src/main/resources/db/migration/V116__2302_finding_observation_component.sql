-- 116. Component of the scan which made an observation (#2302)
--
-- The part of the project a scan covered, as named by the scanning job: an attribute of the scan,
-- never of the identity of a finding. NULL for an untagged scan, which all the existing
-- observations are.

ALTER TABLE FINDING_OBSERVATIONS ADD COLUMN COMPONENT VARCHAR(100) NULL;
