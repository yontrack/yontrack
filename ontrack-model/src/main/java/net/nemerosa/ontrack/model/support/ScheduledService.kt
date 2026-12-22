package net.nemerosa.ontrack.model.support

import org.springframework.scheduling.Trigger

interface ScheduledService {

    val task: Runnable

    val trigger: Trigger

}
