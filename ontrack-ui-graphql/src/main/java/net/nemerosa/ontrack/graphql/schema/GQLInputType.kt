package net.nemerosa.ontrack.graphql.schema

import graphql.Scalars.GraphQLString
import graphql.schema.GraphQLInputObjectField
import graphql.schema.GraphQLInputType
import graphql.schema.GraphQLType
import graphql.schema.GraphQLTypeReference

/**
 * @param T Type of runtime object to convert the argument into
 */
interface GQLInputType<T> {

    fun createInputType(dictionary: MutableSet<GraphQLType>): GraphQLInputType

    fun convert(argument: Any?): T?

    val typeRef: GraphQLTypeReference

    companion object {

        fun formField(
            fieldName: String,
            description: String,
            inputType: GraphQLInputType = GraphQLString,
        ): GraphQLInputObjectField =
            GraphQLInputObjectField.newInputObjectField()
                .name(fieldName)
                .description(description)
                .type(inputType)
                .build()
    }
}
