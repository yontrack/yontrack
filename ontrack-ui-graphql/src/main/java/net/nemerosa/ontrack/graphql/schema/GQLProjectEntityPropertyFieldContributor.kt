package net.nemerosa.ontrack.graphql.schema

import graphql.schema.DataFetcher
import graphql.schema.GraphQLFieldDefinition
import graphql.schema.GraphQLFieldDefinition.newFieldDefinition
import net.nemerosa.ontrack.model.structure.ProjectEntity
import net.nemerosa.ontrack.model.structure.ProjectEntityType
import net.nemerosa.ontrack.model.structure.PropertyService
import net.nemerosa.ontrack.model.structure.PropertyType
import org.apache.commons.lang3.StringUtils
import org.springframework.stereotype.Component

@Component
class GQLProjectEntityPropertyFieldContributor(
    private val propertyService: PropertyService,
    private val property: GQLTypeProperty,
) : GQLProjectEntityFieldContributor {

    override fun getFields(
        projectEntityClass: Class<out ProjectEntity>,
        projectEntityType: ProjectEntityType,
    ): List<GraphQLFieldDefinition> =
        propertyService.propertyTypes
            // Gets properties which supports this type of entity
            .filter { propertyType -> propertyType.supportedEntityTypes.contains(projectEntityType) }
            // Gets as a field definition
            .map { propertyType ->
                newFieldDefinition()
                    .name(propertyFieldName(propertyType))
                    .description(propertyType.description)
                    .type(property.typeRef)
                    .dataFetcher(projectEntityPropertyDataFetcher(propertyType, projectEntityClass))
                    .build()
            }

    private fun propertyFieldName(propertyType: PropertyType<*>): String {
        val baseName = StringUtils.uncapitalize(propertyType.javaClass.simpleName)
        return StringUtils.substringBeforeLast(baseName, "Type")
    }

    private fun projectEntityPropertyDataFetcher(
        propertyType: PropertyType<*>,
        projectEntityClass: Class<out ProjectEntity>,
    ): DataFetcher<*> = DataFetcher { environment ->
        val source: Any? = environment.getSource()
        if (projectEntityClass.isInstance(source)) {
            propertyService.getProperty<Any>(
                source as ProjectEntity,
                propertyType.javaClass.name
            )
        } else {
            null
        }
    }
}
