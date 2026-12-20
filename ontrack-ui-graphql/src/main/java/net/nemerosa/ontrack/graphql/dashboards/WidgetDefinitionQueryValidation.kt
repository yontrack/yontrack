package net.nemerosa.ontrack.graphql.dashboards

import graphql.execution.CoercedVariables
import graphql.language.Document
import graphql.language.ListType
import graphql.language.NonNullType
import graphql.language.OperationDefinition
import graphql.language.SourceLocation
import graphql.language.Type
import graphql.language.TypeName
import graphql.language.VariableDefinition
import graphql.parser.InvalidSyntaxException
import graphql.parser.Parser
import graphql.schema.GraphQLEnumType
import graphql.schema.GraphQLSchema
import graphql.schema.idl.TypeInfo
import graphql.validation.Validator
import net.nemerosa.ontrack.graphql.limits.GraphQLDocumentLimits
import net.nemerosa.ontrack.graphql.limits.GraphQLLimitBreach
import net.nemerosa.ontrack.graphql.limits.GraphQLOperationLimits
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionProblem
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionProblemCode
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionVariable
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionVariableType
import net.nemerosa.ontrack.model.support.OntrackConfigProperties
import java.util.Locale

/**
 * Checks the query of a widget definition against a GraphQL schema, without running it:
 *
 * * it parses, and holds exactly one operation, which is a query;
 * * it is valid against the schema;
 * * it is within the limits on the cost of a query, measured by the classes which measure a query
 *   about to run ([GraphQLDocumentLimits] and [GraphQLOperationLimits]). They apply whatever their
 *   mode: a definition is kept, and one published while the limits only warn would stop working
 *   the day they are enforced;
 * * its variables are fed by the variables of the definition, with types which fit.
 *
 * Every problem is reported: a check is skipped only when it cannot run, as the checks against
 * the schema on a query which does not parse.
 *
 * @property schema Schema the query is for
 * @property limits Limits on the cost of a query
 */
class WidgetDefinitionQueryValidation(
    private val schema: GraphQLSchema,
    private val limits: OntrackConfigProperties.GraphQLLimitsProperties,
) {

    /**
     * Problems of a query and of the variables feeding it, none when the definition can be
     * published with them.
     *
     * @param query GraphQL query of the definition
     * @param variables Variables the definition declares
     */
    fun validate(query: String, variables: List<WidgetDefinitionVariable>): List<WidgetDefinitionProblem> {
        val problems = mutableListOf<WidgetDefinitionProblem>()
        val feeders = feeders(variables, problems)
        val queryProblems = mutableListOf<WidgetDefinitionProblem>()
        document(query, queryProblems)?.let { document ->
            checkDocument(document, feeders, queryProblems)
        }
        return queryProblems + problems
    }

    private fun document(query: String, problems: MutableList<WidgetDefinitionProblem>): Document? {
        if (query.isBlank()) {
            problems += problem(WidgetDefinitionProblemCode.QUERY_REQUIRED, "A widget definition needs a query.")
            return null
        }
        return try {
            Parser.parse(query)
        } catch (e: InvalidSyntaxException) {
            problems += problem(
                WidgetDefinitionProblemCode.QUERY_SYNTAX,
                e.message ?: "The query is not valid GraphQL.",
                e.location,
            )
            null
        }
    }

    private fun checkDocument(
        document: Document,
        feeders: Map<String, Feeder>,
        problems: MutableList<WidgetDefinitionProblem>,
    ) {
        val operations = document.getDefinitionsOfType(OperationDefinition::class.java)
        if (operations.size != 1) {
            problems += problem(
                WidgetDefinitionProblemCode.QUERY_OPERATION_COUNT,
                "A widget definition has exactly one query, and this one has ${operations.size} operations.",
                operations.getOrNull(1)?.sourceLocation,
            )
        }
        operations.filter { it.operation != OperationDefinition.Operation.QUERY }.forEach { operation ->
            problems += problem(
                WidgetDefinitionProblemCode.QUERY_NOT_A_QUERY,
                "A widget only reads: a ${operation.operation.name.lowercase()} is refused, only a query is accepted.",
                operation.sourceLocation,
            )
        }

        // On the parsed document, as for a query about to run
        GraphQLDocumentLimits(
            maxAliases = limits.maxAliases,
            maxDirectivesPerLocation = limits.maxDirectivesPerLocation,
            isRepeatable = { name -> schema.getDirective(name)?.isRepeatable == true },
        ).check(document).forEach { problems += it.toProblem() }

        val errors = Validator().validateDocument(schema, document, Locale.ENGLISH)
        errors.forEach { error ->
            problems += problem(
                WidgetDefinitionProblemCode.QUERY_INVALID,
                // "Validation error (FieldUndefined@[projects/nope]) : Field 'nope' in type..."
                (error.description ?: error.message).replace(VALIDATION_PREFIX, ""),
                error.locations?.firstOrNull(),
            )
        }

        operations.forEach { operation ->
            checkVariables(operation, feeders, problems)
        }

        // The depth and the complexity are those of one operation of a valid document
        val operation = operations.singleOrNull()
        if (errors.isEmpty() && operation != null) {
            cost(document, operation).forEach { problems += it.toProblem() }
        }
    }

    /**
     * Breaches of the depth and complexity limits by the operation, whatever the values of its
     * variables.
     *
     * The measure needs a value for every variable, and only the booleans change it, through
     * `@include` and `@skip`: the operation is measured with all of them `true`, then all of them
     * `false`, and the worst of the two is kept.
     */
    private fun cost(document: Document, operation: OperationDefinition): List<GraphQLLimitBreach> {
        val operationLimits = GraphQLOperationLimits(
            maxDepth = limits.maxDepth,
            maxComplexity = limits.maxComplexity,
        )
        val variables = operation.variableDefinitions
        val booleans = variables.filter { TypeInfo.typeInfo(it.type).name == "Boolean" }.map { it.name }.toSet()
        val flags = if (booleans.isEmpty()) listOf(true) else listOf(true, false)
        return flags
            .flatMap { flag ->
                operationLimits.check(
                    schema = schema,
                    document = document,
                    operationName = null,
                    // Any value stands for a variable which is not a boolean: none is read
                    variables = CoercedVariables.of(
                        variables.associate { it.name!! to (if (it.name in booleans) flag else PLACEHOLDER) }
                    ),
                )
            }
            .groupBy { it.limit }
            .map { (_, breaches) -> breaches.maxBy { it.value } }
    }

    /**
     * The variables of the operation are all fed by the definition, with a type which fits.
     */
    private fun checkVariables(
        operation: OperationDefinition,
        feeders: Map<String, Feeder>,
        problems: MutableList<WidgetDefinitionProblem>,
    ) {
        operation.variableDefinitions.forEach { definition ->
            val feeder = feeders[definition.name]
            if (feeder == null) {
                problems += problem(
                    WidgetDefinitionProblemCode.QUERY_VARIABLE_UNDECLARED,
                    "The variable \$${definition.name} of the query is not declared by the widget definition.",
                    definition.sourceLocation,
                )
            } else {
                checkType(definition, feeder)?.let { problems += it }
            }
        }
    }

    private fun checkType(definition: VariableDefinition, feeder: Feeder): WidgetDefinitionProblem? {
        val type = definition.type
        val nullable = if (type is NonNullType) type.type else type
        val name = (nullable as? TypeName)?.name
        val accepted = feeder.accepted
        val fits = when {
            // A variable holds one value, never a list
            nullable is ListType || name == null -> false
            name in accepted -> true
            // One value among fixed texts feeds an enumeration having them all
            feeder.variable.type == WidgetDefinitionVariableType.CHOICE && feeder.part == null ->
                (schema.getType(name) as? GraphQLEnumType)?.let { enum ->
                    val choices = feeder.variable.choices
                    !choices.isNullOrEmpty() && choices.all { enum.getValue(it) != null }
                } ?: false

            else -> false
        }
        return when {
            !fits -> problem(
                WidgetDefinitionProblemCode.QUERY_VARIABLE_TYPE,
                "The variable \$${definition.name} of the query is declared as ${print(type)}, which " +
                        "${feeder.description} cannot feed: it feeds ${feeder.acceptedDescription}.",
                definition.sourceLocation,
            )

            type is NonNullType && definition.defaultValue == null && !feeder.alwaysHasValue -> problem(
                WidgetDefinitionProblemCode.QUERY_VARIABLE_TYPE,
                "The variable \$${definition.name} of the query is required (${print(type)}), but " +
                        "${feeder.description} is neither required nor given a default value.",
                definition.sourceLocation,
            )

            else -> null
        }
    }

    private fun print(type: Type<*>): String = when (type) {
        is NonNullType -> "${print(type.type)}!"
        is ListType -> "[${print(type.type)}]"
        is TypeName -> type.name ?: type.toString()
        else -> type.toString()
    }

    /**
     * What feeds each variable of the query: a variable of the definition under its own name, or
     * one part of an entity under the name its targets give.
     */
    private fun feeders(
        variables: List<WidgetDefinitionVariable>,
        problems: MutableList<WidgetDefinitionProblem>,
    ): Map<String, Feeder> {
        val feeders = linkedMapOf<String, Feeder>()
        variables.forEachIndexed { index, variable ->
            val names: List<Pair<String, String?>> = if (variable.type.entity) {
                val targets = variable.targets
                listOfNotNull(
                    targets?.project?.let { it to "project" },
                    targets?.branch?.takeIf { variable.type != WidgetDefinitionVariableType.PROJECT }
                        ?.let { it to "branch" },
                    targets?.name?.takeIf {
                        variable.type == WidgetDefinitionVariableType.PROMOTION_LEVEL ||
                                variable.type == WidgetDefinitionVariableType.VALIDATION_STAMP
                    }?.let { it to "name" },
                )
            } else {
                listOf(variable.name to null)
            }
            names.forEach { (name, part) ->
                val existing = feeders[name]
                if (existing != null) {
                    problems += WidgetDefinitionProblem(
                        location = "${WidgetDefinitionProblem.VARIABLES}/$index",
                        code = WidgetDefinitionProblemCode.VARIABLE_INVALID,
                        message = "The variable \$$name of the query is already fed by ${existing.description}: " +
                                "${Feeder(variable, part).description} cannot feed it too.",
                    )
                } else {
                    feeders[name] = Feeder(variable, part)
                }
            }
        }
        return feeders
    }

    /**
     * What feeds a variable of the query.
     *
     * @property variable Variable of the definition
     * @property part For an entity, the part of its value: `project`, `branch` or `name`
     */
    private class Feeder(
        val variable: WidgetDefinitionVariable,
        val part: String?,
    ) {
        val description: String
            get() = if (part != null) {
                "the $part of the variable \"${variable.name}\" (${variable.type})"
            } else {
                "the variable \"${variable.name}\" (${variable.type})"
            }

        /**
         * Names of the GraphQL types this can feed
         */
        val accepted: Set<String>
            get() = when {
                part != null -> TEXT
                else -> when (variable.type) {
                    WidgetDefinitionVariableType.NUMBER -> setOf("Int", "Float")
                    WidgetDefinitionVariableType.BOOLEAN -> setOf("Boolean")
                    else -> TEXT
                }
            }

        val acceptedDescription: String
            get() = accepted.joinToString(" or ") +
                    if (part == null && variable.type == WidgetDefinitionVariableType.CHOICE) {
                        ", or an enumeration having all its choices"
                    } else {
                        ""
                    }

        /**
         * Whether a widget using the definition always has a value for this
         */
        val alwaysHasValue: Boolean
            get() = variable.required || (variable.default != null && !variable.default!!.isNull)
    }

    private fun GraphQLLimitBreach.toProblem() = problem(WidgetDefinitionProblemCode.QUERY_LIMIT, message)

    private fun problem(
        code: WidgetDefinitionProblemCode,
        message: String,
        location: SourceLocation? = null,
    ) = WidgetDefinitionProblem(
        location = WidgetDefinitionProblem.QUERY,
        code = code,
        message = message,
        line = location?.line?.takeIf { it > 0 },
        column = location?.column?.takeIf { it > 0 },
    )

    companion object {
        private val TEXT = setOf("String", "ID")

        /**
         * What graphql-java puts before the description of a validation error
         */
        private val VALIDATION_PREFIX = "^Validation error \\([^)]*\\) : ".toRegex()

        /**
         * Value given to the variables when measuring the query
         */
        private const val PLACEHOLDER = "x"
    }

}
