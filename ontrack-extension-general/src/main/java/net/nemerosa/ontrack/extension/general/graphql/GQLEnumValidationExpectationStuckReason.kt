package net.nemerosa.ontrack.extension.general.graphql

import net.nemerosa.ontrack.extension.general.ValidationExpectationStuckReason
import net.nemerosa.ontrack.graphql.schema.AbstractGQLEnum
import net.nemerosa.ontrack.graphql.support.getTypeDescription
import org.springframework.stereotype.Component

@Component
class GQLEnumValidationExpectationStuckReason : AbstractGQLEnum<ValidationExpectationStuckReason>(
    type = ValidationExpectationStuckReason::class,
    values = ValidationExpectationStuckReason.entries.toTypedArray(),
    description = getTypeDescription(ValidationExpectationStuckReason::class),
)
