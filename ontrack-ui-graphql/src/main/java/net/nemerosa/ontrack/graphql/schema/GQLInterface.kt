package net.nemerosa.ontrack.graphql.schema

import graphql.schema.GraphQLInterfaceType
import graphql.schema.GraphQLTypeReference

interface GQLInterface {

    val typeRef: GraphQLTypeReference

    fun createInterface(): GraphQLInterfaceType

}
