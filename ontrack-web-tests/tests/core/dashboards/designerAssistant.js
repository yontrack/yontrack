/**
 * A scripted widget-designer assistant, answering the assistant calls of the designer page in
 * the browser - everything else, the drafts, their checks and their publication included, goes to
 * Yontrack.
 *
 * The test stack runs the assistant itself, on the `mock` provider (#2255), and
 * `widgetDesignerAssistantMockProvider.spec.js` goes through it. This stand-in is for the states a
 * shared instance does not reach on demand - a session gone with the retention, a provider failing,
 * a budget nearly used up. It answers with the shapes of `extension-ai.graphqls` and behaves as the
 * engine does: one session per draft, started by the first message (#2265), a turn stored step
 * after step and polled, the expiry of a conversation recorded until a session starts again.
 *
 * @param page Playwright page
 * @param models Models the user may choose from - the first one is the default
 * @param budget Daily token budget: `{budget, used}`
 * @param turns One entry per turn, the steps stored after the message of the user, each one
 * revealed by one poll: `{kind, text, toolCalls, toolResults, inputTokens, outputTokens, cap}`
 * @return The assistant: its `sessions` by ID, the `messages` the user sent, the number of `starts()`
 * of a session, and `expire(draftId)`, which deletes the session of a draft, as the retention does
 */
export const mockDesignerAssistant = async (page, {
    models = ["mock-model"],
    budget = {budget: 2000000, used: 0},
    turns = [],
} = {}) => {

    const sessions = new Map()
    const messages = []
    // Drafts whose conversation expired, as the retention records it
    const expired = new Set()
    let starts = 0
    const usage = {...budget}
    let counter = 0

    const now = () => new Date().toISOString().substring(0, 19)

    const dailyBudget = () => {
        const remaining = Math.max(0, usage.budget - usage.used)
        return {
            budget: usage.budget,
            used: usage.used,
            remaining,
            exhausted: remaining <= 0,
            resetsAt: new Date(new Date().setUTCHours(24, 0, 0, 0)).toISOString().substring(0, 19),
        }
    }

    const sessionNode = (session, since = 0) => ({
        id: session.id,
        assistant: "widget-designer",
        model: session.model,
        state: session.pending.length > 0 ? "RUNNING" : "IDLE",
        turns: session.turn,
        context: session.context,
        steps: session.steps.filter(step => step.number > (since ?? 0)),
    })

    const addStep = (session, fields) => {
        const step = {
            number: session.steps.length + 1,
            turn: session.turn,
            kind: fields.kind,
            timestamp: now(),
            text: fields.text ?? null,
            toolCalls: fields.toolCalls ?? [],
            toolResults: (fields.toolResults ?? []).map(result => ({
                toolCallId: result.toolCallId,
                name: result.name,
                content: typeof result.content === 'string' ? result.content : JSON.stringify(result.content),
            })),
            inputTokens: fields.inputTokens ?? 0,
            outputTokens: fields.outputTokens ?? 0,
            cap: fields.cap ?? null,
        }
        usage.used += step.inputTokens + step.outputTokens
        session.steps.push(step)
    }

    const findByContext = (context) =>
        [...sessions.values()].find(it => it.context.type === context.type && it.context.id === context.id)

    const answers = {
        DesignerAssistant: ({context}) => ({
            aiAssistant: {available: true, models, defaultModel: models[0], maxTurnsPerSession: 50},
            aiAssistantDailyBudget: dailyBudget(),
            aiAssistantSessions: [findByContext(context)].filter(it => it).map(it => sessionNode(it)),
            aiAssistantExpiredSession: expired.has(context.id),
        }),
        DesignerAssistantStart: ({model, context}) => {
            starts++
            expired.delete(context.id)
            const existing = findByContext(context)
            if (existing) {
                return {startAIAssistantSession: {errors: null, session: sessionNode(existing)}}
            }
            const session = {
                id: `session-${++counter}`,
                model: model ?? models[0],
                context,
                turn: 0,
                steps: [],
                pending: [],
            }
            sessions.set(session.id, session)
            return {startAIAssistantSession: {errors: null, session: sessionNode(session)}}
        },
        DesignerAssistantSend: ({sessionId, text}) => {
            const session = sessions.get(sessionId)
            if (!session) {
                return {sendAIAssistantMessage: {errors: [{message: `No assistant session found with ID ${sessionId}.`}], session: null}}
            }
            messages.push(text)
            session.turn++
            addStep(session, {kind: "USER_MESSAGE", text})
            const script = turns[session.turn - 1] ?? [{kind: "ERROR", text: "The script of the assistant has no more replies."}]
            session.pending.push(...script)
            return {sendAIAssistantMessage: {errors: null, session: {...sessionNode(session), state: "RUNNING", steps: []}}}
        },
        DesignerAssistantPoll: ({id, since}) => {
            const session = sessions.get(id)
            if (session && session.pending.length > 0) {
                addStep(session, session.pending.shift())
            }
            return {
                aiAssistantSession: session ? sessionNode(session, since) : null,
                aiAssistantDailyBudget: dailyBudget(),
            }
        },
        DesignerAssistantDelete: ({id}) => {
            sessions.delete(id)
            return {deleteAIAssistantSession: {errors: null}}
        },
    }

    await page.route('**/api/protected/graphql', async route => {
        const request = route.request().postDataJSON()
        const operation = request?.query?.match(/(?:query|mutation)\s+(\w+)/)?.[1]
        if (operation === 'UserContext') {
            // The user may use the assistant
            const response = await route.fetch()
            const json = await response.json()
            json.authorizations = [
                ...json.authorizations.filter(it => it.name !== 'assistant'),
                {name: "assistant", action: "use", authorized: true},
            ]
            await route.fulfill({response, json})
        } else if (answers[operation]) {
            await route.fulfill({json: answers[operation](request.variables ?? {})})
        } else {
            await route.continue()
        }
    })

    return {
        sessions,
        messages,
        starts: () => starts,
        expire: (draftId) => {
            const session = findByContext({type: "widget-definition-draft", id: draftId})
            if (session) {
                sessions.delete(session.id)
                if (session.turn > 0) expired.add(draftId)
            }
        },
    }
}

/**
 * A reply of the model calling some tools.
 */
export const reply = (text, ...toolCalls) => ({kind: "MODEL_REPLY", text, toolCalls, inputTokens: 1000, outputTokens: 200})

/**
 * Results of tool calls: `[id, name, content]`.
 */
export const results = (...list) => ({
    kind: "TOOL_RESULTS",
    toolResults: list.map(([toolCallId, name, content]) => ({toolCallId, name, content})),
})
