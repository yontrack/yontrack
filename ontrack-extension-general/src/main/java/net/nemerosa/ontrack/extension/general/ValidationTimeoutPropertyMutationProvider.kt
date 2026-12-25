package net.nemerosa.ontrack.extension.general

import graphql.schema.GraphQLInputObjectField
import net.nemerosa.ontrack.graphql.schema.MutationInput
import net.nemerosa.ontrack.graphql.schema.PropertyMutationProvider
import net.nemerosa.ontrack.graphql.schema.requiredIntInputField
import net.nemerosa.ontrack.model.structure.ProjectEntity
import net.nemerosa.ontrack.model.structure.PropertyType
import org.springframework.stereotype.Component
import kotlin.reflect.KClass

@Component
class ValidationTimeoutPropertyMutationProvider : PropertyMutationProvider<ValidationTimeoutProperty> {

    override val propertyType: KClass<out PropertyType<ValidationTimeoutProperty>> =
        ValidationTimeoutPropertyType::class

    override val mutationNameFragment: String = "ValidationTimeout"

    override val inputFields: List<GraphQLInputObjectField> = listOf(
        requiredIntInputField(
            ValidationTimeoutProperty::minutes.name,
            "Timeout in minutes, at least 1, after which a validation which has not reported is stuck"
        ),
    )

    override fun readInput(entity: ProjectEntity, input: MutationInput) = ValidationTimeoutProperty(
        minutes = input.getRequiredInput(ValidationTimeoutProperty::minutes.name),
    ).validate()
}
