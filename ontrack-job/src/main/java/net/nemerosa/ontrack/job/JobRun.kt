package net.nemerosa.ontrack.job

fun interface JobRun {

    fun run(runListener: JobRunListener)

}
