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
        optionalStringInputField(
            ValidationScheduleProperty::runsOn.name,
            "Which build each scheduled run validates: SAME_BUILD (the build under test, by default) or LATEST_BUILD (the latest build of the branch)"
        ),
        optionalStringInputField(
            ValidationScheduleProperty::triggerUrl.name,
            "Optional link to the CI job running the validation, to start a run by hand - for LATEST_BUILD"
        ),
        optionalStringInputField(
            ValidationScheduleProperty::triggerText.name,
            "Optional command to start a run by hand - for LATEST_BUILD"
        ),
    )

    override fun readInput(entity: ProjectEntity, input: MutationInput) = ValidationScheduleProperty(
        cron = input.getRequiredInput(ValidationScheduleProperty::cron.name),
        timeZone = input.getInput<String>(ValidationScheduleProperty::timeZone.name)?.takeIf { it.isNotBlank() },
        runsOn = input.getInput<String>(ValidationScheduleProperty::runsOn.name)
            ?.takeIf { it.isNotBlank() }
            ?.let { value ->
                ValidationScheduleRunsOn.entries.firstOrNull { it.name == value }
                    ?: throw ValidationScheduleRunsOnException(value)
            },
        triggerUrl = input.getInput<String>(ValidationScheduleProperty::triggerUrl.name)?.takeIf { it.isNotBlank() },
        triggerText = input.getInput<String>(ValidationScheduleProperty::triggerText.name)?.takeIf { it.isNotBlank() },
    ).validate()
}
