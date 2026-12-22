package net.nemerosa.ontrack.model.support

import net.nemerosa.ontrack.job.JobRegistration

/**
 * Interface implemented by services which need to register jobs at startup.
 */
interface JobProvider {

    /**
     * Gets the list of jobs to register at startup
     */
    val startingJobs: Collection<JobRegistration>

}
