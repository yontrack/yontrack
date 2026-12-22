package net.nemerosa.ontrack.boot.ui

import net.nemerosa.ontrack.model.deprecation.DeprecationService
import net.nemerosa.ontrack.model.deprecation.DeprecationSurface
import net.nemerosa.ontrack.model.events.Event
import net.nemerosa.ontrack.model.events.EventQueryService
import net.nemerosa.ontrack.model.events.EventTemplatingService
import net.nemerosa.ontrack.model.events.HtmlNotificationEventRenderer
import net.nemerosa.ontrack.model.exceptions.PropertyTypeNotFoundException
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.ProjectEntityType
import net.nemerosa.ontrack.model.structure.PropertyService
import net.nemerosa.ontrack.model.structure.PropertyTypeDescriptor
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.web.bind.annotation.*

/**
 * Access to the events.
 *
 * Both endpoints are deprecated: the `events` GraphQL query replaces them. It is restricted to
 * the `EventsAudit` global function (administrators), so the events of an entity are no longer
 * readable by non-administrators once these endpoints are removed.
 */
@RestController
@RequestMapping("/rest/events")
class EventController(
    private val eventQueryService: EventQueryService,
    private val propertyService: PropertyService,
    private val htmlNotificationEventRenderer: HtmlNotificationEventRenderer,
    private val eventTemplatingService: EventTemplatingService,
    private val deprecationService: DeprecationService,
) {

    private val logger: Logger = LoggerFactory.getLogger(EventController::class.java)

    /**
     * Gets the list of events for the root.
     *
     * @deprecated Removed in V7. Use the events GraphQL query instead. See #2014
     */
    @Deprecated("Removed in V7. Use the events GraphQL query instead. See #2014")
    @RequestMapping(value = ["root"], method = [RequestMethod.GET])
    fun getEvents(
        @RequestParam(required = false, defaultValue = "0") offset: Int,
        @RequestParam(required = false, defaultValue = "20") count: Int,
    ): List<UIEvent> {
        deprecationService.deprecatedUsage(
            DeprecationSurface.REST,
            "GET /rest/events/root",
            "Removed in V7. Use the events GraphQL query instead. See #2014"
        )
        return eventQueryService.getEvents(offset, count).map { toUIEvent(it) }
    }

    /**
     * Gets the list of events for an entity, accessible by the current user.
     *
     * @deprecated Removed in V7. Use the events GraphQL query instead. See #2014
     */
    @Deprecated("Removed in V7. Use the events GraphQL query instead. See #2014")
    @RequestMapping(value = ["{entityType}/{entityId}"], method = [RequestMethod.GET])
    fun getEvents(
        @PathVariable entityType: ProjectEntityType,
        @PathVariable entityId: ID,
        @RequestParam(required = false, defaultValue = "0") offset: Int,
        @RequestParam(required = false, defaultValue = "10") count: Int,
    ): List<UIEvent> {
        deprecationService.deprecatedUsage(
            DeprecationSurface.REST,
            "GET /rest/events/{entityType}/{entityId}",
            "Removed in V7. Use the events GraphQL query instead. See #2014"
        )
        // Gets the events
        return eventQueryService.getEvents(entityType, entityId, offset, count).map { toUIEvent(it) }
    }

    @Suppress("DEPRECATION")
    protected fun toUIEvent(event: Event): UIEvent =
        UIEvent(
            event.eventType.id,
            event.eventType.template,
            event.signature!!,
            event.entities,
            event.extraEntities,
            event.ref,
            event.values,
            eventTemplatingService.renderEvent(
                event,
                emptyMap(),
                null,
                htmlNotificationEventRenderer
            ),
            computeData(event)
        )

    protected fun computeData(event: Event): Map<String, *> {
        // Result
        val result = mutableMapOf<String, Any?>()
        // Any property in values?
        val property = event.values["property"]
        if (property != null) {
            val propertyName = property.name
            // Gets the property type by name
            try {
                val propertyType = propertyService.getPropertyTypeByName<Any>(propertyName)
                result["property"] = PropertyTypeDescriptor.of(propertyType)
            } catch (_: PropertyTypeNotFoundException) {
                // Logs and ignores
                logger.warn("[event] Could not find property type for {}", propertyName)
            }
        }
        // OK
        return result
    }

}
