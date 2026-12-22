package net.nemerosa.ontrack.service

import net.nemerosa.ontrack.model.support.ScheduledService
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.SchedulingConfigurer
import org.springframework.scheduling.config.ScheduledTaskRegistrar

@Configuration
@EnableScheduling
class SchedulingConfiguration : SchedulingConfigurer {

    private val logger: Logger = LoggerFactory.getLogger(SchedulingConfiguration::class.java)

    @Autowired(required = false)
    private var scheduledServices: Collection<ScheduledService>? = null

    override fun configureTasks(taskRegistrar: ScheduledTaskRegistrar) {
        logger.info("[scheduling] Registering scheduling services...")
        scheduledServices?.forEach { scheduledService ->
            logger.info("[scheduling] Registering scheduling service {}", scheduledService)
            taskRegistrar.addTriggerTask(
                scheduledService.task,
                scheduledService.trigger,
            )
        }
    }
}
