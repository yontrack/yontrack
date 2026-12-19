package net.nemerosa.ontrack.service.dashboards

import com.networknt.schema.Error
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SpecificationVersion
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionContent
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionProblem
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionProblemCode
import net.nemerosa.ontrack.model.dashboards.WidgetDefinitionValidator
import net.nemerosa.ontrack.model.dashboards.blocks.ViewSchema
import net.nemerosa.ontrack.model.dashboards.blocks.ViewSchemaService
import net.nemerosa.ontrack.model.dashboards.blocks.ViewTransform
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode

/**
 * Checks the view of a widget definition: it follows the aggregated schema of the views - which
 * covers the options of each block, the shape of the bindings and the JSON Pointers - and names
 * only blocks this instance knows.
 *
 * One rule of the views is not in the schema and is checked here: nothing follows a transform
 * which reduces the array to a number.
 *
 * Whether `$item` has a current item to read is **not** checked: a block displaying an array sets
 * the current item for the blocks it holds, which only its description says.
 */
@Component
class WidgetDefinitionViewValidator(
    private val viewSchemaService: ViewSchemaService,
) : WidgetDefinitionValidator {

    override fun validate(content: WidgetDefinitionContent): List<WidgetDefinitionProblem> {
        val view = content.view
        if (view.isNull || view.isMissingNode) {
            return listOf(
                WidgetDefinitionProblem(
                    location = WidgetDefinitionProblem.VIEW,
                    code = WidgetDefinitionProblemCode.VIEW_REQUIRED,
                    message = "A widget definition needs a view.",
                )
            )
        }
        // The schema changes with the registered blocks: nothing of it is kept between two calls
        val errors = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
            .getSchema(viewSchemaService.getViewSchema())
            .validate(view)
            .map { SchemaError(it) }
        return (relevant(errors).map { it.toProblem() } + transformOrder(view, WidgetDefinitionProblem.VIEW))
            .distinct()
    }

    /**
     * A schema reports the failure of every alternative of a choice. Only the errors of the
     * alternative the author meant are worth showing:
     *
     * * an option is a literal or a binding: a JSON object was meant as a binding, anything else
     *   as a literal;
     * * a formatter or a transform is chosen by its `type`: the alternatives of the other types
     *   are left out.
     */
    private fun relevant(errors: List<SchemaError>): List<SchemaError> {
        // Alternatives of a choice by type which are not the one of the type that was written
        val otherTypes = errors.mapNotNull { error ->
            TYPE_ALTERNATIVE.matchEntire(error.evaluationPath)
                ?.takeIf { error.keyword == "const" && error.location.endsWith("/type") }
                ?.let { Alternative(path = it.groupValues[1], location = error.location.removeSuffix("/type")) }
        }.toSet()
        val kept = errors.filter { error ->
            val literalForBinding = error.keyword == "type" &&
                    error.evaluationPath.endsWith("/anyOf/0/type") &&
                    error.node?.isObject == true
            val bindingForLiteral = BINDING_KEYWORD.matches(error.evaluationPath) &&
                    error.node?.isObject != true
            // What an alternative requires is said by the summary of the choice
            val required = error.keyword == "required" && ALTERNATIVE_REQUIRED.matches(error.evaluationPath)
            !literalForBinding && !bindingForLiteral && !required && otherTypes.none { it.holds(error) }
        }
        // The summary of a choice says nothing more than the errors of its alternative
        return kept.filter { error ->
            error.keyword != "oneOf" || kept.none {
                it !== error &&
                        it.evaluationPath.startsWith(error.evaluationPath + "/") &&
                        it.location.startsWith(error.location)
            }
        }
    }

    /**
     * Problems of the transforms which follow a `count` or a `sum`, anywhere in the view.
     */
    private fun transformOrder(node: JsonNode, location: String): List<WidgetDefinitionProblem> {
        val problems = mutableListOf<WidgetDefinitionProblem>()
        if (node.isObject) {
            val transforms = node.get("transforms")
            if (transforms != null && transforms.isArray && (node.has("\$path") || node.has("\$item"))) {
                val types: List<String> = transforms.values().map { it.path("type").asString("") }
                val reducer = types.indexOfFirst { it in REDUCERS }
                if (reducer >= 0 && reducer < types.size - 1) {
                    problems += WidgetDefinitionProblem(
                        location = "$location/transforms/${reducer + 1}",
                        code = WidgetDefinitionProblemCode.VIEW_TRANSFORM_ORDER,
                        message = "The \"${types[reducer]}\" transform reduces the array to a number: " +
                                "no transform can follow it, only a format.",
                    )
                }
            }
            node.properties().forEach { (name, child) ->
                problems += transformOrder(child, "$location/${escape(name)}")
            }
        } else if (node.isArray) {
            node.values().forEachIndexed { index, child ->
                problems += transformOrder(child, "$location/$index")
            }
        }
        return problems
    }

    private fun escape(token: String) = token.replace("~", "~0").replace("/", "~1")

    /**
     * An alternative of a choice by type, for the object at a location.
     */
    private data class Alternative(
        val path: String,
        val location: String,
    ) {
        fun holds(error: SchemaError) =
            (error.evaluationPath == path || error.evaluationPath.startsWith("$path/")) &&
                    (error.location == location || error.location.startsWith("$location/"))
    }

    private class SchemaError(private val error: Error) {
        val keyword: String? = error.keyword
        val location: String = error.instanceLocation.toString()
        val evaluationPath: String = error.evaluationPath.toString()
        val node: JsonNode? = error.instanceNode
        private val schemaLocation: String = error.schemaLocation.toString()

        fun toProblem(): WidgetDefinitionProblem {
            val at = WidgetDefinitionProblem.VIEW + location
            return when {
                // The type of a block is one of the registered keys
                keyword == "enum" && evaluationPath.endsWith(BLOCK_TYPE) -> unknownBlock(at, node)
                // No block is registered at all: nothing is a block
                keyword == "not" && node?.path("type")?.isString == true ->
                    unknownBlock("$at/type", node.path("type"))

                keyword == "pattern" -> WidgetDefinitionProblem(
                    location = at,
                    code = WidgetDefinitionProblemCode.VIEW_POINTER,
                    message = "${node ?: ""} is not a well-formed JSON Pointer: it is empty, or a sequence " +
                            "of /tokens as in /projects/0/name, with ~0 for ~ and ~1 for /.",
                )

                keyword == "oneOf" && def(ViewSchema.DEF_BINDING) -> invalid(
                    at, "A binding has exactly one of \$path and \$item."
                )

                keyword == "oneOf" && (def(ViewSchema.DEF_FORMATTER) || def(ViewSchema.DEF_TRANSFORM)) -> {
                    val what = if (def(ViewSchema.DEF_FORMATTER)) "formatter" else "transform"
                    val type = node?.path("type")
                    invalid(
                        at,
                        if (type != null && !type.isMissingNode) "Unknown type of $what: $type." else "A $what needs a type."
                    )
                }

                else -> WidgetDefinitionProblem(
                    location = at,
                    code = WidgetDefinitionProblemCode.VIEW_INVALID,
                    message = error.message.replaceFirstChar { it.uppercase() },
                )
            }
        }

        private fun def(name: String) = schemaLocation.contains("/\$defs/$name/")

        private fun invalid(at: String, message: String) = WidgetDefinitionProblem(
            location = at,
            code = WidgetDefinitionProblemCode.VIEW_INVALID,
            message = message,
        )

        private fun unknownBlock(at: String, type: JsonNode?) = WidgetDefinitionProblem(
            location = at,
            code = WidgetDefinitionProblemCode.VIEW_UNKNOWN_BLOCK,
            message = "Unknown type of block: ${type ?: ""}.",
        )
    }

    companion object {
        /**
         * Evaluation path of the `type` of an alternative of a choice by type
         */
        private val TYPE_ALTERNATIVE = "(.*/oneOf/\\d+)/properties/type/const".toRegex()

        /**
         * Evaluation path of a keyword of the binding itself, where an option is a literal or a
         * binding
         */
        private val BINDING_KEYWORD = Regex(".*/anyOf/1/" + Regex.escape("\$ref") + "/[^/]+")

        /**
         * Evaluation path of what an alternative of a choice requires
         */
        private val ALTERNATIVE_REQUIRED = ".*/oneOf/\\d+/required".toRegex()

        /**
         * End of the evaluation path of the `type` of a block
         */
        private const val BLOCK_TYPE = "/properties/type/enum"

        /**
         * Transforms which reduce an array to a number
         */
        private val REDUCERS = setOf(ViewTransform.COUNT.key, ViewTransform.SUM.key)
    }

}
