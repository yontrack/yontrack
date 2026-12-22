package net.nemerosa.ontrack.model.dashboards

/**
 * One reason why the content of a [widget definition][WidgetDefinition] cannot be published.
 *
 * @property location Where the problem is, as a JSON Pointer into the
 * [content][WidgetDefinitionContent]: `/name`, `/query`, `/variables/0`,
 * `/view/blocks/0/options/title`
 * @property code Kind of problem, for a client which reacts to it
 * @property message What is wrong, for the author
 * @property line For a problem in the text of the query, its line there, starting at 1
 * @property column For a problem in the text of the query, its column there, starting at 1
 */
data class WidgetDefinitionProblem(
    val location: String,
    val code: WidgetDefinitionProblemCode,
    val message: String,
    val line: Int? = null,
    val column: Int? = null,
) {
    companion object {
        /** Location of the name */
        const val NAME = "/name"

        /** Location of the query */
        const val QUERY = "/query"

        /** Location of the variables */
        const val VARIABLES = "/variables"

        /** Location of the view */
        const val VIEW = "/view"
    }
}

/**
 * Kinds of [problems][WidgetDefinitionProblem].
 */
enum class WidgetDefinitionProblemCode {
    /** The definition has no name */
    NAME_REQUIRED,

    /** The definition has no query */
    QUERY_REQUIRED,

    /** The query is not GraphQL */
    QUERY_SYNTAX,

    /** The query does not hold exactly one operation */
    QUERY_OPERATION_COUNT,

    /** The operation is a mutation or a subscription */
    QUERY_NOT_A_QUERY,

    /** The query is not valid against the GraphQL schema of this instance */
    QUERY_INVALID,

    /** The query goes over one of the limits on the cost of a query */
    QUERY_LIMIT,

    /** A variable of the query is not declared by the definition */
    QUERY_VARIABLE_UNDECLARED,

    /** The type of a variable of the query does not fit the variable of the definition feeding it */
    QUERY_VARIABLE_TYPE,

    /** A variable of the definition cannot be used as it is declared */
    VARIABLE_INVALID,

    /** The definition has no view */
    VIEW_REQUIRED,

    /** The view does not follow the schema of the views */
    VIEW_INVALID,

    /** A path of the view is not a well-formed JSON Pointer */
    VIEW_POINTER,

    /** A block of the view has a type which this instance does not know */
    VIEW_UNKNOWN_BLOCK,

    /** A transform follows one which reduces the array to a number */
    VIEW_TRANSFORM_ORDER,

    /** A binding reads a dataset which the view does not declare, or not above it */
    VIEW_DATA_REFERENCE,

    /** A binding reads a variable which the definition does not declare */
    VIEW_VARIABLE_REFERENCE,
}
