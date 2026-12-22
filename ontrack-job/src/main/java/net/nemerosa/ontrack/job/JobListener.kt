package net.nemerosa.ontrack.job

interface JobListener {

    /**
     * This method is called whenever a job is started
     *
     * @param key Key of the job
     */
    fun onJobStart(key: JobKey)

    /**
     * This method is called whenever a job is finished with success
     *
     * @param key          Key of the job
     * @param milliseconds Execution time of the job
     */
    fun onJobEnd(key: JobKey, milliseconds: Long)

    /**
     * This method is called whenever a job is finished with an error
     *
     * @param key Key of the job
     * @param ex  Exception in the job
     */
    fun onJobError(key: JobStatus, ex: Exception)

    /**
     * This method is called whenever a job is finished, with an error or not
     *
     * @param key Key of the job
     */
    fun onJobComplete(key: JobKey)

    /**
     * This method is called whenever a job sends some progress information
     *
     * @param key      Key of the job
     * @param progress Progress indicator
     */
    fun onJobProgress(key: JobKey, progress: JobRunProgress)

}
