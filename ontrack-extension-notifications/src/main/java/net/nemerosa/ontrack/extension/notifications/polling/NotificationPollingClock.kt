package net.nemerosa.ontrack.extension.notifications.polling

import net.nemerosa.ontrack.common.Time
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.LocalDateTime

/**
 * Time, as the polling of notifications sees it.
 */
interface NotificationPollingTime {

    fun now(): LocalDateTime

    fun sleep(duration: Duration)

    companion object {
        /**
         * Actual time.
         */
        val SYSTEM = object : NotificationPollingTime {
            override fun now(): LocalDateTime = Time.now()
            override fun sleep(duration: Duration) {
                if (!duration.isNegative && !duration.isZero) {
                    Thread.sleep(duration.toMillis())
                }
            }
        }
    }
}

/**
 * Clock of the polling of notifications (#2157).
 *
 * Only the tests replace its [time], to poll without waiting: it holds no state of the application.
 */
@Component
class NotificationPollingClock : NotificationPollingTime {

    @Volatile
    var time: NotificationPollingTime = NotificationPollingTime.SYSTEM

    override fun now(): LocalDateTime = time.now()

    override fun sleep(duration: Duration) = time.sleep(duration)

    /**
     * Runs some code with another time, restoring the actual one afterwards.
     */
    fun <T> withTime(time: NotificationPollingTime, code: () -> T): T {
        val old = this.time
        this.time = time
        return try {
            code()
        } finally {
            this.time = old
        }
    }
}
