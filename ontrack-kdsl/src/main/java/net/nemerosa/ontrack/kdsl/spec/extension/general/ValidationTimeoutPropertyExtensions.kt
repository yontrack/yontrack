package net.nemerosa.ontrack.kdsl.spec.extension.general

import net.nemerosa.ontrack.json.parse
import net.nemerosa.ontrack.kdsl.spec.ValidationStamp
import net.nemerosa.ontrack.kdsl.spec.deleteProperty
import net.nemerosa.ontrack.kdsl.spec.getProperty
import net.nemerosa.ontrack.kdsl.spec.setProperty

const val VALIDATION_TIMEOUT_PROPERTY = "net.nemerosa.ontrack.extension.general.ValidationTimeoutPropertyType"

/**
 * Explicit timeout of a validation stamp (#2292), `null` when it has none.
 */
var ValidationStamp.validationTimeout: ValidationTimeoutProperty?
    get() = getProperty(VALIDATION_TIMEOUT_PROPERTY)?.parse()
    set(value) {
        if (value != null) {
            setProperty(VALIDATION_TIMEOUT_PROPERTY, value)
        } else {
            deleteProperty(VALIDATION_TIMEOUT_PROPERTY)
        }
    }

/**
 * @property minutes Timeout in minutes, at least 1
 */
data class ValidationTimeoutProperty(
    val minutes: Int,
)
