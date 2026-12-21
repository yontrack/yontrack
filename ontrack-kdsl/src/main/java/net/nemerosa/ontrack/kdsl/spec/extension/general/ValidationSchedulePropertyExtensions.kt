package net.nemerosa.ontrack.kdsl.spec.extension.general

import net.nemerosa.ontrack.json.parse
import net.nemerosa.ontrack.kdsl.spec.ValidationStamp
import net.nemerosa.ontrack.kdsl.spec.deleteProperty
import net.nemerosa.ontrack.kdsl.spec.getProperty
import net.nemerosa.ontrack.kdsl.spec.setProperty

const val VALIDATION_SCHEDULE_PROPERTY = "net.nemerosa.ontrack.extension.general.ValidationSchedulePropertyType"

/**
 * Schedule of the runs of a validation stamp (#2278), `null` when it has none.
 */
var ValidationStamp.validationSchedule: ValidationScheduleProperty?
    get() = getProperty(VALIDATION_SCHEDULE_PROPERTY)?.parse()
    set(value) {
        if (value != null) {
            setProperty(VALIDATION_SCHEDULE_PROPERTY, value)
        } else {
            deleteProperty(VALIDATION_SCHEDULE_PROPERTY)
        }
    }

/**
 * @property cron Cron expression: 5 fields, 6 fields (seconds first) or a macro such as `@daily`
 * @property timeZone Time zone of the cron, UTC when `null`
 */
data class ValidationScheduleProperty(
    val cron: String,
    val timeZone: String? = null,
)
