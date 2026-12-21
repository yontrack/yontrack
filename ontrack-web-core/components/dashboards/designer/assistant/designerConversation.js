/**
 * What the conversation area of the designer shows, out of the steps of an assistant session, as
 * they are stored (`AIAssistantSessionStep`). Everything here is pure.
 *
 * A proposal is never in the result of its call: it is the `arguments` of the
 * `widget_propose_definition` call of a `MODEL_REPLY` step, valid when the result of that call - in
 * a `TOOL_RESULTS` step, paired by the ID of the call - says `{"valid": true}`.
 */

/** ID of the widget-designer assistant */
export const WIDGET_DESIGNER_ASSISTANT = "widget-designer"

/** Type of the context of a session about a draft */
export const DRAFT_CONTEXT_TYPE = "widget-definition-draft"

/** Name of the tool through which the assistant proposes a definition */
export const PROPOSE_TOOL = "widget_propose_definition"

const byTurnThenNumber = (a, b) => (a.turn - b.turn) || (a.number - b.number)

/**
 * The steps known so far, with the new ones a poll got: each step once, by turn, then by number.
 */
export const mergeSteps = (steps, newSteps) => {
    const byNumber = new Map()
    ;(steps ?? []).forEach(step => byNumber.set(step.number, step))
    ;(newSteps ?? []).forEach(step => byNumber.set(step.number, step))
    return [...byNumber.values()].sort(byTurnThenNumber)
}

/**
 * Number of the last step known, `0` for none: what the next poll asks the steps after.
 */
export const lastStepNumber = (steps) =>
    (steps ?? []).reduce((max, step) => Math.max(max, step.number), 0)

/**
 * Whether the user sent anything in the session: from then on, its model is set.
 */
export const hasTurn = (steps) =>
    (steps ?? []).some(step => step.kind === 'USER_MESSAGE')

/** Cap on the number of turns of a session */
export const TURNS_CAP = "TURNS_PER_SESSION"

/**
 * The message refused by the cap on the turns of the session - the message of the turn stopped by
 * the last `TURNS_PER_SESSION` cap - or `null` when the cap was not reached.
 */
export const refusedByTurnsCap = (steps) => {
    const cap = (steps ?? []).filter(step => step.kind === 'CAP_REACHED' && step.cap === TURNS_CAP).pop()
    if (!cap) return null
    return (steps ?? []).find(step => step.kind === 'USER_MESSAGE' && step.turn === cap.turn)?.text ?? ""
}

/** The area warns of the turns left once there are this many or fewer */
export const TURNS_LEFT_WARNING = 5

/**
 * Number of turns the session has left before its cap, `null` when it is not known. Never negative.
 *
 * @param turns Number of turns of the session
 * @param maxTurns Maximum number of turns of a session
 */
export const turnsLeft = (turns, maxTurns) =>
    typeof turns === 'number' && typeof maxTurns === 'number' ? Math.max(0, maxTurns - turns) : null

const words = (value) => typeof value === 'string' ? value.toLowerCase().replaceAll('_', ' ') : null

/**
 * A short summary of a call to a tool, for the user.
 */
export const toolSummary = (name, args) => {
    const input = args ?? {}
    switch (name) {
        case "widget_list_blocks": {
            const types = Array.isArray(input.types) ? input.types.filter(it => typeof it === 'string') : []
            if (types.length === 0) {
                return "Lists the blocks a view can use"
            }
            const shown = types.slice(0, 3).join(", ")
            return types.length > 3
                ? `Describes the blocks ${shown} and ${types.length - 3} more`
                : `Describes the blocks ${shown}`
        }
        case "graphql_search_schema":
            return input.query ? `Searches the GraphQL schema for "${input.query}"` : "Searches the GraphQL schema"
        case "graphql_describe_type":
            return input.type ? `Describes the GraphQL type ${input.type}` : "Describes a GraphQL type"
        case "yontrack_lookup_entity":
            return input.type && input.name
                ? `Looks up the ${words(input.type)} "${input.name}"`
                : "Looks up an entity"
        case "graphql_run_query":
            return "Runs a GraphQL query"
        case PROPOSE_TOOL:
            return "Proposes a widget definition"
        default:
            return `Calls ${name}`
    }
}

const variableOf = (variable) => ({
    name: variable.name,
    label: variable.label,
    type: variable.type,
    required: variable.required === true,
    default: variable.default ?? null,
    choices: variable.choices ?? null,
    targets: variable.targets
        ? {
            project: variable.targets.project ?? null,
            branch: variable.targets.branch ?? null,
            name: variable.targets.name ?? null,
        }
        : null,
})

/**
 * The content of a proposal - the arguments of its call - as the draft takes it: the query, the
 * variables and the view. The name and the description stay the user's.
 */
export const proposalContent = (args) => ({
    query: args?.query ?? "",
    variables: (args?.variables ?? []).map(variableOf),
    view: args?.view ?? null,
})

const parseResult = (content) => {
    try {
        const json = JSON.parse(content)
        return json && typeof json === 'object' ? json : null
    } catch (ignored) {
        return null
    }
}

/**
 * The items of the conversation, in order:
 *
 * - `{key, kind: "user", text}` - a message of the user;
 * - `{key, kind: "assistant", text}` - the text of a reply of the model;
 * - `{key, kind: "tool", name, summary, status, message}` - a call to a tool, `running` until its
 *   result is stored, then `done` or `failed` (`message` being the error);
 * - `{key, kind: "proposal", id, status, proposal, problems}` - a proposed definition, `checking`
 *   until its result is stored, then `valid` or `invalid` (with its `problems`);
 * - `{key, kind: "error", text}` - a turn which failed;
 * - `{key, kind: "cap", text, cap}` - a turn stopped by a cap.
 *
 * @param steps Steps of the session, by turn, then by number
 */
export const conversationItems = (steps) => {
    const results = new Map()
    ;(steps ?? [])
        .filter(step => step.kind === 'TOOL_RESULTS')
        .forEach(step => step.toolResults.forEach(result => results.set(result.toolCallId, result)))

    const items = []
    ;(steps ?? []).forEach(step => {
        const key = String(step.number)
        switch (step.kind) {
            case 'USER_MESSAGE':
                items.push({key, kind: "user", text: step.text ?? ""})
                break
            case 'MODEL_REPLY':
                if (step.text && step.text.trim()) {
                    items.push({key, kind: "assistant", text: step.text})
                }
                ;(step.toolCalls ?? []).forEach(call => {
                    const result = results.get(call.id)
                    const parsed = result ? parseResult(result.content) : null
                    const callKey = `${key}-${call.id}`
                    if (call.name === PROPOSE_TOOL) {
                        items.push({
                            key: callKey,
                            kind: "proposal",
                            id: call.id,
                            status: !result ? "checking" : parsed?.valid === true ? "valid" : "invalid",
                            proposal: proposalContent(call.arguments),
                            problems: parsed?.problems ?? [],
                        })
                    } else {
                        const error = parsed?.error ?? null
                        items.push({
                            key: callKey,
                            kind: "tool",
                            name: call.name,
                            summary: toolSummary(call.name, call.arguments),
                            status: !result ? "running" : error ? "failed" : "done",
                            message: error,
                        })
                    }
                })
                break
            case 'ERROR':
                items.push({key, kind: "error", text: step.text ?? "The turn failed."})
                break
            case 'CAP_REACHED':
                items.push({key, kind: "cap", text: step.text ?? "A limit of the assistant was reached.", cap: step.cap})
                break
            default:
                break
        }
    })
    return items
}
