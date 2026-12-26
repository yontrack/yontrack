package net.nemerosa.ontrack.extension.findings.export

import net.nemerosa.ontrack.extension.findings.export.FindingsExportWriter.Companion.isoUtc
import net.nemerosa.ontrack.extension.findings.model.FindingSeverity
import net.nemerosa.ontrack.extension.findings.model.FindingState
import net.nemerosa.ontrack.json.ObjectMapperFactory
import org.springframework.stereotype.Component
import tools.jackson.databind.node.ObjectNode
import java.io.FilterOutputStream
import java.io.OutputStream
import java.net.URI
import java.security.MessageDigest

/**
 * Export of findings as SARIF 2.1.0.
 *
 * - one run per scanner, in the order the scanners first appear among the rows, with an
 *   `automationDetails.id` unique per scope and scanner, so that GitHub code scanning takes each
 *   run as a category of its own;
 * - one rule per external ID, with the title, the link and the highest security severity;
 * - the message of a result is built from the stored fields: Yontrack never stores the message of
 *   a scanner, which can hold a secret;
 * - the severity is both a `level` and a `security-severity`: the score of the scanner when it gave
 *   one matching the severity, the representative score of the severity otherwise;
 * - a purl is the physical location and the logical one, a path the physical one only, an empty
 *   location none; never a region, none is stored;
 * - an acceptance which holds is an accepted external suppression;
 * - for a build, a new finding is `new`, the others `unchanged`; for a project, a resolved finding
 *   is `absent`.
 *
 * The Yontrack data of a run and of a result is in their `properties.yontrack`. The components of
 * the scans which observed a finding are in `result.properties.yontrack.components`, for
 * information, only when there is one at least — never at the level of the run, an export spanning
 * many scans: it is not the `run.properties.yontrack.component` the parser reads.
 */
@Component
class FindingsSarifWriter : FindingsExportWriter {

    override val format = FindingsExportFormat.SARIF

    private val mapper = ObjectMapperFactory.create()

    override fun write(export: FindingsExport, output: OutputStream) {
        val root = mapper.createObjectNode()
        root.put("\$schema", SCHEMA)
        root.put("version", VERSION)
        val runs = root.putArray("runs")
        val byScanner = export.rows.groupBy { it.finding.scanner }
        if (byScanner.isEmpty()) {
            // No finding: one run without results still says what was exported
            runs.add(run(export, EMPTY_TOOL, emptyList()))
        } else {
            byScanner.forEach { (scanner, rows) ->
                runs.add(run(export, scanner, rows))
            }
        }
        // Jackson closes its target: the stream of the response is not its to close
        mapper.writerWithDefaultPrettyPrinter().writeValue(NonClosingOutputStream(output), root)
        output.flush()
    }

    private fun run(export: FindingsExport, scanner: String, rows: List<FindingsExportRow>): ObjectNode {
        val run = mapper.createObjectNode()
        // Tool & rules
        val driver = run.putObject("tool").putObject("driver")
        driver.put("name", scanner)
        val rulesByExternalId = rows.groupBy { it.finding.externalId }
        val ruleIndexes = rulesByExternalId.keys.withIndex().associate { (index, id) -> id to index }
        val rules = driver.putArray("rules")
        rulesByExternalId.forEach { (externalId, ruleRows) ->
            rules.add(rule(externalId, ruleRows))
        }
        // Category
        run.putObject("automationDetails").put("id", automationId(export.scope, scanner))
        // Scope
        run.putObject("properties").set("yontrack", scope(export))
        // Results
        val results = run.putArray("results")
        rows.forEach { row ->
            results.add(result(row, ruleIndexes.getValue(row.finding.externalId)))
        }
        return run
    }

    private fun rule(externalId: String, rows: List<FindingsExportRow>): ObjectNode {
        val first = rows.first()
        val rule = mapper.createObjectNode()
        rule.put("id", externalId)
        rule.putObject("shortDescription").put("text", first.finding.title.ifBlank { externalId })
        rows.firstNotNullOfOrNull { httpUri(it.finding.url) }?.let { rule.put("helpUri", it) }
        val properties = rule.putObject("properties")
        properties.putArray("tags").add("security")
        rows.minBy { it.severity.ordinal }.let { securitySeverity(it) }?.let {
            properties.put(SECURITY_SEVERITY, it)
        }
        return rule
    }

    private fun result(row: FindingsExportRow, ruleIndex: Int): ObjectNode {
        val finding = row.finding
        val result = mapper.createObjectNode()
        result.put("ruleId", finding.externalId)
        result.put("ruleIndex", ruleIndex)
        result.put("level", level(row.severity))
        result.putObject("message").put("text", message(row))
        // Location
        val uri = finding.location.takeIf { it.isNotBlank() }?.let { uriReference(it) }
        if (uri != null) {
            val location = result.putArray("locations").addObject()
            location.putObject("physicalLocation").putObject("artifactLocation").put("uri", uri)
            if (finding.location.startsWith(PURL_PREFIX)) {
                location.putArray("logicalLocations").addObject()
                    .put("fullyQualifiedName", finding.location)
                    .put("kind", "package")
            }
        }
        // Identity
        result.putObject("partialFingerprints").put(FINGERPRINT, fingerprint(row))
        // State: on the branch when there is one, in the project otherwise
        val baselineState = when {
            row.new == true -> "new"
            row.new == false -> "unchanged"
            row.effectiveState == FindingState.RESOLVED -> "absent"
            else -> null
        }
        baselineState?.let { result.put("baselineState", it) }
        // Suppressed only when accepted, not when an acceptance holds on another branch only
        val acceptance = row.acceptance
        if (acceptance != null && row.acceptanceEffective && row.effectiveState == FindingState.ACCEPTED) {
            val suppression = result.putArray("suppressions").addObject()
            suppression.put("kind", "external")
            suppression.put("status", "accepted")
            acceptance.statement?.takeIf { it.isNotBlank() }?.let { suppression.put("justification", it) }
            val properties = suppression.putObject("properties")
            acceptance.expiresAt?.let { properties.put("expiresAt", it.toString()) }
            acceptance.source?.let { properties.put("source", it) }
        }
        // Properties
        val properties = result.putObject("properties")
        securitySeverity(row)?.let { properties.put(SECURITY_SEVERITY, it) }
        val yontrack = properties.putObject("yontrack")
        yontrack.put("findingUri", row.findingUri)
        yontrack.put("kind", finding.kind.name)
        if (finding.location.isNotBlank() && uri != finding.location) {
            yontrack.put("location", finding.location)
        }
        row.state?.let { yontrack.put("state", it.name) }
        row.stateOnBranch?.let { yontrack.put("stateOnBranch", it.name) }
        row.new?.let { yontrack.put("new", it) }
        row.installedVersion?.let { yontrack.put("installedVersion", it) }
        row.fixedVersion?.let { yontrack.put("fixedVersion", it) }
        row.rawSeverity?.let { yontrack.put("rawSeverity", it) }
        if (row.stamps.isNotEmpty()) {
            val stamps = yontrack.putArray("stamps")
            row.stamps.forEach { stamps.add(it) }
        }
        if (row.components.isNotEmpty()) {
            val components = yontrack.putArray("components")
            row.components.forEach { components.add(it) }
        }
        if (row.exposedOn.isNotEmpty()) {
            val exposedOn = yontrack.putArray("exposedOn")
            row.exposedOn.forEach { exposedOn.add(it) }
        }
        return result
    }

    private fun scope(export: FindingsExport): ObjectNode {
        val scope = mapper.createObjectNode()
        scope.put("project", export.scope.project)
        when (val s = export.scope) {
            is FindingsExportScope.OfBuild -> {
                scope.put("branch", s.branch)
                scope.put("build", s.build)
            }

            is FindingsExportScope.OfProject -> {}
        }
        scope.put("pageUri", export.pageUri)
        val filters = scope.putObject("filters")
        export.filters.forEach { filters.put(it.name, it.value) }
        scope.put("generatedAt", isoUtc(export.generatedAt))
        export.generatedBy?.let { scope.put("generatedBy", it) }
        scope.put("yontrackVersion", export.yontrackVersion)
        scope.put("total", export.total)
        scope.put("maxRows", export.maxRows)
        scope.put("truncated", export.truncated)
        return scope
    }

    private class NonClosingOutputStream(output: OutputStream) : FilterOutputStream(output) {
        override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
        override fun close() = flush()
    }

    companion object {
        private const val SCHEMA = "https://json.schemastore.org/sarif-2.1.0.json"
        private const val VERSION = "2.1.0"
        private const val SECURITY_SEVERITY = "security-severity"
        private const val RAW_SECURITY_SEVERITY = "$SECURITY_SEVERITY="
        private const val PURL_PREFIX = "pkg:"

        /**
         * Tool of the run of an export without any finding
         */
        private const val EMPTY_TOOL = "yontrack"

        /**
         * Key of the fingerprint of a finding, versioned so that its computation can change
         */
        const val FINGERPRINT = "yontrackFinding/v1"

        /**
         * Category of a run, unique per scope and scanner: everything up to its last `/`.
         */
        fun automationId(scope: FindingsExportScope, scanner: String): String =
            when (scope) {
                is FindingsExportScope.OfProject -> listOf("yontrack", scope.project, scanner)
                is FindingsExportScope.OfBuild -> listOf("yontrack", scope.project, scope.branch, scope.build, scanner)
            }.joinToString("/", postfix = "/")

        private fun level(severity: FindingSeverity): String = when (severity) {
            FindingSeverity.CRITICAL, FindingSeverity.HIGH -> "error"
            FindingSeverity.MEDIUM -> "warning"
            FindingSeverity.LOW -> "note"
            FindingSeverity.UNKNOWN -> "none"
        }

        /**
         * Representative score of a severity, the ones of Trivy, `null` for an unknown one.
         */
        private fun representativeScore(severity: FindingSeverity): String? = when (severity) {
            FindingSeverity.CRITICAL -> "9.5"
            FindingSeverity.HIGH -> "8.0"
            FindingSeverity.MEDIUM -> "5.5"
            FindingSeverity.LOW -> "2.0"
            FindingSeverity.UNKNOWN -> null
        }

        /**
         * Severity of a score, with the thresholds of GitHub code scanning, as the SARIF parser reads it.
         */
        private fun severityOfScore(score: Double): FindingSeverity = when {
            score >= 9.0 -> FindingSeverity.CRITICAL
            score >= 7.0 -> FindingSeverity.HIGH
            score >= 4.0 -> FindingSeverity.MEDIUM
            else -> FindingSeverity.LOW
        }

        private fun securitySeverity(row: FindingsExportRow): String? {
            val raw = row.rawSeverity
                ?.takeIf { it.startsWith(RAW_SECURITY_SEVERITY) }
                ?.removePrefix(RAW_SECURITY_SEVERITY)
                ?.trim()
            val score = raw?.toDoubleOrNull()
            return if (score != null && score > 0 && severityOfScore(score) == row.severity) {
                raw
            } else {
                representativeScore(row.severity)
            }
        }

        private fun message(row: FindingsExportRow): String = buildString {
            append(row.finding.title.ifBlank { row.finding.externalId })
            if (row.finding.location.isNotBlank()) {
                append(" in ").append(row.finding.location)
            }
            val versions = listOfNotNull(
                row.installedVersion?.takeIf { it.isNotBlank() }?.let { "installed $it" },
                row.fixedVersion?.takeIf { it.isNotBlank() }?.let { "fixed $it" },
            )
            if (versions.isNotEmpty()) {
                append(" (").append(versions.joinToString(", ")).append(")")
            }
        }

        private fun fingerprint(row: FindingsExportRow): String {
            val key = listOf(row.finding.scanner, row.finding.externalId, row.finding.location).joinToString("\u0000")
            return MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }

        /**
         * The URI if it is an absolute `http` or `https` one, `null` otherwise.
         */
        fun httpUri(value: String?): String? =
            value?.trim()?.takeIf { it.isNotEmpty() }?.let {
                try {
                    val uri = URI(it)
                    // `URI` has no host for an authority it does not take as a server one, with an `_`
                    if (uri.isAbsolute && uri.scheme.lowercase() in setOf("http", "https") && !uri.rawAuthority.isNullOrBlank()) it else null
                } catch (_: Exception) {
                    null
                }
            }

        /**
         * A location as a URI reference, as SARIF wants `artifactLocation.uri`: as it is when it is
         * one, its characters which cannot be in a URI percent-encoded otherwise — `null` when even
         * that is no URI reference.
         */
        fun uriReference(location: String): String? =
            try {
                URI(location)
                location
            } catch (_: Exception) {
                try {
                    URI(null, null, location, null).rawPath?.takeIf { it.isNotEmpty() }
                        ?.also { URI(it) }
                } catch (_: Exception) {
                    null
                }
            }
    }
}
