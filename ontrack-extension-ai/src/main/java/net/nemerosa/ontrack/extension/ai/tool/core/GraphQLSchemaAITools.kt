package net.nemerosa.ontrack.extension.ai.tool.core

import graphql.language.AstPrinter
import graphql.language.Value
import graphql.schema.*
import net.nemerosa.ontrack.extension.ai.tool.AITool
import net.nemerosa.ontrack.extension.ai.tool.AIToolException
import net.nemerosa.ontrack.json.asJson
import net.nemerosa.ontrack.json.parseAsJson
import org.springframework.beans.factory.ObjectProvider
import org.springframework.graphql.execution.GraphQlSource
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode

/**
 * The running GraphQL schema, as the schema tools read it: what the extensions and the version of
 * this instance contribute, never a copy.
 *
 * The schema is looked up when a tool runs: it is built from the controllers, some of which reach
 * the tools through the assistant sessions.
 */
@Component
class GraphQLSchemaReader(
    private val graphQlSource: ObjectProvider<GraphQlSource>,
) {

    /**
     * The running schema
     */
    val schema: GraphQLSchema get() = graphQlSource.getObject().schema()

    /**
     * The types of the schema a query can use: all but the introspection ones
     */
    val types: List<GraphQLNamedType>
        get() = schema.allTypesAsList.filterNot { it.name.startsWith("__") }

    companion object {

        /**
         * Kind of a type, as the introspection names it
         */
        fun kind(type: GraphQLNamedType): String = when (type) {
            is GraphQLObjectType -> "OBJECT"
            is GraphQLInterfaceType -> "INTERFACE"
            is GraphQLUnionType -> "UNION"
            is GraphQLEnumType -> "ENUM"
            is GraphQLInputObjectType -> "INPUT_OBJECT"
            is GraphQLScalarType -> "SCALAR"
            else -> "UNKNOWN"
        }

        /**
         * A type as written in a query: `[Branch!]!`
         */
        fun print(type: GraphQLType): String = GraphQLTypeUtil.simplePrint(type)

        /**
         * The members of a type: its fields, input fields or enum values, as [Member]s
         */
        fun members(type: GraphQLNamedType): List<Member> = when (type) {
            is GraphQLFieldsContainer -> type.fieldDefinitions.map {
                Member(it.name, it.description, print(it.type), if (it.isDeprecated) deprecation(it.deprecationReason) else null)
            }

            is GraphQLInputObjectType -> type.fieldDefinitions.map {
                Member(it.name, it.description, print(it.type), if (it.isDeprecated) deprecation(it.deprecationReason) else null)
            }

            is GraphQLEnumType -> type.values.map {
                Member(it.name, it.description, null, if (it.isDeprecated) deprecation(it.deprecationReason) else null)
            }

            else -> emptyList()
        }

        /**
         * Reason of a deprecation, never blank: the default one of GraphQL when none is given
         */
        fun deprecation(reason: String?): String = reason?.takeIf { it.isNotBlank() } ?: "Deprecated"

        /**
         * Default value of an argument or of an input field, as written in a query
         */
        fun defaultValue(value: InputValueWithState): String? =
            when {
                value.isNotSet -> null
                value.isLiteral -> (value.value as? Value<*>)?.let { AstPrinter.printAst(it) }
                else -> value.value?.toString()
            }
    }

    /**
     * A field, an input field or an enum value of a type
     */
    data class Member(
        val name: String,
        val description: String?,
        val type: String?,
        val deprecationReason: String?,
    )
}

/**
 * Searches the GraphQL schema, by words, for the types and fields to use in a query.
 */
@Component
class GraphQLSearchSchemaAITool(
    private val schemaReader: GraphQLSchemaReader,
) : AITool {

    override val name = "graphql_search_schema"

    override val description = """
        Searches the GraphQL schema of Yontrack for the types and the fields whose name or description
        matches some words, best matches first. Use it to find where to start a query - for example
        "promotion run", "auto versioning", "label" - before describing a type with
        `graphql_describe_type`. Each match is a type (`type`, `kind`, `description`) or a field
        (`type` owning it, `field`, `fieldType`, `description`). A match with `deprecated` is a
        deprecated field, which is going to be removed: do not build on it, use what its reason names.
        The schema is the one of this instance, with its extensions.
    """.trimIndent()

    override val inputSchema: JsonNode = """
        {
            "type": "object",
            "properties": {
                "query": {
                    "type": "string",
                    "minLength": 1,
                    "description": "Words to look for in the names and descriptions, for example: promotion level"
                },
                "limit": {
                    "type": "integer",
                    "minimum": 1,
                    "maximum": $MAX_LIMIT,
                    "description": "Maximum number of matches to return, $DEFAULT_LIMIT by default"
                }
            },
            "required": ["query"],
            "additionalProperties": false
        }
    """.parseAsJson()

    override fun execute(input: JsonNode): JsonNode {
        val words = input.path("query").asString()
            .lowercase()
            .split(WORD_SEPARATOR)
            .filter { it.isNotBlank() }
            .distinct()
        val limit = input.path("limit").takeIf { it.isInt }?.asInt() ?: DEFAULT_LIMIT
        if (words.isEmpty()) {
            throw AIToolException("The query must contain at least one word.")
        }
        val matches = mutableListOf<Match>()
        schemaReader.types.forEach { type ->
            score(words, type.name, type.description)?.let { score ->
                matches += Match(
                    score = score,
                    content = mapOf(
                        "type" to type.name,
                        "kind" to GraphQLSchemaReader.kind(type),
                        "description" to abbreviate(type.description),
                    ),
                )
            }
            if (type !is GraphQLEnumType) {
                GraphQLSchemaReader.members(type).forEach { member ->
                    score(words, member.name, member.description)?.let { score ->
                        val deprecated = member.deprecationReason != null
                        matches += Match(
                            // Ranked after a current field matching the same way
                            score = if (deprecated) score - 1 else score,
                            content = mapOf(
                                "type" to type.name,
                                "field" to member.name,
                                "fieldType" to member.type,
                                "description" to abbreviate(member.description),
                                "deprecated" to member.deprecationReason,
                            ),
                        )
                    }
                }
            }
        }
        val sorted = matches.sortedWith(
            compareByDescending<Match> { it.score }
                .thenBy { if (it.content.containsKey("field")) 1 else 0 }
                .thenBy { it.content["type"] as String }
                .thenBy { it.content["field"] as String? ?: "" }
        )
        return mapOf(
            "matches" to sorted.take(limit).map { match -> match.content.filterValues { it != null } },
            "total" to sorted.size,
            "capped" to (sorted.size > limit),
        ).asJson()
    }

    /**
     * Score of a name and a description for the words, null when no word matches. Each word found in
     * the name counts more than one in the description only; an exact name counts most.
     */
    private fun score(words: List<String>, name: String, description: String?): Int? {
        val lowerName = name.lowercase()
        val lowerDescription = description?.lowercase() ?: ""
        val joined = words.joinToString("")
        var matched = 0
        var score = 0
        words.forEach { word ->
            when {
                lowerName.contains(word) -> {
                    matched++
                    score += 3
                }

                lowerDescription.contains(word) -> {
                    matched++
                    score += 1
                }
            }
        }
        // All the words together in the name: `promotion level` for `promotionLevels`
        if (words.size > 1 && lowerName.contains(joined)) {
            score += 3
        }
        if (lowerName == joined) {
            score += 4
        }
        return if (matched == 0) null else matched * 10 + score
    }

    private fun abbreviate(text: String?): String? =
        text?.takeIf { it.isNotBlank() }?.let {
            if (it.length <= MAX_DESCRIPTION) it else it.take(MAX_DESCRIPTION) + "..."
        }

    private class Match(
        val score: Int,
        val content: Map<String, Any?>,
    )

    companion object {
        private const val DEFAULT_LIMIT = 20
        private const val MAX_LIMIT = 50
        private const val MAX_DESCRIPTION = 300
        private val WORD_SEPARATOR = "[^a-zA-Z0-9]+".toRegex()
    }
}

/**
 * Describes one type of the GraphQL schema: its fields and their arguments, paged.
 */
@Component
class GraphQLDescribeTypeAITool(
    private val schemaReader: GraphQLSchemaReader,
) : AITool {

    override val name = "graphql_describe_type"

    override val description = """
        Describes one type of the GraphQL schema of Yontrack, to write a query with
        `graphql_run_query`: its kind and description, and its members - for an object or an
        interface, its `fields`, each with its `type` (as written in a query, `!` for non-null, `[]`
        for a list), its `description` and its `arguments`; for an input type, its `inputFields`; for
        an enum, its `enumValues`; for a union, its `possibleTypes`. Start a query from the `Query`
        type. A member with `deprecated` is going to be removed: never use it, use what its reason
        names. The members are paged (`offset`, `limit`): when `nextOffset` is there, call again with
        it as `offset` for the next page. Use `graphql_search_schema` when you do not know the name of
        the type.
    """.trimIndent()

    override val inputSchema: JsonNode = """
        {
            "type": "object",
            "properties": {
                "type": {
                    "type": "string",
                    "minLength": 1,
                    "description": "Name of the type, for example: Query, Project, Build"
                },
                "offset": {
                    "type": "integer",
                    "minimum": 0,
                    "description": "Index of the first member to return, 0 by default"
                },
                "limit": {
                    "type": "integer",
                    "minimum": 1,
                    "maximum": $MAX_LIMIT,
                    "description": "Maximum number of members to return, $DEFAULT_LIMIT by default"
                }
            },
            "required": ["type"],
            "additionalProperties": false
        }
    """.parseAsJson()

    override fun execute(input: JsonNode): JsonNode {
        val requested = input.path("type").asString()
        val offset = input.path("offset").takeIf { it.isInt }?.asInt() ?: 0
        val limit = input.path("limit").takeIf { it.isInt }?.asInt() ?: DEFAULT_LIMIT
        val type = findType(requested)

        val result = linkedMapOf<String, Any?>(
            "name" to type.name,
            "kind" to GraphQLSchemaReader.kind(type),
            "description" to type.description?.takeIf { it.isNotBlank() },
        )
        if (type is GraphQLObjectType) {
            result["interfaces"] = type.interfaces.map { it.name }.takeIf { it.isNotEmpty() }
        }
        when (type) {
            is GraphQLInterfaceType -> result["possibleTypes"] = schemaReader.schema.getImplementations(type)?.map { it.name } ?: emptyList<String>()
            is GraphQLUnionType -> result["possibleTypes"] = type.types.map { it.name }
        }
        val (key, members) = when (type) {
            is GraphQLFieldsContainer -> "fields" to type.fieldDefinitions.map { field(it) }
            is GraphQLInputObjectType -> "inputFields" to type.fieldDefinitions.map { inputField(it) }
            is GraphQLEnumType -> "enumValues" to type.values.map { enumValue(it) }
            else -> null to emptyList()
        }
        if (key != null) {
            val page = members.drop(offset).take(limit)
            result[key] = page
            result["totalFields"] = members.size
            result["offset"] = offset
            if (offset + page.size < members.size) {
                result["nextOffset"] = offset + page.size
            }
        }
        return result.filterValues { it != null }.asJson()
    }

    private fun findType(requested: String): GraphQLNamedType {
        // A type as written in a query, [Project!]!, is the type itself
        val name = requested.trim().trim('[', ']', '!', ' ')
        val types = schemaReader.types
        return types.firstOrNull { it.name == name }
            ?: types.firstOrNull { it.name.equals(name, ignoreCase = true) }
            ?: throw AIToolException(
                "No type named `$requested` in the schema." + similar(name, types).let {
                    if (it.isEmpty()) " Use `graphql_search_schema` to find one." else " Similar types: ${it.joinToString(", ")}."
                }
            )
    }

    private fun similar(name: String, types: List<GraphQLNamedType>): List<String> {
        val lower = name.lowercase()
        return types.map { it.name }
            .map { it to distance(lower, it.lowercase()) }
            .filter { (candidate, d) -> d <= 3 || candidate.lowercase().contains(lower) }
            .sortedBy { it.second }
            .take(10)
            .map { it.first }
    }

    /**
     * Levenshtein distance
     */
    private fun distance(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val current = IntArray(b.length + 1)
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(current[j - 1] + 1, previous[j] + 1, previous[j - 1] + cost)
            }
            previous = current
        }
        return previous[b.length]
    }

    private fun field(field: GraphQLFieldDefinition): Map<String, Any?> = mapOf(
        "name" to field.name,
        "type" to GraphQLSchemaReader.print(field.type),
        "description" to field.description?.takeIf { it.isNotBlank() },
        "deprecated" to field.takeIf { it.isDeprecated }?.let { GraphQLSchemaReader.deprecation(it.deprecationReason) },
        "arguments" to field.arguments.map { argument(it) }.takeIf { it.isNotEmpty() },
    ).filterValues { it != null }

    private fun argument(argument: GraphQLArgument): Map<String, Any?> = mapOf(
        "name" to argument.name,
        "type" to GraphQLSchemaReader.print(argument.type),
        "description" to argument.description?.takeIf { it.isNotBlank() },
        "defaultValue" to GraphQLSchemaReader.defaultValue(argument.argumentDefaultValue),
        "deprecated" to argument.takeIf { it.isDeprecated }?.let { GraphQLSchemaReader.deprecation(it.deprecationReason) },
    ).filterValues { it != null }

    private fun inputField(field: GraphQLInputObjectField): Map<String, Any?> = mapOf(
        "name" to field.name,
        "type" to GraphQLSchemaReader.print(field.type),
        "description" to field.description?.takeIf { it.isNotBlank() },
        "defaultValue" to GraphQLSchemaReader.defaultValue(field.inputFieldDefaultValue),
        "deprecated" to field.takeIf { it.isDeprecated }?.let { GraphQLSchemaReader.deprecation(it.deprecationReason) },
    ).filterValues { it != null }

    private fun enumValue(value: GraphQLEnumValueDefinition): Map<String, Any?> = mapOf(
        "name" to value.name,
        "description" to value.description?.takeIf { it.isNotBlank() },
        "deprecated" to value.takeIf { it.isDeprecated }?.let { GraphQLSchemaReader.deprecation(it.deprecationReason) },
    ).filterValues { it != null }

    companion object {
        private const val DEFAULT_LIMIT = 50
        private const val MAX_LIMIT = 100
    }
}
