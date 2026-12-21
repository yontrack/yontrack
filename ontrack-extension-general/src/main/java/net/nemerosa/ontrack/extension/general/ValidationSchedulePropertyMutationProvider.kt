package net.nemerosa.ontrack.extension.general

import graphql.schema.GraphQLInputObjectField
import net.nemerosa.ontrack.graphql.schema.MutationInput
import net.nemerosa.ontrack.graphql.schema.PropertyMutationProvider
import net.nemerosa.ontrack.graphql.schema.optionalStringInputField
import net.nemerosa.ontrack.graphql.schema.requiredStringInputField
import net.nemerosa.ontrack.model.structure.ProjectEntity
import net.nemerosa.ontrack.model.structure.PropertyType
import org.springframework.stereotype.Component
import kotlin.reflect.KClass

@Component
class ValidationSchedulePropertyMutationProvider : PropertyMutationProvider<ValidationScheduleProperty> {

    override val propertyType: KClass<out PropertyType<ValidationScheduleProperty>> =
        ValidationSchedulePropertyType::class

    override val mutationNameFragment: String = "ValidationSchedule"

    override val inputFields: List<GraphQLInputObjectField> = listOf(
        requiredStringInputField(
            ValidationScheduleProperty::cron.name,
            "Cron expression of the expected runs: 5 fields, 6 fields (seconds first) or a macro such as @daily"
        ),
        optionalStringInputField(
            ValidationScheduleProperty::timeZone.name,
            "Time zone in which the cron is evaluated, such as Europe/Brussels. UTC by default."
        ),
    )

    override fun readInput(entity: ProjectEntity, input: MutationInput) = ValidationScheduleProperty(
        cron = input.getRequiredInput(ValidationScheduleProperty::cron.name),
        timeZone = input.getInput<String>(ValidationScheduleProperty::timeZone.name)?.takeIf { it.isNotBlank() },
    ).validate()
}
