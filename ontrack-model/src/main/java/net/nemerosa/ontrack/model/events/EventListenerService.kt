package net.nemerosa.ontrack.model.events

/**
 * Management of [EventListener] instances.
 */
interface EventListenerService {

    /**
     * Receives a notification after an event has been created.
     *
     * @param event Event which has been created.
     */
    fun onEvent(event: Event)

}
