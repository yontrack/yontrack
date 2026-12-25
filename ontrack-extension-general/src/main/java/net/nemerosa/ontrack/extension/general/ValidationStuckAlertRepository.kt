package net.nemerosa.ontrack.extension.general

import java.time.LocalDateTime

/**
 * Records of the alerts on stuck validations (#2293), and the branches to scan for them.
 */
interface ValidationStuckAlertRepository {

    /**
     * IDs of the enabled branches, of enabled projects, having a build created, a validation run reported
     * or a validation started (#2291) since a given time.
     */
    fun getActiveBranchIds(since: LocalDateTime): List<Int>

    /**
     * Records of a set of builds, indexed by build ID and validation stamp ID.
     */
    fun getAlerts(buildIds: Collection<Int>): Map<Pair<Int, Int>, ValidationStuckAlert>

    /**
     * Creates or replaces the record of a build and a validation stamp.
     */
    fun saveAlert(alert: ValidationStuckAlert)
}
