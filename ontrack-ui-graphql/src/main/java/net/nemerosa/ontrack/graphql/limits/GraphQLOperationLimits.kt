package net.nemerosa.ontrack.graphql.limits

import graphql.analysis.QueryComplexityCalculator
import graphql.analysis.QueryTraverser
import graphql.analysis.QueryVisitorFieldEnvironment
import graphql.execution.CoercedVariables
import graphql.language.Document
import graphql.schema.GraphQLSchema

/**
 * Limits checked on one operation of a document, once the document is valid against the schema:
 * its depth and its complexity.
 *
 * This is the one place where they are measured, for a query about to run
 * ([GraphQLLimitsInstrumentation]) as for a query which is only checked, such as the one of a
 * widget definition.
 *
 * @property maxDepth Maximum number of nested field levels
 * @property maxComplexity Maximum number of fields, once the fragments are expanded
 */
class GraphQLOperationLimits(
    private val maxDepth: Int,
    private val maxComplexity: Int,
) {

    /**
     * Breaches of the limits by one operation, none when it is within them.
     *
     * @param schema Schema the [document] is valid against
     * @param operationName Name of the operation to measure, `null` when the document has only one
     * @param variables Values of the variables of the operation: a field under an `@include` or a
     * `@skip` counts according to them
     */
    fun check(
        schema: GraphQLSchema,
        document: Document,
        operationName: String?,
        variables: CoercedVariables,
    ): List<GraphQLLimitBreach> {
        val depth = QueryTraverser.newQueryTraverser()
            .schema(schema)
            .document(document)
            .operationName(operationName)
            .coercedVariables(variables)
            .build()
            .reducePreOrder({ env, acc -> maxOf(depth(env), acc) }, 0)

        val complexity = QueryComplexityCalculator.newCalculator()
            .fieldComplexityCalculator { _, childComplexity -> 1 + childComplexity }
            .schema(schema)
            .document(document)
            .operationName(operationName)
            .variables(variables)
            .build()
            .calculate()

        return listOfNotNull(
            depth.takeIf { it > maxDepth }?.let {
                GraphQLLimitBreach.depth(it, maxDepth)
            },
            complexity.takeIf { it > maxComplexity }?.let {
                GraphQLLimitBreach.complexity(it, maxComplexity)
            },
        )
    }

    /**
     * Number of nested field levels down to the field of [env], included.
     */
    private fun depth(env: QueryVisitorFieldEnvironment): Int {
        var depth = 0
        var current: QueryVisitorFieldEnvironment? = env
        while (current != null) {
            depth++
            current = current.parentEnvironment
        }
        return depth
    }

}
