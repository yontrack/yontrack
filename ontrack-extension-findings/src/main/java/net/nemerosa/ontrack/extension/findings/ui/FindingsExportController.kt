package net.nemerosa.ontrack.extension.findings.ui

import net.nemerosa.ontrack.extension.findings.export.FindingsExport
import net.nemerosa.ontrack.extension.findings.export.FindingsExportFormat
import net.nemerosa.ontrack.extension.findings.export.FindingsExportScope
import net.nemerosa.ontrack.extension.findings.export.FindingsExportService
import net.nemerosa.ontrack.extension.findings.export.FindingsExportWriter
import net.nemerosa.ontrack.extension.findings.model.FindingKind
import net.nemerosa.ontrack.extension.findings.model.FindingSeverity
import net.nemerosa.ontrack.extension.findings.model.FindingState
import net.nemerosa.ontrack.extension.findings.query.BuildFindingFilter
import net.nemerosa.ontrack.extension.findings.query.FindingFilter
import net.nemerosa.ontrack.extension.findings.query.FindingSort
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.StructureService
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.io.ByteArrayOutputStream
import java.time.format.DateTimeFormatter

/**
 * Export of the findings matching the filter of a findings page, of a project or of a build, as a
 * SARIF, HTML or CSV file to download ([FindingsExportService]).
 *
 * The parameters are the ones of the query of the page. The file is always an attachment, never
 * shown inline: the HTML report holds scanner data, and is not to be rendered in the origin of
 * Yontrack.
 */
@RestController
@RequestMapping("/rest/extension/findings")
class FindingsExportController(
    private val structureService: StructureService,
    private val findingsExportService: FindingsExportService,
    writers: List<FindingsExportWriter>,
) {

    private val writers = writers.associateBy { it.format }

    /**
     * Export of the findings of a project, as `Project.findings(filter, sort)` lists them.
     *
     * @param projectId ID of the project
     * @param format `sarif`, `html` or `csv`
     */
    @GetMapping("project/{projectId}/export")
    fun exportProject(
        @PathVariable projectId: Int,
        @RequestParam format: String,
        @RequestParam(required = false) severity: FindingSeverity?,
        @RequestParam(required = false) state: FindingState?,
        @RequestParam(required = false) branch: String?,
        @RequestParam(required = false) scanner: String?,
        @RequestParam(required = false) kind: FindingKind?,
        @RequestParam(required = false) component: String? = null,
        @RequestParam(required = false) noComponent: Boolean? = null,
        @RequestParam(required = false) sort: FindingSort?,
    ): ResponseEntity<ByteArray> {
        val exportFormat = FindingsExportFormat.parse(format)
        val project = structureService.getProject(ID.of(projectId))
        val export = findingsExportService.exportProject(
            project = project,
            filter = FindingFilter(
                severity = severity,
                state = state,
                branch = branch?.takeIf { it.isNotBlank() },
                scanner = scanner?.takeIf { it.isNotBlank() },
                kind = kind,
                component = component?.takeIf { it.isNotBlank() },
                noComponent = noComponent?.takeIf { it },
            ),
            sort = sort ?: FindingSort.DEFAULT,
        )
        return send(export, exportFormat)
    }

    /**
     * Export of the consolidated findings of a build, as `Build.findings(filter)` lists them.
     *
     * @param buildId ID of the build
     * @param format `sarif`, `html` or `csv`
     */
    @GetMapping("build/{buildId}/export")
    fun exportBuild(
        @PathVariable buildId: Int,
        @RequestParam format: String,
        @RequestParam(required = false) severity: FindingSeverity?,
        @RequestParam(required = false) kind: FindingKind?,
        @RequestParam(required = false) scanner: String?,
        @RequestParam(required = false) validationStamp: String?,
        @RequestParam(required = false) newOnly: Boolean?,
        @RequestParam(required = false) component: String? = null,
        @RequestParam(required = false) noComponent: Boolean? = null,
    ): ResponseEntity<ByteArray> {
        val exportFormat = FindingsExportFormat.parse(format)
        val build = structureService.getBuild(ID.of(buildId))
        val export = findingsExportService.exportBuild(
            build = build,
            filter = BuildFindingFilter(
                severity = severity,
                kind = kind,
                scanner = scanner?.takeIf { it.isNotBlank() },
                validationStamp = validationStamp?.takeIf { it.isNotBlank() },
                newOnly = newOnly?.takeIf { it },
                component = component?.takeIf { it.isNotBlank() },
                noComponent = noComponent?.takeIf { it },
            ),
        )
        return send(export, exportFormat)
    }

    /**
     * The file, written in memory first — an export holds at most `maxRows` findings — so that an
     * error while writing it is an error response, not a truncated file.
     */
    private fun send(export: FindingsExport, format: FindingsExportFormat): ResponseEntity<ByteArray> {
        val content = ByteArrayOutputStream().also { writers.getValue(format).write(export, it) }.toByteArray()
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(format.contentType))
            .header(
                HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename(fileName(export, format)).build().toString()
            )
            .header(HEADER_NOSNIFF, "nosniff")
            .header(HEADER_TRUNCATED, export.truncated.toString())
            .body(content)
    }

    companion object {
        /**
         * Header saying whether the export is truncated, as for the export of the events
         */
        const val HEADER_TRUNCATED = "X-Yontrack-Export-Truncated"

        private const val HEADER_NOSNIFF = "X-Content-Type-Options"

        private val FILE_NAME_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

        private val UNSAFE = Regex("[^A-Za-z0-9._-]+")

        private fun safe(value: String) = value.replace(UNSAFE, "-").trim('-', '.').ifEmpty { "_" }

        /**
         * `findings-<project>[-<branch>-<build>]-<yyyyMMdd-HHmmss>.<ext>`, every part sanitised.
         */
        fun fileName(export: FindingsExport, format: FindingsExportFormat): String {
            val parts = when (val scope = export.scope) {
                is FindingsExportScope.OfProject -> listOf(scope.project)
                is FindingsExportScope.OfBuild -> listOf(scope.project, scope.branch, scope.build)
            }
            return (listOf("findings") + parts.map { safe(it) } + export.generatedAt.format(FILE_NAME_TIME))
                .joinToString("-") + ".${format.extension}"
        }
    }
}
