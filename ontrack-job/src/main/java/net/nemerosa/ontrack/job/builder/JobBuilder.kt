package net.nemerosa.ontrack.job.builder

import net.nemerosa.ontrack.job.Job
import net.nemerosa.ontrack.job.JobKey
import net.nemerosa.ontrack.job.JobRun
import net.nemerosa.ontrack.job.JobType

class JobBuilder(
    private val key: JobKey,
) {

    private var description: String = ""
    private var task: Runnable = Runnable { }
    private var disabled: Boolean = false

    fun withDescription(value: String): JobBuilder {
        this.description = value
        return this
    }

    fun withTask(value: Runnable): JobBuilder {
        this.task = value
        return this
    }

    fun withDisabled(value: Boolean): JobBuilder {
        this.disabled = value
        return this
    }

    fun build(): Job = object : Job {
        override val key: JobKey
            get() = this@JobBuilder.key

        override val task: JobRun
            get() = JobRun { this@JobBuilder.task.run() }

        override val description: String
            get() = this@JobBuilder.description

        override val isDisabled: Boolean
            get() = this@JobBuilder.disabled
    }

    companion object {

        fun create(type: JobType, id: String): JobBuilder = create(type.getKey(id))

        fun create(key: JobKey): JobBuilder = JobBuilder(key)

    }

}
