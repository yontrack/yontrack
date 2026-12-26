package net.nemerosa.ontrack.extension.findings.export

import java.io.OutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Writing an export of findings in one format.
 */
interface FindingsExportWriter {

    /**
     * Format written
     */
    val format: FindingsExportFormat

    /**
     * Writes the export. The stream is flushed, not closed.
     */
    fun write(export: FindingsExport, output: OutputStream)

    companion object {
        private val ISO_UTC = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")

        /**
         * A time of Yontrack, which is UTC, as ISO-8601 to the second, with its `Z`.
         */
        fun isoUtc(time: LocalDateTime): String = time.format(ISO_UTC)
    }
}
