package net.nemerosa.ontrack.extension.general

import net.nemerosa.ontrack.model.events.EventFactory
import net.nemerosa.ontrack.model.support.StartupService
import org.springframework.stereotype.Component

/**
 * Registration of the [validation stuck][ValidationStuckEvents.VALIDATION_STUCK] event.
 */
@Component
class ValidationStuckEventsRegistration(
    private val eventFactory: EventFactory,
) : StartupService {

    override val name: String get() = "Registration of the validation stuck event"

    override fun startupOrder(): Int = StartupService.JOB_REGISTRATION

    override fun start() {
        eventFactory.register(ValidationStuckEvents.VALIDATION_STUCK)
    }
}
