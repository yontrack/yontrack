package net.nemerosa.ontrack.extension.general.graphql

import graphql.schema.GraphQLObjectType
import net.nemerosa.ontrack.extension.general.NotGrantedPromotion
import net.nemerosa.ontrack.extension.general.NotGrantedPromotionState
import net.nemerosa.ontrack.graphql.schema.GQLType
import net.nemerosa.ontrack.graphql.schema.GQLTypeCache
import net.nemerosa.ontrack.graphql.support.*
import org.springframework.stereotype.Component

@Component
class GQLTypeNotGrantedPromotion : GQLType {

    override val typeName: String get() = NotGrantedPromotion::class.java.simpleName

    override fun createType(cache: GQLTypeCache): GraphQLObjectType =
        GraphQLObjectType.newObject()
            .name(typeName)
            .description(getTypeDescription(NotGrantedPromotion::class))
            .field(NotGrantedPromotion::promotionLevel)
            .enumField(NotGrantedPromotion::state)
            .build()
}
