package net.nemerosa.ontrack.extension.ai.tool

import com.networknt.schema.Schema
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SpecificationVersion
import net.nemerosa.ontrack.extension.ai.provider.AIToolDeclaration
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode

/**
 * The [write tools][AIWriteTool] contributed by the extensions.
 *
 * Checked at startup, as the [read tools][AIToolRegistry]: the names are valid and unique - among
 * the read tools as well - and the input schemas are valid JSON schemas.
 */
@Component
class AIWriteToolRegistry(
    tools: List<AIWriteTool>,
    readTools: AIToolRegistry,
) {

    private val index: Map<String, Pair<AIWriteTool, Schema>> = tools.associate { tool ->
        check(AIToolRegistry.NAME.matches(tool.name)) {
            "The name of the AI write tool ${tool::class.java.name} is not valid: `${tool.name}`. Expected: ${AIToolRegistry.NAME.pattern}"
        }
        check(readTools.findTool(tool.name) == null) {
            "The AI write tool `${tool.name}` has the name of a read tool"
        }
        val schema = try {
            SCHEMAS.getSchema(tool.inputSchema)
        } catch (any: Exception) {
            throw IllegalStateException("The input schema of the AI write tool `${tool.name}` is not valid", any)
        }
        tool.name to (tool to schema)
    }.also {
        check(it.size == tools.size) {
            "Several AI write tools have the same name: ${tools.groupBy { t -> t.name }.filterValues { l -> l.size > 1 }.keys}"
        }
    }

    /**
     * Gets a write tool by its name, null when there is none
     */
    fun findTool(name: String): AIWriteTool? = index[name]?.first

    /**
     * Declarations of write tools, as sent to the model by an assistant allowed to write (#2311).
     *
     * @param names Names of registered write tools
     */
    fun getDeclarations(names: List<String>): List<AIToolDeclaration> =
        names.mapNotNull { index[it]?.first }.map {
            AIToolDeclaration(name = it.name, description = it.description, inputSchema = it.inputSchema)
        }

    /**
     * Validates the input of a call against the schema of the tool.
     *
     * @return Messages of the problems, empty when the input is valid
     */
    fun validateInput(name: String, input: JsonNode): List<String> {
        val (_, schema) = index[name] ?: throw IllegalStateException("No AI write tool named `$name`")
        return schema.validate(input).map { it.message }
    }

    companion object {
        private val SCHEMAS = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
    }
}
