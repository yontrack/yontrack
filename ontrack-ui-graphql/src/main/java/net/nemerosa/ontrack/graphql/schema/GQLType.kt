package net.nemerosa.ontrack.graphql.schema

import graphql.schema.GraphQLObjectType
import graphql.schema.GraphQLTypeReference

interface GQLType {

    val typeName: String

    val typeRef: GraphQLTypeReference
        get() = GraphQLTypeReference(typeName)

    fun createType(cache: GQLTypeCache): GraphQLObjectType

}
