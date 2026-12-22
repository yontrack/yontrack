package net.nemerosa.ontrack.job

import net.nemerosa.ontrack.job.support.JobNotScheduledException
import java.time.Duration
import java.util.*
import java.util.concurrent.CompletableFuture

/**
 * Scheduler of the jobs, shared by all the replicas of Yontrack (#2077).
 *
 * The jobs are not scheduled one by one: every job comes from a `JobProvider` or a
 * [net.nemerosa.ontrack.job.orchestrator.JobOrchestratorSupplier], which every replica
 * evaluates, so that any replica can run any job. See [refresh].
 *
 * A job runs once per period in the cluster, on any replica. Its pause, and the pause of all the
 * jobs, are stored, and apply to every replica. Its ID is the same on every replica.
 *
 * Its status is the same on every replica (#2079): whether it is running, on which replica and
 * since when, from the runs Quartz is executing; its progress, last run and counters, written by the
 * replica running it.
 */
interface JobScheduler {

    /**
     * Reads again the jobs of the providers and the suppliers on this replica, then reconciles the
     * jobs of the cluster with them: the new jobs are created, the jobs whose schedule has changed
     * are rescheduled, and the jobs which no longer exist are removed.
     *
     * This is done at startup, then periodically: a change in what the suppliers give is picked
     * up at the next refresh, or at once by calling this method.
     */
    fun refresh()

    /**
     * Removes a job from the cluster. A run of the job on this replica is stopped.
     *
     * A job still given by a provider or a supplier comes back at the next [refresh].
     *
     * @param key Key of the job to remove
     * @return True if the job existed
     */
    fun unschedule(key: JobKey): Boolean

    /**
     * Pauses all the jobs, on every replica, until [resume].
     */
    fun pause()

    /**
     * Resumes all the jobs, but the ones paused on their own.
     */
    fun resume()

    /**
     * Pauses the execution of a job, on every replica
     *
     * @param key Key of the job to pause
     * @return `true` if the job was paused
     * @throws JobNotScheduledException If the job is not scheduled
     */
    fun pause(key: JobKey): Boolean

    /**
     * Resumes the execution of a job, on every replica
     *
     * @param key Key of the job to resume
     * @return `true` if the job was resumed
     * @throws JobNotScheduledException If the job is not scheduled
     */
    fun resume(key: JobKey): Boolean

    /**
     * Gets the status for a job, the same on every replica: whether it runs, on which replica and
     * since when ([JobStatus.isRunning], [JobStatus.runningOn], [JobStatus.runningSince]), its last
     * run and its last error.
     *
     * @param key Key of the job to get a status for
     * @return The job status or empty if not found.
     */
    fun getJobStatus(key: JobKey): Optional<JobStatus>

    /**
     * Gets all the job keys
     *
     * @return List of all job keys, never null
     */
    val allJobKeys: Collection<JobKey>

    /**
     * Gets all the job keys for a type of job
     *
     * @param type Job type
     * @return List of job keys for this type
     */
    @Suppress("unused")
    fun getJobKeysOfType(type: JobType): Collection<JobKey>

    /**
     * Gets all the job keys for a category of jobs
     *
     * @param category Job category
     * @return List of job keys for this category
     */
    fun getJobKeysOfCategory(category: JobCategory): Collection<JobKey>

    /**
     * Gets the statuses of the jobs of a category, the same on every replica, in one read: for
     * example, whether some of them are running.
     *
     * @param category Job category
     * @return Statuses of the jobs of this category (never null)
     */
    fun getJobStatusesOfCategory(category: JobCategory): Collection<JobStatus>

    /**
     * Gets the list of job statuses
     *
     * @return All job statuses (never null)
     */
    val jobStatuses: Collection<JobStatus>

    /**
     * Fires a job once, now, on any replica, without waiting for its schedule - unless it is
     * already running, on any replica.
     *
     * @param jobKey Key of the job to fire immediately
     * @return Whether the job was triggered, and if so, a future completed once the run is over. A
     * run on another replica completes it once this replica finds the fire gone.
     * @throws JobNotScheduledException If the job is not scheduled
     */
    fun launch(jobKey: JobKey): JobLaunch

    /**
     * Fires a job once, now, on any replica, without waiting for its schedule.
     *
     * @param jobKey Key of the job to fire immediately
     * @return Future completed once the run is over, or empty if the job cannot run now: invalid,
     * disabled, or already running on any replica. See [launch].
     * @throws JobNotScheduledException If the job is not scheduled
     */
    fun fireImmediately(jobKey: JobKey): Optional<CompletableFuture<*>>

    /**
     * Fires a job once, after a delay, on any replica, unless such a delayed fire of the job is
     * already pending in the cluster.
     *
     * @param jobKey Key of the job to fire
     * @param delay  Delay before the fire
     * @return Future completed once the run is over, or empty if a delayed fire of the job is
     * already pending
     * @throws JobNotScheduledException If the job is not scheduled
     */
    fun fireLater(jobKey: JobKey, delay: Duration): Optional<CompletableFuture<*>>

    /**
     * Gets the job key for a job id
     */
    fun getJobKey(id: Long): Optional<JobKey>

    /**
     * Stops the run of a job, on whichever replica it runs: a run on this replica is interrupted at
     * once, a run on another replica within a few seconds, by that replica.
     *
     * @param key Key of the job to stop
     * @return `true` if the job is running and its stop is requested,
     * `false` if the job is not running.
     * @throws JobNotScheduledException If the job is not scheduled
     */
    fun stop(key: JobKey): Boolean

    /**
     * Checks the general status of the scheduler.
     *
     * @return `true` if all the jobs are paused.
     */
    val isPaused: Boolean

    /**
     * Checks for the timeouts of the runs on this replica
     *
     * @return Number of jobs which were stopped because of a timeout
     */
    fun checkForTimeouts(): Int
}
