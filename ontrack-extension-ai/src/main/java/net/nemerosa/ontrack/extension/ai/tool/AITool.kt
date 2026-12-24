package net.nemerosa.ontrack.extension.ai.tool

import net.nemerosa.ontrack.model.exceptions.InputException
import tools.jackson.databind.JsonNode

/**
 * Tool an AI assistant may call: what an extension contributes, as a Spring bean, so that the
 * model can read Yontrack data (ADR 0025). The engine knows no tool: an
 * [assistant definition][net.nemerosa.ontrack.extension.ai.session.AIAssistantDefinition] lists, by
 * name, the tools it uses.
 *
 * **A tool is read-only by contract, and cannot opt out.** The engine always runs it as the owner of
 * the session, narrowed to read-only
 * ([SecurityService.asReadOnly][net.nemerosa.ontrack.model.security.SecurityService.asReadOnly]): a
 * write through the services is refused, and the refusal is returned to the model as the result of
 * the call. A tool never widens what it runs as - no `asAdmin` to write, no system account.
 *
 * The input of a call is validated against [inputSchema] before [execute] is called: a tool gets
 * only inputs which follow its schema.
 *
 * A call is given `ontrack.config.extension.ai.tool-timeout` to answer, on a thread of its own: past
 * it, the thread is interrupted and the call abandoned, the model being told the tool did not
 * answer in time. A tool waiting on something should let an interruption stop it.
 *
 * What a tool returns is sent to the model provider - real Yontrack data - after being truncated to
 * `ontrack.config.extension.ai.tool-result-max-size` characters, and stored with the session.
 */
interface AITool {

    /**
     * Unique name of the tool, as the model calls it: 1 to 64 letters, digits, `_` or `-` (the
     * constraint of the providers). Prefix it with the extension, as in `widget_list_blocks`.
     */
    val name: String

    /**
     * What the tool does and when to call it, for the model.
     */
    val description: String

    /**
     * JSON schema (draft 2020-12) of the input of the tool: a JSON object.
     */
    val inputSchema: JsonNode

    /**
     * Runs the tool.
     *
     * @param input Input given by the model, valid against [inputSchema]
     * @return Result of the tool, as JSON
     * @throws AIToolException To tell the model why the call failed: its message is returned to the
     * model. The message of any other [net.nemerosa.ontrack.common.BaseException], or of an access
     * refusal, is returned as well; any other exception is logged, and the model only learns that
     * the call failed.
     */
    fun execute(input: JsonNode): JsonNode
}

/**
 * A tool failed, for a reason the model is told.
 */
open class AIToolException(message: String) : InputException(message)
