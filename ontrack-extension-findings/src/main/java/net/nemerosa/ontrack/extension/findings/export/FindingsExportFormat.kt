package net.nemerosa.ontrack.extension.findings.export

import net.nemerosa.ontrack.model.exceptions.InputException

/**
 * Format of an export of findings.
 *
 * @property id ID of the format, in the `format` parameter of the export
 * @property extension Extension of the file
 * @property contentType Content type of the file
 */
enum class FindingsExportFormat(
    val id: String,
    val extension: String,
    val contentType: String,
) {

    /**
     * SARIF 2.1.0, one run per scanner
     */
    SARIF("sarif", "sarif", "application/sarif+json"),

    /**
     * A self-contained HTML report, built to print
     */
    HTML("html", "html", "text/html; charset=utf-8"),

    /**
     * RFC 4180 CSV, one row per finding
     */
    CSV("csv", "csv", "text/csv; charset=utf-8");

    companion object {
        /**
         * Format from its ID, ignoring case.
         */
        fun parse(value: String): FindingsExportFormat =
            entries.firstOrNull { it.id.equals(value.trim(), ignoreCase = true) }
                ?: throw FindingsExportFormatException(value)
    }
}

/**
 * Unknown format of an export of findings.
 */
class FindingsExportFormatException(value: String) : InputException(
    "Unknown format of an export of findings: `$value`. Expected one of: ${FindingsExportFormat.entries.joinToString { it.id }}."
)
