package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.common.Time
import net.nemerosa.ontrack.model.structure.Branch
import java.time.LocalDateTime

/**
 * Alerts on stuck validations (#2293): posts a [validation stuck][ValidationStuckEvents.VALIDATION_STUCK]
 * event for each newly stuck validation of the active branches.
 */
interface ValidationStuckAlertService {

    /**
     * Scans the active branches, unless the alerts are disabled by the settings.
     */
    fun scan(): ValidationStuckAlertScan

    /**
     * Scans one branch.
     */
    fun scanBranch(branch: Branch, now: LocalDateTime = Time.now()): ValidationStuckAlertScan
}

/**
 * Result of a scan of the stuck validations.
 *
 * @property branches Number of scanned branches
 * @property notified Number of posted events
 * @property recorded Number of stuck validations recorded without an event, stuck for too long
 */
data class ValidationStuckAlertScan(
    val branches: Int,
    val notified: Int,
    val recorded: Int,
) {
    operator fun plus(other: ValidationStuckAlertScan) = ValidationStuckAlertScan(
        branches = branches + other.branches,
        notified = notified + other.notified,
        recorded = recorded + other.recorded,
    )

    companion object {
        val NONE = ValidationStuckAlertScan(0, 0, 0)
    }
}
