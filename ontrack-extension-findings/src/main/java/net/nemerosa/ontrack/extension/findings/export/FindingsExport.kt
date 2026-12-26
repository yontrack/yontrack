package net.nemerosa.ontrack.extension.findings.export

import net.nemerosa.ontrack.extension.findings.model.Finding
import net.nemerosa.ontrack.extension.findings.model.FindingAcceptance
import net.nemerosa.ontrack.extension.findings.model.FindingSeverity
import net.nemerosa.ontrack.extension.findings.model.FindingState
import java.time.LocalDateTime

/**
 * The findings matching a filter on a findings page — of a project or of a build — as they are
 * exported, whatever the format: the rows, in the order of the page, at most [maxRows] of them, and
 * what the file says of itself.
 *
 * @property scope What the findings are the findings of
 * @property filters Criteria of the filter applied, by their name on the page, the empty ones left out
 * @property generatedAt When the export was made, UTC
 * @property generatedBy Name of the user who made it, if any
 * @property yontrackVersion Version of Yontrack which made it
 * @property pageUri Absolute URI of the findings page, filtered as the export
 * @property total Number of findings matching the filter, beyond [maxRows] included
 * @property maxRows Maximum number of rows of an export
 * @property counts Findings matching the filter, beyond [maxRows] included, by severity then state:
 * the state on [statesOnBranch] when there is one, the state in the project otherwise — `null`
 * without any state there
 * @property statesOnBranch Name of the branch whose states the counts and the rows give: the branch of
 * a build, the branch of the filter of a project — `null` for the states in the project
 * @property newCount Number of new findings matching the filter, for a build only
 * @property scannedStamps Names of the stamps which scanned the build, for a build only
 * @property rows Rows of the export, at most [maxRows] of them
 */
data class FindingsExport(
    val scope: FindingsExportScope,
    val filters: List<FindingsExportCriterion>,
    val generatedAt: LocalDateTime,
    val generatedBy: String?,
    val yontrackVersion: String,
    val pageUri: String,
    val total: Int,
    val maxRows: Int,
    val counts: Map<FindingSeverity, Map<FindingState?, Int>>,
    val statesOnBranch: String? = null,
    val newCount: Int?,
    val scannedStamps: List<String>,
    val rows: List<FindingsExportRow>,
) {
    /**
     * Whether some findings matching the filter were left out, beyond [maxRows]
     */
    val truncated: Boolean get() = rows.size < total
}

/**
 * What exported findings are the findings of.
 */
sealed interface FindingsExportScope {

    /**
     * Name of the project
     */
    val project: String

    /**
     * Findings of a project
     */
    data class OfProject(override val project: String) : FindingsExportScope

    /**
     * Consolidated findings of a build
     *
     * @property branch Name of the branch
     * @property build Display name of the build, its name when it has none
     */
    data class OfBuild(
        override val project: String,
        val branch: String,
        val build: String,
    ) : FindingsExportScope
}

/**
 * One criterion of the filter of an export, as the page names it.
 *
 * @property name Name of the criterion: `Severity`, `State`...
 * @property value Its value, as it reads on the page
 */
data class FindingsExportCriterion(
    val name: String,
    val value: String,
)

/**
 * One exported finding.
 *
 * @property finding Finding
 * @property severity Maximum severity of the finding for a project, the highest among its
 * observations in the build for a build
 * @property rawSeverity Severity as the scanner gave it: on the latest observation for a project, on
 * the observation with the highest severity for a build
 * @property installedVersion Installed version, from the same observation
 * @property fixedVersion Fixed version, from the same observation
 * @property acceptance Acceptance, from the same observation
 * @property acceptanceEffective Whether the acceptance holds on the day of the export
 * @property state State of the finding in its project, `null` when it is exposed only on branches
 * which do not count
 * @property exposedOn Names of the branches the finding is exposed on, accepted or not, resolved
 * ones left out
 * @property exposedForSeconds How long the finding has been exposed, by its longest ongoing period,
 * for a project only — `null` without any ongoing period
 * @property findingUri Absolute URI of the page of the finding
 * @property stateOnBranch State of the finding on the branch of the build, or on the branch of the
 * filter of a project — `null` without any exposure there, or without any such branch
 * @property new Whether the finding is new in the build, for a build only — `null` for a project
 * @property stamps Names of the stamps which reported the finding in the build, for a build only
 * @property components Components of the scans which observed the finding, distinct and sorted: of
 * all its observations for a project, of the scans of the build for a build. Empty when untagged.
 */
data class FindingsExportRow(
    val finding: Finding,
    val severity: FindingSeverity,
    val rawSeverity: String?,
    val installedVersion: String?,
    val fixedVersion: String?,
    val acceptance: FindingAcceptance?,
    val acceptanceEffective: Boolean,
    val state: FindingState?,
    val exposedOn: List<String>,
    val exposedForSeconds: Long?,
    val findingUri: String,
    val stateOnBranch: FindingState? = null,
    val new: Boolean? = null,
    val stamps: List<String> = emptyList(),
    val components: List<String> = emptyList(),
) {
    /**
     * The state the export reads: on the branch when there is one, in the project otherwise
     */
    val effectiveState: FindingState? get() = stateOnBranch ?: state
}
