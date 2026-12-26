package net.nemerosa.ontrack.extension.findings.query

import net.nemerosa.ontrack.common.api.APIDescription
import net.nemerosa.ontrack.extension.findings.model.Finding
import net.nemerosa.ontrack.extension.findings.model.FindingAcceptance
import net.nemerosa.ontrack.extension.findings.model.FindingKind
import net.nemerosa.ontrack.extension.findings.model.FindingSeverity
import net.nemerosa.ontrack.extension.findings.model.FindingState
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.ValidationRun

/**
 * Summary of the consolidated findings of a build: the findings reported by the latest run of each
 * of its `security-findings` stamps.
 *
 * @property count Number of consolidated findings
 * @property bySeverity All the consolidated findings by their highest severity, whatever their
 * state, every severity present
 * @property newCount Number of new findings
 * @property previousBuild The previous build every scanned stamp compared with, when they all
 * compared with the same one, `null` otherwise
 * @property hasPreviousScans Whether one of the scanned stamps at least has an earlier scan on the branch
 * @property scans Latest run of each `security-findings` stamp of the build, ordered by stamp name
 */
data class BuildFindingsSummary(
    val count: Int,
    val bySeverity: Map<FindingSeverity, Int>,
    val newCount: Int,
    val previousBuild: Build?,
    val hasPreviousScans: Boolean,
    val scans: List<ValidationRun>,
)

/**
 * The scans of a build, consolidated, from which its summary and its pages are read.
 *
 * @property build Build
 * @property runs Latest run of each `security-findings` stamp of the build, ordered by stamp name
 * @property rows Consolidated findings, in their fixed order
 * @property previousBuildId The previous build every scanned stamp compared with, when they all
 * compared with the same one
 * @property hasPreviousScans Whether one of the scanned stamps at least has an earlier scan on the branch
 */
class BuildFindingsScans(
    val build: Build,
    val runs: List<ValidationRun>,
    val rows: List<BuildFindingsComputation.Row>,
    val previousBuildId: Int?,
    val hasPreviousScans: Boolean,
)

/**
 * One consolidated finding of a build.
 *
 * @property finding Finding
 * @property severity Highest severity among the observations
 * @property rawSeverity Severity as the scanner gave it, in the observation with the highest severity
 * @property installedVersion Installed version, from the observation with the highest severity
 * @property fixedVersion Fixed version, from the observation with the highest severity
 * @property acceptance Acceptance, from the observation with the highest severity
 * @property stateOnBranch State of the finding on the branch of the build, `null` without any
 * exposure there
 * @property new Whether the finding is new in this build
 * @property observations Observations of the finding, one per reporting stamp, ordered by stamp name
 */
data class BuildFinding(
    val finding: Finding,
    val severity: FindingSeverity,
    val rawSeverity: String?,
    val installedVersion: String?,
    val fixedVersion: String?,
    val acceptance: FindingAcceptance?,
    val stateOnBranch: FindingState?,
    val new: Boolean,
    val observations: List<FindingObservationView>,
) {
    /**
     * Components of the scans of the build which reported the finding, distinct and sorted, empty
     * when they were all untagged
     */
    val components: List<String>
        get() = observations.mapNotNull { it.observation.component }.distinct().sorted()
}

/**
 * Filter on the consolidated findings of a build. Every criterion is optional, and they all apply
 * together.
 */
@APIDescription("Filter on the consolidated findings of a build. Every criterion is optional, and they all apply together.")
data class BuildFindingFilter(
    @APIDescription("Highest severity of the finding among its observations in the build")
    val severity: FindingSeverity? = null,
    @APIDescription("Kind of scan which reported the finding")
    val kind: FindingKind? = null,
    @APIDescription("Name of the scanner which reported the finding")
    val scanner: String? = null,
    @APIDescription("Name of a validation stamp which reported the finding in the build")
    val validationStamp: String? = null,
    @APIDescription("Only the findings new in the build")
    val newOnly: Boolean? = null,
    @APIDescription("Exact component of a scan which observed the finding: the finding was reported by at least one scan of the build tagged with this component. Cannot be used with `noComponent`.")
    val component: String? = null,
    @APIDescription("Only the findings never observed by a scan with a component: none of the scans of the build which reported the finding was tagged. Cannot be used with `component`.")
    val noComponent: Boolean? = null,
)
