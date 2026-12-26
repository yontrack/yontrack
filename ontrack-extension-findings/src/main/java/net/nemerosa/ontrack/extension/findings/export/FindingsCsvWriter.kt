package net.nemerosa.ontrack.extension.findings.export

import com.opencsv.CSVWriter
import net.nemerosa.ontrack.extension.findings.export.FindingsExportWriter.Companion.isoUtc
import org.springframework.stereotype.Component
import java.io.OutputStream
import java.io.OutputStreamWriter

/**
 * Export of findings as CSV: RFC 4180, UTF-8, one row per finding, ISO-8601 times in UTC, lists
 * joined by `;` — the components by `; `. A build export has the columns of a project export, plus the ones of the build.
 *
 * A cell starting like a spreadsheet formula is prefixed by a `'`: the data comes from scanners,
 * and the file is meant to be opened in a spreadsheet.
 */
@Component
class FindingsCsvWriter : FindingsExportWriter {

    override val format = FindingsExportFormat.CSV

    override fun write(export: FindingsExport, output: OutputStream) {
        val build = export.scope as? FindingsExportScope.OfBuild
        val columns = if (build != null) buildColumns else projectColumns
        val writer = OutputStreamWriter(output, Charsets.UTF_8)
        val csv = CSVWriter(
            writer,
            CSVWriter.DEFAULT_SEPARATOR,
            CSVWriter.DEFAULT_QUOTE_CHARACTER,
            CSVWriter.DEFAULT_ESCAPE_CHARACTER,
            CSVWriter.RFC4180_LINE_END,
        )
        csv.writeNext(columns.map { it.name }.toTypedArray(), false)
        export.rows.forEach { row ->
            csv.writeNext(columns.map { neutralise(it.value(export, row)) }.toTypedArray())
        }
        // Not closed: the stream is not the writer's to close
        csv.flush()
        writer.flush()
    }

    private class Column(
        val name: String,
        val value: (FindingsExport, FindingsExportRow) -> String?,
    )

    companion object {

        private val FORMULA_START = setOf('=', '+', '-', '@', '\t', '\r')

        private fun neutralise(value: String?): String =
            when {
                value.isNullOrEmpty() -> ""
                value.first() in FORMULA_START -> "'$value"
                else -> value
            }

        private fun column(name: String, value: (FindingsExportRow) -> String?) =
            Column(name) { _, row -> value(row) }

        private val project = Column("project") { export, _ -> export.scope.project }

        private val findingColumns = listOf(
            column("scanner") { it.finding.scanner },
            column("externalId") { it.finding.externalId },
            column("title") { it.finding.title },
            column("url") { it.finding.url },
            column("severity") { it.severity.name },
            column("kind") { it.finding.kind.name },
            column("location") { it.finding.location },
            column("components") { it.components.joinToString("; ") },
        )

        private val stateColumns = listOf(
            column("state") { it.state?.name },
            column("exposedOn") { it.exposedOn.joinToString(";") },
            column("firstSeen") { isoUtc(it.finding.firstSeen) },
            column("lastSeen") { isoUtc(it.finding.lastSeen) },
            column("acceptanceStatement") { it.acceptance?.statement },
            column("acceptanceExpiresAt") { it.acceptance?.expiresAt?.toString() },
            column("acceptanceSource") { it.acceptance?.source },
            column("findingUri") { it.findingUri },
        )

        private val projectColumns = listOf(project) + findingColumns + stateColumns

        private val buildColumns = listOf(
            project,
            Column("branch") { export, _ -> (export.scope as FindingsExportScope.OfBuild).branch },
            Column("build") { export, _ -> (export.scope as FindingsExportScope.OfBuild).build },
        ) + findingColumns + listOf(
            column("installedVersion") { it.installedVersion },
            column("fixedVersion") { it.fixedVersion },
            column("new") { it.new?.toString() },
            column("stamps") { it.stamps.joinToString(";") },
            column("stateOnBranch") { it.stateOnBranch?.name },
        ) + stateColumns
    }
}
