package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.common.api.APIDescription

@APIDescription("Stuck validations alerting")
data class ValidationStuckAlertSettings(
    @APIDescription("Posts a validation_stuck event, which notifications can subscribe to, when an expected validation is stuck - by the same rules as the branch page.")
    val enabled: Boolean = DEFAULT_ENABLED,
    @APIDescription("Only the branches having a build created, a validation run reported or a validation started within this number of days are scanned for stuck validations.")
    val activityDays: Int = DEFAULT_ACTIVITY_DAYS,
) {
    companion object {
        const val DEFAULT_ENABLED = true
        const val DEFAULT_ACTIVITY_DAYS = 7
    }
}
