package net.nemerosa.ontrack.extension.findings.query

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.findings.model.Finding
import net.nemerosa.ontrack.extension.findings.model.FindingAcceptance
import net.nemerosa.ontrack.extension.findings.model.FindingExposure
import net.nemerosa.ontrack.extension.findings.model.FindingObservation
import net.nemerosa.ontrack.extension.findings.model.FindingState
import net.nemerosa.ontrack.extension.findings.model.RankedFinding
import net.nemerosa.ontrack.model.pagination.PaginatedList
import net.nemerosa.ontrack.model.structure.Branch
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.Project
import net.nemerosa.ontrack.model.structure.ValidationRun
import net.nemerosa.ontrack.model.structure.ValidationStamp
import java.time.LocalDate

/**
 * Reading the findings.
 *
 * Every read is filtered by
 * [ProjectFindingsView][net.nemerosa.ontrack.extension.findings.security.ProjectFindingsView]:
 * a user who cannot see the findings of a project gets none of them — an empty list, not an
 * error — and a user who cannot see the project at all gets nothing either.
 */
interface FindingQueryService {

    /**
     * Findings of a project, by default the most severe first, then the most recently seen. The
     * findings exposed only on branches which do not count — outside the branch model, or
     * disabled — are left out, unless the filter asks for one of these branches by its name.
     *
     * @param project Project
     * @param filter Filter on the findings
     * @param offset Index of the first finding to return
     * @param size Maximum number of findings to return
     * @param sort Order of the findings, applied before the page is cut
     * @throws FindingFilterComponentException When the filter has both a component and no component
     * @param date Day against which the expiry of the acceptances is evaluated
     */
    fun getProjectFindings(
        project: Project,
        filter: FindingFilter,
        offset: Int,
        size: Int,
        sort: FindingSort = FindingSort.DEFAULT,
        date: LocalDate = Time.now.toLocalDate(),
    ): PaginatedList<Finding>

    /**
     * How long some findings have been exposed, as the project findings table shows it, the
     * periods of all of them loaded in one query per project.
     *
     * @param findings Findings, of one or several projects
     * @param branch Name of the branch whose periods count, `null` for the branches which count
     * toward the state of the findings in their project
     * @param date Day against which the expiry of the acceptances is evaluated
     * @return By finding ID. The findings the user cannot see are left out.
     */
    fun getFindingsExposedFor(
        findings: Collection<Finding>,
        branch: String?,
        date: LocalDate = Time.now.toLocalDate(),
    ): Map<Int, FindingExposedForView>

    /**
     * Components of the scans which observed some findings, worked out in one query per project.
     *
     * @param findings Findings, of one or several projects
     * @return Distinct components, sorted, by finding ID. The findings the user cannot see, and the
     * ones never observed by a tagged scan, are left out.
     */
    fun getFindingsComponents(findings: Collection<Finding>): Map<Int, List<String>>

    /**
     * Components of the scans which observed the findings of a project, distinct and sorted. Empty
     * for a project without any tagged scan, and for a user who cannot see its findings.
     */
    fun getProjectFindingComponents(project: Project): List<String>

    /**
     * Summary of the findings of a project: its open findings by severity, and their exposure
     * per branch. Neither the disabled branches nor the findings exposed only on branches which do
     * not count are counted.
     *
     * @param project Project
     * @param date Day against which the expiry of the acceptances is evaluated
     * @return Summary, `null` for a user who cannot see the findings of the project
     */
    fun getProjectFindingsSummary(
        project: Project,
        date: LocalDate = Time.now.toLocalDate(),
    ): FindingsSummary?

    /**
     * Summary of the findings of a branch: its open findings by severity, and the number of its
     * accepted and resolved ones.
     *
     * @param branch Branch
     * @param date Day against which the expiry of the acceptances is evaluated
     * @return Summary, `null` for a user who cannot see the findings of the project
     */
    fun getBranchFindingsSummary(
        branch: Branch,
        date: LocalDate = Time.now.toLocalDate(),
    ): BranchFindingsSummary?

    /**
     * Findings having a given external ID, across all the projects, by project name. The findings
     * exposed only on branches which do not count — outside the branch model, or disabled — are
     * left out.
     *
     * @param externalId External ID of the findings
     * @param projectIds IDs of the projects to look into, `null` for all of them. Whatever they
     * are, the projects whose findings the user cannot see are left out.
     */
    fun getFindingsByExternalId(externalId: String, projectIds: Collection<Int>? = null): List<Finding>

    /**
     * The external IDs of the findings open in at least one of the given projects, ranked by the
     * number of these projects in which they are open, then by severity, the highest first, then by
     * external ID: which finding hurts the most projects.
     *
     * The state of a finding in its project is the one of [getFindingState]: rolled up from the
     * branches which count only.
     *
     * @param projectIds IDs of the projects to look into. The projects whose findings the user
     * cannot see are left out.
     * @param size Maximum number of external IDs to return, at most [MAX_RANKED_FINDINGS]
     * @param date Day against which the expiry of the acceptances is evaluated
     */
    fun getRankedFindings(
        projectIds: Collection<Int>,
        size: Int = DEFAULT_RANKED_FINDINGS,
        date: LocalDate = Time.now.toLocalDate(),
    ): List<RankedFinding>

    /**
     * The external IDs of the findings of the given projects containing a text, ignoring case,
     * whatever their state: open, accepted or resolved. Ranked as [getRankedFindings] ranks them.
     * The findings exposed only on branches which do not count are left out.
     *
     * @param projectIds IDs of the projects to look into. The projects whose findings the user
     * cannot see are left out.
     * @param text Text the external IDs contain, trimmed. A blank one finds nothing. The LIKE
     * wildcards in it match themselves.
     * @param size Maximum number of external IDs to return, at most [MAX_RANKED_FINDINGS]
     * @param date Day against which the expiry of the acceptances is evaluated
     */
    fun getSearchedFindings(
        projectIds: Collection<Int>,
        text: String,
        size: Int = DEFAULT_RANKED_FINDINGS,
        date: LocalDate = Time.now.toLocalDate(),
    ): List<RankedFinding>

    /**
     * The external IDs of the findings of all the projects containing a text, ranked as
     * [getSearchedFindings] ranks them. Only the projects having such a finding are looked into:
     * the branches which count are not worked out for the others.
     *
     * @param text Text the external IDs contain, trimmed. A blank one finds nothing. The LIKE
     * wildcards in it match themselves.
     * @param size Maximum number of external IDs to return, at most [MAX_RANKED_FINDINGS]
     * @param date Day against which the expiry of the acceptances is evaluated
     */
    fun getSearchedFindingsAcrossProjects(
        text: String,
        size: Int = DEFAULT_RANKED_FINDINGS,
        date: LocalDate = Time.now.toLocalDate(),
    ): List<RankedFinding>

    /**
     * Finding by ID, `null` when it does not exist or cannot be seen.
     */
    fun findFindingById(id: Int): Finding?

    /**
     * Findings reported by a validation run, with their observation by this run, the most severe
     * first. Empty for a run which is not a security scan.
     */
    fun getValidationRunFindings(run: ValidationRun): List<FindingObservationView>

    /**
     * The scans of a build, consolidated: the findings reported by the latest run of each of its
     * `security-findings` stamps, whatever its status, one per finding whatever the number of
     * stamps which reported it, in a fixed order — the highest severity first, then the new
     * findings, then by external ID. A build on a disabled branch, or on a branch outside the branch
     * model, still has its findings.
     *
     * A finding is new when, for every stamp reporting it in this build, the latest scan of this
     * stamp on the previous build of the branch having a scan of it — a run carrying findings data —
     * did not report it, a stamp without any earlier scan making its findings new.
     *
     * Its summary and its pages are read from it, so that a GraphQL request computes it once per build.
     *
     * @param build Build
     * @return `null` for a user who cannot see the findings of the project, and for a build without
     * any run of a `security-findings` stamp
     */
    fun getBuildFindingsScans(build: Build): BuildFindingsScans?

    /**
     * Summary of the consolidated findings of a build, see [getBuildFindingsScans].
     *
     * @return Summary, `null` for a user who cannot see the findings of the project, and for a build
     * without any run of a `security-findings` stamp
     */
    fun getBuildFindingsSummary(build: Build): BuildFindingsSummary?

    /**
     * Summary of the consolidated findings of a build, from its scans.
     */
    fun getBuildFindingsSummary(scans: BuildFindingsScans): BuildFindingsSummary

    /**
     * Consolidated findings of a build, see [getBuildFindingsScans].
     *
     * @param build Build
     * @param filter Filter on the findings, applied before the page is cut
     * @param offset Index of the first finding to return
     * @param size Maximum number of findings to return
     * @param date Day against which the expiry of the acceptances is evaluated, for the state of
     * the findings on the branch of the build
     * @return Empty for a user who cannot see the findings of the project
     * @throws FindingFilterComponentException When the filter has both a component and no component
     */
    fun getBuildFindings(
        build: Build,
        filter: BuildFindingFilter,
        offset: Int,
        size: Int,
        date: LocalDate = Time.now.toLocalDate(),
    ): PaginatedList<BuildFinding>

    /**
     * Consolidated findings of a build, from its scans, as [getBuildFindings] gives them.
     */
    fun getBuildFindings(
        scans: BuildFindingsScans,
        filter: BuildFindingFilter,
        offset: Int,
        size: Int,
        date: LocalDate = Time.now.toLocalDate(),
    ): PaginatedList<BuildFinding>

    /**
     * State of a finding in its project, `null` when it is exposed only on branches which do not
     * count: outside the branch model, or disabled.
     */
    fun getFindingState(finding: Finding, date: LocalDate = Time.now.toLocalDate()): FindingState?

    /**
     * States of some findings in their project, worked out per project rather than per finding,
     * so that the branches of a project are not listed again for each of its findings.
     *
     * @param findings Findings, of one or several projects
     * @param date Day against which the expiry of the acceptances is evaluated
     * @return By finding ID. The findings the user cannot see, and the ones exposed only on
     * branches which do not count, are left out.
     */
    fun getFindingStates(
        findings: Collection<Finding>,
        date: LocalDate = Time.now.toLocalDate(),
    ): Map<Int, FindingState>

    /**
     * Exposure of a finding on the enabled branches of its project, resolved or not, by branch then
     * stamp, each saying whether its branch counts toward the state of the finding in the project.
     */
    fun getFindingExposures(finding: Finding): List<FindingExposureView>

    /**
     * Exposures of some findings, each as [getFindingExposures] gives them, worked out per project
     * rather than per finding, so that the branches of a project are not listed again for each of
     * its findings.
     *
     * @param findings Findings, of one or several projects
     * @return By finding ID. The findings the user cannot see, and the ones without any exposure on
     * an enabled branch, are left out.
     */
    fun getFindingsExposures(findings: Collection<Finding>): Map<Int, List<FindingExposureView>>

    /**
     * Observations of a finding, the most recent first. The ones of the disabled branches are left
     * out, unless the filter asks for one of these branches.
     *
     * @param filter Filter on the observations: their branch, their stamp, their time
     */
    fun getFindingObservations(
        finding: Finding,
        offset: Int,
        size: Int,
        filter: FindingObservationFilter = FindingObservationFilter(),
    ): PaginatedList<FindingObservationView>

    /**
     * Periods of an exposure, the oldest first, with their stretches under an acceptance.
     *
     * @param exposure Exposure, as returned by [getFindingExposures]
     * @param date Day against which the expiry of the acceptances is evaluated
     */
    fun getExposurePeriods(
        exposure: FindingExposureView,
        date: LocalDate = Time.now.toLocalDate(),
    ): List<FindingExposurePeriodView>

    /**
     * Where and when a finding was first seen: the start of the earliest period of its exposures on
     * the enabled branches. `null` when it has none, or when it cannot be seen.
     */
    fun getFindingFirstSeenIn(finding: Finding): FindingSighting?

    /**
     * Where and when a finding resolved in its project: for a finding
     * [resolved][FindingState.RESOLVED] there, the latest end of a period of its exposures on the
     * branches which count. `null` otherwise.
     *
     * @param date Day against which the expiry of the acceptances is evaluated
     */
    fun getFindingResolvedIn(finding: Finding, date: LocalDate = Time.now.toLocalDate()): FindingSighting?

    /**
     * History of a finding on the enabled branches, the most recent first: the periods of its
     * exposures, the changes of acceptance within them, and its observations, grouped between these.
     *
     * @param date Day against which the expiry of the acceptances is evaluated
     */
    fun getFindingHistory(
        finding: Finding,
        offset: Int,
        size: Int,
        date: LocalDate = Time.now.toLocalDate(),
    ): PaginatedList<FindingHistoryEntryView>

    /**
     * Acceptance recorded by the most recent observation of a finding on an enabled branch, `null`
     * when this observation carries none or when there is none: purged, or all on disabled branches.
     */
    fun getFindingAcceptance(finding: Finding): FindingAcceptance?

    /**
     * Most recent observation of each of some findings on an enabled branch — the one
     * [getFindingAcceptance] reads its acceptance from — worked out in one query per project.
     *
     * @param findings Findings, of one or several projects
     * @return By finding ID. The findings the user cannot see, and the ones without any observation
     * on an enabled branch, are left out.
     */
    fun getFindingsLatestObservations(findings: Collection<Finding>): Map<Int, FindingObservation>

    companion object {
        /**
         * Number of ranked findings returned by default
         */
        const val DEFAULT_RANKED_FINDINGS = 20

        /**
         * Maximum number of ranked findings returned, whatever the size asked for
         */
        const val MAX_RANKED_FINDINGS = 100
    }
}

/**
 * Exposure of a finding on a branch, for the scans of one stamp, with the branch and the stamp.
 *
 * @property counts Whether the branch counts toward the state of the finding in its project:
 * matched by the branch model of the project (every branch when it has none)
 * @property latestComponent Component of the latest scan of the stamp on the branch which reported
 * the finding, `null` when untagged or when its observations were purged
 */
data class FindingExposureView(
    val exposure: FindingExposure,
    val branch: Branch,
    val validationStamp: ValidationStamp,
    val counts: Boolean,
    val latestComponent: String? = null,
)

/**
 * Observation of a finding, with the finding and the validation run of the scan.
 */
data class FindingObservationView(
    val observation: FindingObservation,
    val finding: Finding,
    val validationRun: ValidationRun,
)

/**
 * How long a finding has been exposed, with the branch and the stamp of its longest ongoing period.
 *
 * @property exposedFor How long the finding has been exposed
 * @property branch Branch of the longest ongoing period, if any
 * @property validationStamp Stamp of the longest ongoing period, if any
 * @property ongoingSeconds Duration of the longest ongoing period, until now, if any
 * @property lastEpisodeSeconds Length of the last episode, until now while it is ongoing, if any
 */
data class FindingExposedForView(
    val exposedFor: FindingExposedFor,
    val branch: Branch?,
    val validationStamp: ValidationStamp?,
    val ongoingSeconds: Long?,
    val lastEpisodeSeconds: Long?,
)
