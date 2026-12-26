package net.nemerosa.ontrack.kdsl.spec.extension.findings

import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.FindingKind
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.FindingSeverity
import net.nemerosa.ontrack.kdsl.connector.graphql.schema.type.FindingState
import net.nemerosa.ontrack.kdsl.spec.Build
import net.nemerosa.ontrack.kdsl.spec.Project

/**
 * Format of an export of findings (#2300).
 *
 * @property id ID of the format, in the `format` parameter of the export
 */
enum class FindingsExportFormat(val id: String) {
    SARIF("sarif"),
    HTML("html"),
    CSV("csv"),
}

/**
 * Downloads the export of the findings of this project — the findings its page lists for the same
 * filter, in the same order, capped. All the criteria are optional, and apply together.
 *
 * @param format Format of the export
 * @param severity Maximum severity of the finding across its observations
 * @param state State of the finding: in the project, or on the branch when one is given
 * @param branch Name of a branch the finding has been exposed on, resolved or not
 * @param scanner Name of the scanner which reported the finding
 * @param kind Kind of scan which reported the finding
 * @param component Component of a scan which observed the finding at least once
 * @param noComponent Only the findings never observed by a scan tagged with a component
 * @param sortByExposure Sorted by how long the findings have been exposed, rather than by severity
 * @return Content of the file
 */
fun Project.findingsExport(
    format: FindingsExportFormat,
    severity: FindingSeverity? = null,
    state: FindingState? = null,
    branch: String? = null,
    scanner: String? = null,
    kind: FindingKind? = null,
    component: String? = null,
    noComponent: Boolean = false,
    sortByExposure: Boolean = false,
): ByteArray =
    connector.get(
        path = "/rest/extension/findings/project/$id/export",
        query = listOfNotNull(
            "format" to format.id,
            severity?.let { "severity" to it.rawValue },
            state?.let { "state" to it.rawValue },
            branch?.let { "branch" to it },
            scanner?.let { "scanner" to it },
            kind?.let { "kind" to it.rawValue },
            component?.let { "component" to it },
            "noComponent".takeIf { noComponent }?.let { it to "true" },
            "sort".takeIf { sortByExposure }?.let { it to "EXPOSED_FOR" },
        ).toMap(),
        headers = mapOf("Accept" to "*/*"),
    ).body.asBytes()

/**
 * Downloads the export of the consolidated findings of this build — the findings its page lists for
 * the same filter, in the same order, capped. All the criteria are optional, and apply together.
 *
 * @param format Format of the export
 * @param severity Highest severity of the finding among its observations in the build
 * @param kind Kind of scan which reported the finding
 * @param scanner Name of the scanner which reported the finding
 * @param validationStamp Name of a stamp which reported the finding in the build
 * @param newOnly Only the findings new in the build
 * @param component Component of a scan of the build which reported the finding
 * @param noComponent Only the findings no scan of the build tagged with a component reported
 * @return Content of the file
 */
fun Build.findingsExport(
    format: FindingsExportFormat,
    severity: FindingSeverity? = null,
    kind: FindingKind? = null,
    scanner: String? = null,
    validationStamp: String? = null,
    newOnly: Boolean = false,
    component: String? = null,
    noComponent: Boolean = false,
): ByteArray =
    connector.get(
        path = "/rest/extension/findings/build/$id/export",
        query = listOfNotNull(
            "format" to format.id,
            severity?.let { "severity" to it.rawValue },
            kind?.let { "kind" to it.rawValue },
            scanner?.let { "scanner" to it },
            validationStamp?.let { "validationStamp" to it },
            "newOnly".takeIf { newOnly }?.let { it to "true" },
            component?.let { "component" to it },
            "noComponent".takeIf { noComponent }?.let { it to "true" },
        ).toMap(),
        headers = mapOf("Accept" to "*/*"),
    ).body.asBytes()
