package net.nemerosa.ontrack.extension.findings.report

/**
 * The component of a scan: the part of the project a scan covered, as named by the scanning job.
 *
 * A free string, case kept. It is normalised here, and only here, whatever the channel it comes
 * from — the argument of the mutation, the neutral format, a SARIF run property.
 */
object FindingComponents {

    /**
     * Maximum length of a component, the size of `FINDING_OBSERVATIONS.COMPONENT`
     */
    const val MAX_LENGTH = 100

    /**
     * Normalises a component: trimmed, blank meaning untagged.
     *
     * @param component Component as given
     * @param format Format of the report, for the error
     * @return The trimmed component, `null` when blank or absent
     * @throws FindingsReportFormatException When the component is longer than [MAX_LENGTH]
     */
    fun normalise(component: String?, format: String): String? {
        val value = component?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (value.length > MAX_LENGTH) {
            throw FindingsReportFormatException(
                format,
                listOf("`component`: must not be longer than $MAX_LENGTH characters")
            )
        }
        return value
    }
}
