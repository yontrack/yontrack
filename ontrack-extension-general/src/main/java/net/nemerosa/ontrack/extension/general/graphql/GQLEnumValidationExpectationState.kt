package net.nemerosa.ontrack.extension.general.graphql

import net.nemerosa.ontrack.extension.general.ValidationExpectationState
import net.nemerosa.ontrack.graphql.schema.AbstractGQLEnum
import net.nemerosa.ontrack.graphql.support.getTypeDescription
import org.springframework.stereotype.Component

@Component
class GQLEnumValidationExpectationState : AbstractGQLEnum<ValidationExpectationState>(
    type = ValidationExpectationState::class,
    values = ValidationExpectationState.entries.toTypedArray(),
    description = getTypeDescription(ValidationExpectationState::class),
)
