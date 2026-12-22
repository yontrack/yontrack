package net.nemerosa.ontrack.service.job

import net.nemerosa.ontrack.job.*
import net.nemerosa.ontrack.model.support.JobProvider
import net.nemerosa.ontrack.model.support.OntrackConfigProperties
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * Probe jobs, for the acceptance tests of the jobs across several replicas (#2077): a periodic one,
 * every `ontrack.config.jobs.testing.period`, and a manual one, which do nothing but being run,
 * which their history records; and a slow manual one, which runs until it is stopped - at most
 * [SLOW_DURATION] - for the tests of the status of a running job (#2079).
 *
 * Only given when `ontrack.config.jobs.testing.enabled` is set: never in production.
 */
@Component
class TestingJobs(
    private val ontrackConfigProperties: OntrackConfigProperties,
) : JobProvider {

    override val startingJobs: Collection<JobRegistration> get() {
        val testing = ontrackConfigProperties.jobs.testing
        return if (testing.enabled) {
            listOf(
                JobRegistration(
                    ProbeJob(PERIODIC),
                    Schedule(0, testing.period.toMillis(), TimeUnit.MILLISECONDS),
                ),
                JobRegistration(ProbeJob(MANUAL), Schedule.NONE),
                JobRegistration(SlowProbeJob(), Schedule.NONE),
            )
        } else {
            emptyList()
        }
    }

    private class ProbeJob(private val id: String) : Job {
        override val key: JobKey get() = probeJobType.getKey(id)
        override val task get() = JobRun { listener -> listener.message("Probe job $id") }
        override val description: String get() = "Probe job: $id"
        override val isDisabled: Boolean get() = false
    }

    private class SlowProbeJob : Job {
        override val key: JobKey get() = probeJobType.getKey(SLOW)
        override val task get() = JobRun { listener ->
            listener.message("Probe job $SLOW: running until stopped")
            // Interrupted by a stop
            Thread.sleep(SLOW_DURATION.toMillis())
        }

        override val description: String get() = "Probe job: $SLOW"
        override val isDisabled: Boolean get() = false
    }

    companion object {
        val probeJobType: JobType = JobCategory.of("testing").withName("Testing").getType("probe").withName("Probe")
        const val PERIODIC = "periodic"
        const val MANUAL = "manual"
        const val SLOW = "slow"

        /**
         * Longest run of the slow probe job, if not stopped
         */
        val SLOW_DURATION: Duration = Duration.ofMinutes(10)
    }
}
