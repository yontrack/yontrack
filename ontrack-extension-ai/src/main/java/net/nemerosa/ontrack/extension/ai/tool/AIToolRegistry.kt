package net.nemerosa.ontrack.extension.ai.tool

import com.networknt.schema.Schema
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SpecificationVersion
import net.nemerosa.ontrack.extension.ai.provider.AIToolDeclaration
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode

/**
 * The [tools][AITool] contributed by the extensions.
 *
 * Checked at startup: the names are valid and unique, and the input schemas are valid JSON schemas.
 * The compiled schemas are kept: they come from the code, the same on every replica.
 */
@Component
class AIToolRegistry(
    tools: List<AITool>,
) {

    private val index: Map<String, RegisteredTool> = tools.associate { tool ->
        check(NAME.matches(tool.name)) {
            "The name of the AI tool ${tool::class.java.name} is not valid: `${tool.name}`. Expected: ${NAME.pattern}"
        }
        val schema = try {
            SCHEMAS.getSchema(tool.inputSchema)
        } catch (any: Exception) {
            throw IllegalStateException("The input schema of the AI tool `${tool.name}` is not valid", any)
        }
        tool.name to RegisteredTool(tool, schema)
    }.also {
        check(it.size == tools.size) {
            "Several AI tools have the same name: ${tools.groupBy { t -> t.name }.filterValues { l -> l.size > 1 }.keys}"
        }
    }

    /**
     * Gets a tool by its name.
     *
     * @return The tool, or null when no tool has this name
     */
    fun findTool(name: String): AITool? = index[name]?.tool

    /**
     * Declarations of tools, as sent to the model.
     *
     * @param names Names of registered tools
     */
    fun getDeclarations(names: List<String>): List<AIToolDeclaration> =
        names.mapNotNull { index[it]?.tool }.map {
            AIToolDeclaration(name = it.name, description = it.description, inputSchema = it.inputSchema)
        }

    /**
     * Validates the input of a call against the schema of the tool.
     *
     * @param name Name of a registered tool
     * @param input Input of the call
     * @return Messages of the problems, empty when the input is valid
     */
    fun validateInput(name: String, input: JsonNode): List<String> {
        val registered = index[name] ?: throw IllegalStateException("No AI tool named `$name`")
        return registered.schema.validate(input).map { it.message }
    }

    private class RegisteredTool(
        val tool: AITool,
        val schema: Schema,
    )

    companion object {
        /**
         * What the providers accept as the name of a tool
         */
        val NAME = "^[a-zA-Z0-9_-]{1,64}$".toRegex()

        private val SCHEMAS = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
    }
}
