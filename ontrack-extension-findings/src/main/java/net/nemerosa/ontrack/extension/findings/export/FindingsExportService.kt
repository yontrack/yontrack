package net.nemerosa.ontrack.extension.findings.export

import net.nemerosa.ontrack.extension.findings.query.BuildFindingFilter
import net.nemerosa.ontrack.extension.findings.query.FindingFilter
import net.nemerosa.ontrack.extension.findings.query.FindingSort
import net.nemerosa.ontrack.model.structure.Build
import net.nemerosa.ontrack.model.structure.Project

/**
 * Export of the findings matching the filter of a findings page: the same findings, in the same
 * order, as the page lists them, at most [maxRows] of them.
 *
 * Requires the view of the findings of the project
 * ([ProjectFindingsView][net.nemerosa.ontrack.extension.findings.security.ProjectFindingsView]):
 * without it, an export is denied, rather than empty.
 */
interface FindingsExportService {

    /**
     * Maximum number of rows of an export
     */
    val maxRows: Int

    /**
     * Export of the findings of a project, as `Project.findings(filter, sort)` lists them.
     */
    fun exportProject(project: Project, filter: FindingFilter, sort: FindingSort): FindingsExport

    /**
     * Export of the consolidated findings of a build, as `Build.findings(filter)` lists them. A build
     * without any scan has an empty export.
     */
    fun exportBuild(build: Build, filter: BuildFindingFilter): FindingsExport
}
