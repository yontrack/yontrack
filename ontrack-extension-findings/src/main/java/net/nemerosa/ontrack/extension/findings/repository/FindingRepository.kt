package net.nemerosa.ontrack.extension.findings.repository

import net.nemerosa.ontrack.extension.findings.model.Finding
import net.nemerosa.ontrack.extension.findings.model.FindingExposure
import net.nemerosa.ontrack.extension.findings.model.FindingExposurePeriod
import net.nemerosa.ontrack.extension.findings.model.FindingKind
import net.nemerosa.ontrack.extension.findings.model.FindingObservationSighting
import net.nemerosa.ontrack.extension.findings.model.FindingResolutionReason
import net.nemerosa.ontrack.extension.findings.model.FindingObservation
import net.nemerosa.ontrack.extension.findings.model.FindingSeverity
import net.nemerosa.ontrack.extension.findings.model.FindingState
import net.nemerosa.ontrack.extension.findings.model.RankedFinding
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Storage of the findings, their observations and their exposure.
 *
 * No security check is done at this level.
 */
interface FindingRepository {

    // Findings

    /**
     * Inserts a new finding.
     *
     * @param finding Finding to insert. Its ID is ignored.
     * @return The finding with its assigned ID
     */
    fun insertFinding(finding: Finding): Finding

    /**
     * Updates the mutable fields of a finding, identified by its ID: kind, title, URL, last seen,
     * resolution time and maximum severity. Its key and its first time seen never change.
     */
    fun updateFinding(finding: Finding)

    /**
     * Gets a finding by ID.
     */
    fun findFindingById(id: Int): Finding?

    /**
     * Gets findings by ID.
     */
    fun findFindingsByIds(ids: Collection<Int>): List<Finding>

    /**
     * Gets a finding by its key in a project.
     */
    fun findFindingByKey(projectId: Int, scanner: String, externalId: String, location: String): Finding?

    /**
     * Gets all the findings of a project.
     */
    fun findFindingsByProject(projectId: Int): List<Finding>

    /**
     * Gets all the findings of a project reported by a given scanner.
     */
    fun findFindingsByProjectAndScanner(projectId: Int, scanner: String): List<Finding>

    /**
     * Gets all the findings having the given external ID, across all projects, or across the
     * given projects only.
     *
     * @param externalId External ID of the findings
     * @param projectIds IDs of the projects to look into, `null` for all of them
     */
    fun findFindingsByExternalId(externalId: String, projectIds: Collection<Int>? = null): List<Finding>

    /**
     * The IDs of the projects having a finding whose external ID contains a text, ignoring case.
     *
     * @param text Text the external IDs contain, ignoring case. The LIKE wildcards in it match
     * themselves.
     */
    fun findProjectIdsByExternalIdContaining(text: String): List<Int>

    /**
     * The external IDs of the findings open in at least one of the given projects, ranked by the
     * number of these projects in which they are open, then by severity, the highest first, then
     * by external ID — aggregated by the database.
     *
     * The state of a finding in its project is rolled up from its exposure on the branches which
     * count only, as [FindingState] says; a project is counted once per external ID, by its most
     * exposed finding. A finding exposed only on branches which do not count — outside the branch
     * model, or disabled — has no state, and is left out.
     *
     * @param countingBranchIds IDs of the branches which count, for each project to look into, by
     * project ID
     * @param date Day against which the expiry of the acceptances is evaluated
     * @param size Maximum number of external IDs to return
     */
    fun findRankedFindings(
        countingBranchIds: Map<Int, Set<Int>>,
        date: LocalDate,
        size: Int,
    ): List<RankedFinding>

    /**
     * The external IDs of the findings of the given projects containing a text, ignoring case,
     * whatever their state, ranked as [findRankedFindings] ranks them: by the number of these
     * projects in which they are open, then by severity, the highest first, then by external ID —
     * aggregated by the database. A finding exposed only on branches which do not count — outside
     * the branch model, or disabled — has no state, and is left out.
     *
     * @param countingBranchIds IDs of the branches which count, for each project to look into, by
     * project ID
     * @param text Text the external IDs contain, ignoring case. The LIKE wildcards in it match
     * themselves.
     * @param date Day against which the expiry of the acceptances is evaluated
     * @param size Maximum number of external IDs to return
     */
    fun findSearchedFindings(
        countingBranchIds: Map<Int, Set<Int>>,
        text: String,
        date: LocalDate,
        size: Int,
    ): List<RankedFinding>

    /**
     * Goes through all the findings, of all the projects, by ID.
     */
    fun forEachFinding(code: (Finding) -> Unit)

    // Observations

    /**
     * Inserts observations, as one JDBC batch.
     */
    fun insertObservations(observations: List<FindingObservation>)

    /**
     * Gets the observations of a finding, the most recent first.
     */
    fun findObservationsByFinding(findingId: Int): List<FindingObservation>

    /**
     * Gets the observations made by a validation run.
     */
    fun findObservationsByValidationRun(validationRunId: Int): List<FindingObservation>

    /**
     * Gets the observations made by some validation runs, in one query.
     */
    fun findObservationsByValidationRuns(validationRunIds: Collection<Int>): List<FindingObservation>

    // Components

    /**
     * Components of the observations of some findings, in one query.
     *
     * @param findingIds IDs of the findings
     * @param excludedBranchIds Branches whose observations are not read — the disabled ones
     * @return Distinct components, sorted, per finding ID. The findings never observed by a tagged
     * scan are left out.
     */
    fun findComponentsByFindings(
        findingIds: Collection<Int>,
        excludedBranchIds: Collection<Int> = emptyList(),
    ): Map<Int, List<String>>

    /**
     * Components of the observations of all the findings of a project, in one query.
     *
     * @param projectId ID of the project
     * @param excludedBranchIds Branches whose observations are not read — the disabled ones
     * @return Distinct components, sorted, per finding ID. The findings never observed by a tagged
     * scan are left out.
     */
    fun findComponentsByProject(
        projectId: Int,
        excludedBranchIds: Collection<Int> = emptyList(),
    ): Map<Int, List<String>>

    /**
     * Component of the latest observation of some findings for each branch and stamp they were
     * observed on, in one query.
     *
     * @param findingIds IDs of the findings
     * @return One entry per finding, branch and stamp having an observation, its component being
     * `null` when the latest observation was untagged
     */
    fun findLatestComponentsByFindings(findingIds: Collection<Int>): List<LaneComponent>

    // Scans of a build

    /**
     * Gets the latest run of each scanning stamp of a build, whatever its status: a stamp
     * configured with the given data type, or having a run on this build carrying data of this type.
     *
     * @param buildId ID of the build
     * @param dataTypeId ID of the validation data type of the scans
     */
    fun findLatestScanRuns(buildId: Int, dataTypeId: String): List<ScanRun>

    /**
     * For each of the given stamps, gets its latest scan on the nearest build before the given one
     * having a scan of it: a run carrying data of the given type. A run without it - a plain
     * validation, when the scanner crashed - is not a scan, and is skipped. A stamp without any such
     * run is left out.
     *
     * @param buildId ID of the build to look before
     * @param validationStampIds IDs of the stamps, of the branch of the build
     * @param dataTypeId ID of the validation data type of the scans
     */
    fun findPreviousScanRuns(buildId: Int, validationStampIds: Collection<Int>, dataTypeId: String): List<ScanRun>

    /**
     * Gets the observations of a finding, with the branch and the stamp of their runs, the most
     * recent first.
     */
    fun findObservationSightingsByFinding(findingId: Int): List<FindingObservationSighting>

    /**
     * Gets the severity of the latest observation of some findings by the runs of a validation
     * stamp. A finding whose observations were all purged has none.
     *
     * @return Severity per finding ID
     */
    fun findLatestSeverities(validationStampId: Int, findingIds: Collection<Int>): Map<Int, FindingSeverity>

    /**
     * Most recent observation of each of some findings, on the branches not excluded — the one
     * [findObservationSightingsByFinding] lists first, for many findings in one query.
     *
     * @param findingIds IDs of the findings
     * @param excludedBranchIds IDs of the branches whose observations do not count
     * @return Observation per finding ID, the findings without any observation left out
     */
    fun findLatestObservationsByFindings(
        findingIds: Collection<Int>,
        excludedBranchIds: Collection<Int>,
    ): Map<Int, FindingObservation>

    // Exposure

    /**
     * Saves exposures, as one JDBC batch: a row is created, or replaced when one exists for the
     * same finding, branch and stamp.
     */
    fun saveExposures(exposures: List<FindingExposure>)

    /**
     * Gets the exposure of a finding, on all branches, resolved or not.
     */
    fun findExposuresByFinding(findingId: Int): List<FindingExposure>

    /**
     * Gets the exposure of some findings, on all branches, resolved or not.
     */
    fun findExposuresByFindings(findingIds: Collection<Int>): List<FindingExposure>

    /**
     * Gets the exposure on a branch, for all its stamps, resolved or not.
     */
    fun findExposuresByBranch(branchId: Int): List<FindingExposure>

    /**
     * Gets the exposure on a branch, for the scans of one validation stamp, resolved or not.
     */
    fun findExposuresByBranchAndStamp(branchId: Int, validationStampId: Int): List<FindingExposure>

    // Exposure periods

    /**
     * Opens periods of exposure, as one JDBC batch.
     *
     * @param periods Periods to open. Their ID is ignored.
     */
    fun openExposurePeriods(periods: List<FindingExposurePeriod>)

    /**
     * Ends the open periods of some findings on a branch, for the scans of one stamp.
     *
     * @param branchId ID of the branch
     * @param validationStampId ID of the stamp of the scans
     * @param findingIds IDs of the findings
     * @param endedAt Time of the run which ends the periods
     * @param endedByValidationRunId ID of this run
     * @param endedInBuild Display name of the build of this run
     * @param resolutionReason Why the periods end
     */
    fun closeExposurePeriods(
        branchId: Int,
        validationStampId: Int,
        findingIds: Collection<Int>,
        endedAt: LocalDateTime,
        endedByValidationRunId: Int,
        endedInBuild: String,
        resolutionReason: FindingResolutionReason,
    )

    /**
     * Gets the periods of the exposures of a finding, on all branches, the oldest first.
     */
    fun findExposurePeriodsByFinding(findingId: Int): List<FindingExposurePeriod>

    /**
     * Gets the periods of the exposures of some findings, on all branches, in one query: by
     * finding, then the oldest first.
     */
    fun findExposurePeriodsByFindings(findingIds: Collection<Int>): List<FindingExposurePeriod>
}

/**
 * Component of the latest observation of a finding on a branch, for the scans of one stamp.
 *
 * @property component Component of this observation, `null` when untagged
 */
data class LaneComponent(
    val findingId: Int,
    val branchId: Int,
    val validationStampId: Int,
    val component: String?,
)

/**
 * One run of a stamp on a build.
 *
 * @property kind Kind of the scan, as its findings data says, `null` for a run without findings data
 * or whose data does not say it
 */
data class ScanRun(
    val validationStampId: Int,
    val buildId: Int,
    val validationRunId: Int,
    val kind: FindingKind? = null,
)
