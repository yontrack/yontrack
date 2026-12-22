package net.nemerosa.ontrack.extension.general.graphql

import net.nemerosa.ontrack.extension.general.NotGrantedPromotionState
import net.nemerosa.ontrack.graphql.schema.AbstractGQLEnum
import net.nemerosa.ontrack.graphql.support.getTypeDescription
import org.springframework.stereotype.Component

@Component
class GQLEnumNotGrantedPromotionState : AbstractGQLEnum<NotGrantedPromotionState>(
    type = NotGrantedPromotionState::class,
    values = NotGrantedPromotionState.entries.toTypedArray(),
    description = getTypeDescription(NotGrantedPromotionState::class),
)
