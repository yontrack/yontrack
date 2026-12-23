package net.nemerosa.ontrack.extension.general.graphql

import net.nemerosa.ontrack.extension.general.ValidationExpectationLimitFrom
import net.nemerosa.ontrack.graphql.schema.AbstractGQLEnum
import net.nemerosa.ontrack.graphql.support.getTypeDescription
import org.springframework.stereotype.Component

@Component
class GQLEnumValidationExpectationLimitFrom : AbstractGQLEnum<ValidationExpectationLimitFrom>(
    type = ValidationExpectationLimitFrom::class,
    values = ValidationExpectationLimitFrom.entries.toTypedArray(),
    description = getTypeDescription(ValidationExpectationLimitFrom::class),
)
