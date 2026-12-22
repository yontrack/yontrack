package net.nemerosa.ontrack.job

import java.time.Duration

interface Job {

    /**
     * Key of the job
     */
    val key: JobKey

    /**
     * Task to be run by the job
     */
    val task: JobRun

    /**
     * Gets a description for the job
     */
    val description: String

    /**
     * Is the job disabled for the next run?
     */
    val isDisabled: Boolean

    /**
     * Optional timeout for running this job.
     *
     * If null (the default), no timeout is defined by the job but general settings may apply.
     */
    val timeout: Duration?
        get() = null

    /**
     * This method is called to see if the job is still valid. It is called prior any execution
     * and when collecting the job status. By default, returns `true`.
     *
     * For example, jobs which depend on properties or configurations, can just test the existence of the property
     * or configuration.
     */
    val isValid: Boolean
        get() = true

}
