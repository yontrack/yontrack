package net.nemerosa.ontrack.service.events

import net.nemerosa.ontrack.model.events.*
import net.nemerosa.ontrack.model.structure.ID
import net.nemerosa.ontrack.model.structure.ProjectEntity
import net.nemerosa.ontrack.model.structure.ProjectEntityType
import net.nemerosa.ontrack.model.structure.StructureService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class SerializableEventServiceImpl(
    private val eventFactory: EventFactory,
    private val structureService: StructureService,
) : SerializableEventService {

    override fun dehydrate(event: Event): SerializableEvent = event.dehydrate()

    /**
     * An entity which cannot be found any longer is kept as a `null` value, as before.
     */
    @Suppress("UNCHECKED_CAST")
    private fun findEntities(ids: Map<ProjectEntityType, Int>): Map<ProjectEntityType, ProjectEntity> =
        ids.mapValues { (entityType, entityId) ->
            entityType.getFindEntityFn(structureService).apply(ID.of(entityId))
        } as Map<ProjectEntityType, ProjectEntity>

    override fun hydrate(serialized: SerializableEvent) = serialized.run {
        Event(
            id = id,
            eventType = eventFactory.toEventType(eventType),
            signature = signature,
            entities = findEntities(entities),
            extraEntities = findEntities(extraEntities),
            ref = ref,
            values = values,
        )
    }

}