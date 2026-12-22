package net.nemerosa.ontrack.job

open class NOPJobListener : JobListener {

    override fun onJobStart(key: JobKey) {
    }

    override fun onJobEnd(key: JobKey, milliseconds: Long) {
    }

    override fun onJobError(key: JobStatus, ex: Exception) {
    }

    override fun onJobComplete(key: JobKey) {
    }

    override fun onJobProgress(key: JobKey, progress: JobRunProgress) {
    }

    companion object {
        val INSTANCE: JobListener = NOPJobListener()
    }
}
