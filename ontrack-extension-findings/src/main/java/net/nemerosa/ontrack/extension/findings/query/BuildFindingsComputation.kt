package net.nemerosa.ontrack.extension.findings.query

import net.nemerosa.ontrack.extension.findings.model.Finding
import net.nemerosa.ontrack.extension.findings.model.FindingKind
import net.nemerosa.ontrack.extension.findings.model.FindingObservation

/**
 * Consolidating the findings of a build from the latest run of each of its `security-findings`
 * stamps: one row per finding, whatever the number of stamps which reported it.
 *
 * Pure: everything is loaded beforehand, in bulk.
 */
object BuildFindingsComputation {

    /**
     * Latest run of one stamp on the build.
     *
     * @property validationStampId ID of the stamp
     * @property validationStampName Name of the stamp, to order the observations of a row
     * @property kind Kind of the scan, as its findings data says, `null` when it does not say it
     * @property observations Observations made by this run
     * @property previouslyReported IDs of the findings reported by the latest scan of this stamp on
     * the previous build of the branch having a scan of it, `null` when there is no such build
     * @property previousBuildId ID of this previous build, `null` when there is none
     */
    data class Scan(
        val validationStampId: Int,
        val validationStampName: String,
        val kind: FindingKind?,
        val observations: List<FindingObservation>,
        val previouslyReported: Set<Int>?,
        val previousBuildId: Int?,
    )

    /**
     * One consolidated finding of the build.
     *
     * @property finding Finding
     * @property observations Its observations, one per reporting stamp, ordered by stamp name
     * @property highest The observation having the highest severity, the first by stamp name in
     * case of a tie: it gives the severity, the versions and the acceptance of the row
     * @property new Whether, for every stamp reporting it, the previous run of this stamp did not
     * report it — a stamp without any previous run making it new
     * @property kinds Kinds of the scans reporting it in the build — the kind of the finding for a
     * scan which does not say its kind. Not the kind of the finding alone, which is the one of the
     * latest scan reporting it in the project, whatever its build.
     */
    data class Row(
        val finding: Finding,
        val observations: List<FindingObservation>,
        val highest: FindingObservation,
        val new: Boolean,
        val kinds: Set<FindingKind>,
    )

    /**
     * Fixed order of the rows: the highest severity first, then new before not new, then by
     * external ID, then by location and scanner for the rows sharing an external ID.
     */
    val rowOrder: Comparator<Row> =
        compareBy<Row> { it.highest.severity.ordinal }
            .thenBy { if (it.new) 0 else 1 }
            .thenBy { it.finding.externalId }
            .thenBy { it.finding.location }
            .thenBy { it.finding.scanner }

    /**
     * Consolidates the scans of a build.
     *
     * @param scans Latest run of each `security-findings` stamp of the build
     * @param findings Findings reported by these runs, by ID. An observation whose finding is not
     * there is ignored.
     * @return Rows, in the [fixed order][rowOrder]
     */
    fun consolidate(scans: List<Scan>, findings: Map<Int, Finding>): List<Row> {
        val sortedScans = scans.sortedWith(compareBy<Scan> { it.validationStampName }.thenBy { it.validationStampId })
        val byFinding = mutableMapOf<Int, MutableList<Pair<Scan, FindingObservation>>>()
        sortedScans.forEach { scan ->
            scan.observations.forEach { observation ->
                byFinding.getOrPut(observation.findingId) { mutableListOf() } += scan to observation
            }
        }
        return byFinding.mapNotNull { (findingId, sightings) ->
            val finding = findings[findingId] ?: return@mapNotNull null
            val observations = sightings.map { it.second }
            Row(
                finding = finding,
                observations = observations,
                // minBy keeps the first of equal ones: the first by stamp name
                highest = observations.minBy { it.severity.ordinal },
                new = sightings.all { (scan, _) ->
                    scan.previouslyReported == null || findingId !in scan.previouslyReported
                },
                kinds = sightings.map { (scan, _) -> scan.kind ?: finding.kind }.toSet(),
            )
        }.sortedWith(rowOrder)
    }

    /**
     * The build the scans of a build compared with, when they all compared with the same one.
     *
     * @return ID of this build, `null` when a scan has no previous build, or when they compared
     * with different builds
     */
    fun previousBuildId(scans: List<Scan>): Int? =
        scans.map { it.previousBuildId }.distinct().singleOrNull()
}
