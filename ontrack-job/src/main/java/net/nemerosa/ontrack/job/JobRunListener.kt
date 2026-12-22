package net.nemerosa.ontrack.job

import org.slf4j.Logger
import java.util.function.Consumer

fun interface JobRunListener {

    fun progress(value: JobRunProgress)

    fun logger(): Consumer<String> = Consumer { s -> progress(JobRunProgress.messageOnly(s)) }

    fun message(pattern: String, vararg parameters: Any?) {
        progress(JobRunProgress.messageOnly(String.format(pattern, *parameters)))
    }

    companion object {

        fun logger(logger: Logger): JobRunListener = JobRunListener { value -> logger.debug(value.text) }

        fun out(): JobRunListener = JobRunListener { value -> println(value.text) }

    }

}
