package net.nemerosa.ontrack.extension.findings.export

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.extension.findings.model.Finding
import net.nemerosa.ontrack.extension.findings.model.FindingExposureState
import net.nemerosa.ontrack.extension.findings.model.FindingObservation
import net.nemerosa.ontrack.extension.findings.model.FindingSeverity
import net.nemerosa.ontrack.extension.findings.model.FindingState
import net.nemerosa.ontrack.extension.findings.query.BuildFindingFilter
import net.nemerosa.ontrack.extension.findings.query.FindingComponentCriterion
import net.nemerosa.ontrack.extension.findings.query.FindingFilter
import net.nemerosa.ontrack.extension.findings.query.FindingQueryService
import net.nemerosa.ontrack.extension.findings.query.FindingSort
import net.nemerosa.ontrack.extension.findings.security.ProjectFindingsView
import net.nemerosa.ontrack.model.security.SecurityService
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.BuildDisplayNameService
import net.nemerosa.ontrack.model.structure.Project
import net.nemerosa.ontrack.model.support.EnvService
import net.nemerosa.ontrack.model.support.OntrackConfigProperties
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.net.URLEncoder
import java.time.LocalDate

@Service
@Transactional(readOnly = true)
class FindingsExportServiceImpl(
    private val securityService: SecurityService,
    private val findingQueryService: FindingQueryService,
    private val buildDisplayNameService: BuildDisplayNameService,
    private val envService: EnvService,
    private val ontrackConfigProperties: OntrackConfigProperties,
    private val findingsConfigProperties: FindingsConfigProperties,
) : FindingsExportService {

    override val maxRows: Int get() = findingsConfigProperties.export.maxRows.coerceAtLeast(1)

    override fun exportProject(project: Project, filter: FindingFilter, sort: FindingSort): FindingsExport {
        securityService.checkProjectFunction(project, ProjectFindingsView::class.java)
        val now = Time.now()
        val date = now.toLocalDate()
        val maxRows = this.maxRows
        // All of them, for the counts: the findings of a project are filtered in memory anyway
        val findings = findingQueryService.getProjectFindings(project, filter, 0, ALL, sort, date).pageItems
        val states = chunked(findings) { findingQueryService.getFindingStates(it, date) }
        // On a given branch, the state is the one on this branch, as the filter of the page reads it
        val branch = filter.branch?.takeIf { it.isNotBlank() }
        val branchStates = branch?.let { branchStates(findings, it, date) }
        val kept = findings.take(maxRows)
        val enrichment = enrichment(kept, date)
        val exposedFor = chunked(kept) { findingQueryService.getFindingsExposedFor(it, branch, date) }
        // Components of all the observations of the findings
        val components = chunked(kept) { findingQueryService.getFindingsComponents(it) }
        val rows = kept.map { finding ->
            val observation = enrichment.observations[finding.id]
            val acceptance = observation?.acceptance
            FindingsExportRow(
                finding = finding,
                severity = finding.maxSeverity,
                rawSeverity = observation?.rawSeverity,
                installedVersion = observation?.installedVersion,
                fixedVersion = observation?.fixedVersion,
                acceptance = acceptance,
                acceptanceEffective = acceptance?.isEffectiveOn(date) ?: false,
                state = states[finding.id],
                exposedOn = enrichment.exposedOn[finding.id] ?: emptyList(),
                exposedForSeconds = exposedFor[finding.id]?.ongoingSeconds,
                findingUri = findingUri(finding),
                stateOnBranch = branchStates?.get(finding.id),
                components = components[finding.id] ?: emptyList(),
            )
        }
        return FindingsExport(
            scope = FindingsExportScope.OfProject(project.name),
            filters = projectCriteria(filter, sort),
            generatedAt = now,
            generatedBy = generatedBy(),
            yontrackVersion = envService.version.display,
            pageUri = pageUri("extension/findings/project/${project.id()}", projectQuery(filter, sort)),
            total = findings.size,
            maxRows = maxRows,
            counts = counts(findings.map { it.maxSeverity to (if (branchStates != null) branchStates[it.id] else states[it.id]) }),
            statesOnBranch = branch,
            newCount = null,
            scannedStamps = emptyList(),
            rows = rows,
        )
    }

    override fun exportBuild(build: Build, filter: BuildFindingFilter): FindingsExport {
        securityService.checkProjectFunction(build, ProjectFindingsView::class.java)
        // Rejecting a filter which cannot match, even for a build without any scan
        FindingComponentCriterion.of(filter.component, filter.noComponent)
        val now = Time.now()
        val date = now.toLocalDate()
        val maxRows = this.maxRows
        val scans = findingQueryService.getBuildFindingsScans(build)
        val findings = scans
            ?.let { findingQueryService.getBuildFindings(it, filter, 0, ALL, date).pageItems }
            ?: emptyList()
        val kept = findings.take(maxRows)
        val keptFindings = kept.map { it.finding }
        val states = chunked(keptFindings) { findingQueryService.getFindingStates(it, date) }
        val enrichment = enrichment(keptFindings, date)
        val rows = kept.map { buildFinding ->
            val finding = buildFinding.finding
            val acceptance = buildFinding.acceptance
            FindingsExportRow(
                finding = finding,
                severity = buildFinding.severity,
                rawSeverity = buildFinding.rawSeverity,
                installedVersion = buildFinding.installedVersion,
                fixedVersion = buildFinding.fixedVersion,
                acceptance = acceptance,
                acceptanceEffective = acceptance?.isEffectiveOn(date) ?: false,
                state = states[finding.id],
                exposedOn = enrichment.exposedOn[finding.id] ?: emptyList(),
                exposedForSeconds = null,
                findingUri = findingUri(finding),
                stateOnBranch = buildFinding.stateOnBranch,
                new = buildFinding.new,
                stamps = buildFinding.observations.map { it.validationRun.validationStamp.name },
                // Components of the scans of the build only
                components = buildFinding.components,
            )
        }
        return FindingsExport(
            scope = FindingsExportScope.OfBuild(
                project = build.project.name,
                branch = build.branch.name,
                build = buildDisplayNameService.getFirstBuildDisplayName(build) ?: build.name,
            ),
            filters = buildCriteria(filter),
            generatedAt = now,
            generatedBy = generatedBy(),
            yontrackVersion = envService.version.display,
            pageUri = pageUri("extension/findings/build/${build.id()}", buildQuery(filter)),
            total = findings.size,
            maxRows = maxRows,
            counts = counts(findings.map { it.severity to it.stateOnBranch }),
            statesOnBranch = build.branch.name,
            newCount = findings.count { it.new },
            scannedStamps = scans?.runs?.map { it.validationStamp.name } ?: emptyList(),
            rows = rows,
        )
    }

    private class Enrichment(
        val observations: Map<Int, FindingObservation>,
        val exposedOn: Map<Int, List<String>>,
    )

    /**
     * What the rows add to the findings, read for the rows only, in one go.
     */
    private fun enrichment(findings: List<Finding>, date: LocalDate): Enrichment {
        val exposures = chunked(findings) { findingQueryService.getFindingsExposures(it) }
        return Enrichment(
            observations = chunked(findings) { findingQueryService.getFindingsLatestObservations(it) },
            exposedOn = exposures.mapValues { (_, views) ->
                views.filter { it.exposure.stateOn(date) != FindingExposureState.RESOLVED }
                    .map { it.branch.name }
                    .distinct()
            },
        )
    }

    /**
     * States of the findings on a branch, from their exposure there — `null` without any.
     */
    private fun branchStates(findings: List<Finding>, branch: String, date: LocalDate): Map<Int, FindingState?> {
        val exposures = chunked(findings) { findingQueryService.getFindingsExposures(it) }
        return findings.associate { finding ->
            val onBranch = exposures[finding.id]?.filter { it.branch.name == branch } ?: emptyList()
            finding.id to onBranch.takeIf { it.isNotEmpty() }?.let { views ->
                FindingState.of(FindingExposureState.of(views.map { it.exposure.stateOn(date) }))
            }
        }
    }

    /**
     * A lookup by findings, in chunks, so that no query binds more parameters than the database takes.
     */
    private fun <V> chunked(findings: List<Finding>, lookup: (List<Finding>) -> Map<Int, V>): Map<Int, V> =
        if (findings.size <= CHUNK_SIZE) {
            lookup(findings)
        } else {
            findings.chunked(CHUNK_SIZE).flatMap { lookup(it).entries.map { e -> e.toPair() } }.toMap()
        }

    private fun counts(items: List<Pair<FindingSeverity, FindingState?>>): Map<FindingSeverity, Map<FindingState?, Int>> =
        items.groupBy({ it.first }, { it.second }).mapValues { (_, states) -> states.groupingBy { it }.eachCount() }

    private fun generatedBy(): String? =
        securityService.currentUser?.account?.fullName?.takeIf { it.isNotBlank() }

    private val url: String get() = ontrackConfigProperties.url.trimEnd('/')

    private fun findingUri(finding: Finding) = "$url/extension/findings/finding/${finding.id}"

    private fun pageUri(path: String, query: List<Pair<String, String>>): String =
        if (query.isEmpty()) {
            "$url/$path"
        } else {
            "$url/$path?" + query.joinToString("&") { (name, value) ->
                "${encode(name)}=${encode(value)}"
            }
        }

    private fun encode(value: String) = URLEncoder.encode(value, Charsets.UTF_8)

    companion object {

        /**
         * Size of a page holding every finding, far from any overflow of the pagination
         */
        private const val ALL = Int.MAX_VALUE / 2

        /**
         * Number of findings per lookup, far below the 32 767 parameters a PostgreSQL query binds
         */
        private const val CHUNK_SIZE = 5_000

        private fun humanName(name: String) = name.first() + name.drop(1).lowercase()

        /**
         * The query of the page, as `projectFindingsUri` builds it
         */
        private fun projectQuery(filter: FindingFilter, sort: FindingSort) = listOfNotNull(
            filter.severity?.let { "severity" to it.name },
            filter.state?.let { "state" to it.name },
            filter.branch?.takeIf { it.isNotBlank() }?.let { "branch" to it },
            filter.scanner?.takeIf { it.isNotBlank() }?.let { "scanner" to it },
            filter.kind?.let { "kind" to it.name },
            filter.component?.takeIf { it.isNotBlank() }?.let { "component" to it.trim() },
            filter.noComponent?.takeIf { it }?.let { "noComponent" to "true" },
            sort.takeIf { it != FindingSort.DEFAULT }?.let { "sort" to it.name },
        )

        private fun projectCriteria(filter: FindingFilter, sort: FindingSort) = listOfNotNull(
            filter.severity?.let { FindingsExportCriterion("Severity", humanName(it.name)) },
            filter.state?.let { FindingsExportCriterion("State", humanName(it.name)) },
            filter.branch?.takeIf { it.isNotBlank() }?.let { FindingsExportCriterion("Branch", it) },
            filter.scanner?.takeIf { it.isNotBlank() }?.let { FindingsExportCriterion("Scanner", it) },
            filter.kind?.let { FindingsExportCriterion("Kind", kindName(it.name)) },
            filter.component?.takeIf { it.isNotBlank() }?.let { FindingsExportCriterion("Component", it.trim()) },
            filter.noComponent?.takeIf { it }?.let { FindingsExportCriterion("Component", NO_COMPONENT) },
            sort.takeIf { it == FindingSort.EXPOSED_FOR }?.let { FindingsExportCriterion("Sorted by", "Exposed for") },
        )

        /**
         * The query of the page, as `buildFindingsUri` builds it
         */
        private fun buildQuery(filter: BuildFindingFilter) = listOfNotNull(
            filter.severity?.let { "severity" to it.name },
            filter.kind?.let { "kind" to it.name },
            filter.scanner?.takeIf { it.isNotBlank() }?.let { "scanner" to it },
            filter.validationStamp?.takeIf { it.isNotBlank() }?.let { "validationStamp" to it },
            filter.newOnly?.takeIf { it }?.let { "newOnly" to "true" },
            filter.component?.takeIf { it.isNotBlank() }?.let { "component" to it.trim() },
            filter.noComponent?.takeIf { it }?.let { "noComponent" to "true" },
        )

        private fun buildCriteria(filter: BuildFindingFilter) = listOfNotNull(
            filter.severity?.let { FindingsExportCriterion("Severity", humanName(it.name)) },
            filter.kind?.let { FindingsExportCriterion("Kind", kindName(it.name)) },
            filter.scanner?.takeIf { it.isNotBlank() }?.let { FindingsExportCriterion("Scanner", it) },
            filter.validationStamp?.takeIf { it.isNotBlank() }?.let { FindingsExportCriterion("Stamp", it) },
            filter.newOnly?.takeIf { it }?.let { FindingsExportCriterion("New only", "Yes") },
            filter.component?.takeIf { it.isNotBlank() }?.let { FindingsExportCriterion("Component", it.trim()) },
            filter.noComponent?.takeIf { it }?.let { FindingsExportCriterion("Component", NO_COMPONENT) },
        )

        /**
         * The value of the criterion on the components asking for none, as the page names it
         */
        private const val NO_COMPONENT = "No component"

        private fun kindName(name: String) = if (name == "DAST") name else humanName(name)
    }
}
