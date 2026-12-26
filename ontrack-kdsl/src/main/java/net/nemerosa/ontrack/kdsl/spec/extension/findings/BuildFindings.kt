package net.nemerosa.ontrack.kdsl.spec.extension.findings

import com.apollographql.apollo.api.Optional
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.BuildFindingsQuery
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.BuildFindingsSummaryQuery
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.BuildFindingFilter
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.FindingKind
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.FindingSeverity
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.FindingState
import net.nemerosa.ontrack.kdsl.connector.graphqlConnector
import net.nemerosa.ontrack.kdsl.spec.Build

/**
 * Summary of the consolidated security findings of a build.
 *
 * @property count Number of findings of the build
 * @property bySeverity All the findings by their highest severity, whatever their state, every
 * severity present, the most severe first
 * @property newCount Number of findings new in this build
 * @property previousBuild Name of the previous build every scanned stamp compared with, when they
 * all compared with the same one
 * @property hasPreviousScans Whether one of the scanned stamps at least has an earlier scan on the branch
 * @property scans Names of the scanned `security-findings` stamps, ordered by name
 */
data class BuildFindingsSummary(
    val count: Int,
    val bySeverity: Map<FindingSeverity, Int>,
    val newCount: Int,
    val previousBuild: String?,
    val hasPreviousScans: Boolean,
    val scans: List<String>,
)

/**
 * One consolidated finding of a build.
 *
 * @property finding Finding
 * @property severity Highest severity among the observations of the build
 * @property rawSeverity Severity as the scanner gave it, from the observation having the highest severity
 * @property installedVersion Installed version, from the observation having the highest severity
 * @property fixedVersion Fixed version, from the observation having the highest severity
 * @property stateOnBranch State of the finding on the branch of the build
 * @property new Whether the finding is new in this build
 * @property validationStamps Names of the stamps which reported the finding, ordered by name
 * @property components Components of the scans of the build which reported the finding, sorted.
 * Empty when none of them was tagged with a component.
 */
data class BuildFinding(
    val finding: Finding,
    val severity: FindingSeverity,
    val rawSeverity: String?,
    val installedVersion: String?,
    val fixedVersion: String?,
    val stateOnBranch: FindingState?,
    val new: Boolean,
    val validationStamps: List<String>,
    val components: List<String>,
)

/**
 * Page of the consolidated findings of a build.
 *
 * @property totalSize Total number of findings matching the filter
 * @property items Findings of the page
 */
data class BuildFindingPage(
    val totalSize: Int,
    val items: List<BuildFinding>,
)

/**
 * Summary of the consolidated security findings of this build, `null` for a user who is not
 * granted the view of the findings of the project, and for a build without any scan.
 */
val Build.findingsSummary: BuildFindingsSummary?
    get() = graphqlConnector.query(
        BuildFindingsSummaryQuery(buildId = id.toInt())
    )?.build?.findingsSummary?.let { summary ->
        BuildFindingsSummary(
            count = summary.count,
            bySeverity = summary.bySeverity.associate { it.severity to it.count },
            newCount = summary.newCount,
            previousBuild = summary.previousBuild?.name,
            hasPreviousScans = summary.hasPreviousScans,
            scans = summary.scans.mapNotNull { it.validationStamp.name },
        )
    }

/**
 * Consolidated security findings of this build, one per finding whatever the number of stamps
 * which reported it: the highest severity first, then the new findings, then by external ID.
 * Empty for a user who is not granted the view of the findings of the project.
 *
 * All the criteria are optional, and apply together.
 *
 * @param severity Highest severity of the finding in the build
 * @param kind Kind of scan which reported the finding
 * @param scanner Name of the scanner which reported the finding
 * @param validationStamp Name of a stamp which reported the finding in the build
 * @param newOnly Only the findings new in the build
 * @param component Component of a scan of the build which reported the finding
 * @param noComponent Only the findings no scan of the build tagged with a component reported. Not
 * together with [component].
 * @param offset Offset of the page
 * @param size Size of the page
 */
fun Build.findings(
    severity: FindingSeverity? = null,
    kind: FindingKind? = null,
    scanner: String? = null,
    validationStamp: String? = null,
    newOnly: Boolean? = null,
    component: String? = null,
    noComponent: Boolean? = null,
    offset: Int = 0,
    size: Int = 20,
): BuildFindingPage {
    val page = graphqlConnector.query(
        BuildFindingsQuery(
            buildId = id.toInt(),
            filter = Optional.present(
                BuildFindingFilter(
                    severity = Optional.presentIfNotNull(severity),
                    kind = Optional.presentIfNotNull(kind),
                    scanner = Optional.presentIfNotNull(scanner),
                    validationStamp = Optional.presentIfNotNull(validationStamp),
                    newOnly = Optional.presentIfNotNull(newOnly),
                    component = Optional.presentIfNotNull(component),
                    noComponent = Optional.presentIfNotNull(noComponent),
                )
            ),
            offset = Optional.present(offset),
            size = Optional.present(size),
        )
    )?.build?.findings
    return BuildFindingPage(
        totalSize = page?.pageInfo?.totalSize ?: 0,
        items = page?.pageItems?.map { item ->
            BuildFinding(
                finding = item.finding.findingFragment.toFinding(),
                severity = item.severity,
                rawSeverity = item.rawSeverity,
                installedVersion = item.installedVersion,
                fixedVersion = item.fixedVersion,
                stateOnBranch = item.stateOnBranch,
                new = item.new,
                validationStamps = item.observations.mapNotNull { it.validationRun.validationStamp.name },
                components = item.components,
            )
        } ?: emptyList(),
    )
}
