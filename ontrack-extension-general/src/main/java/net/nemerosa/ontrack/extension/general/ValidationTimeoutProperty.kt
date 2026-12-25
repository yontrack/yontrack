package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.common.parseDuration
import net.nemerosa.ontrack.common.api.APIDescription
import net.nemerosa.ontrack.model.annotations.APILabel
import net.nemerosa.ontrack.model.exceptions.InputException
import java.time.Duration

/**
 * Explicit timeout of a validation stamp (#2292): the time after which a validation the build is expected to
 * get is stuck, replacing the limits learned from the history of the stamp.
 *
 * @property minutes Timeout in minutes, at least 1
 */
data class ValidationTimeoutProperty(
    @APIDescription("Timeout in minutes, at least 1: a validation which has not reported after it is stuck. Timed from the start when the pipeline reported one, from the creation of the build otherwise, and from the scheduled run for a stamp scheduled on the latest build. Replaces the limits learned from the history of the stamp.")
    @APILabel("Timeout (minutes)")
    val minutes: Int,
) {
    /**
     * Checks the number of minutes, and returns this property.
     */
    fun validate(): ValidationTimeoutProperty = also {
        if (minutes < 1) {
            throw ValidationTimeoutMinutesException(minutes)
        }
    }

    companion object {
        /**
         * Timeout from a duration such as `45m`, `2h`, `PT1H30M` or a number of seconds, rounded up to the
         * minute.
         *
         * @throws ValidationTimeoutDurationException When the duration cannot be parsed
         */
        fun parse(value: String): ValidationTimeoutProperty {
            val duration = parseDuration(value.trim()) ?: throw ValidationTimeoutDurationException(value)
            return of(duration)
        }

        /**
         * Timeout from a duration, rounded up to the minute, at least 1 minute.
         */
        fun of(duration: Duration): ValidationTimeoutProperty {
            val seconds = duration.toSeconds() + if (duration.toNanosPart() > 0) 1 else 0
            val minutes = ((seconds + 59) / 60).coerceAtLeast(1)
            return ValidationTimeoutProperty(minutes = minutes.toInt())
        }
    }
}

class ValidationTimeoutMinutesException(minutes: Int) : InputException(
    "$minutes is not a valid timeout for a validation stamp. Use at least 1 minute."
)

class ValidationTimeoutDurationException(value: String) : InputException(
    "\"$value\" is not a valid timeout for a validation stamp. Use a duration such as 45m, 2h or PT1H30M, or a number of seconds."
)
