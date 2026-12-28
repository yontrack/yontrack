import {proposalContent} from "@components/dashboards/designer/assistant/designerConversation";

/**
 * What the AI chat (#2309) shows, out of the pages, the links and the steps of its sessions.
 * Everything here is pure.
 */

/** ID of the chat assistant (`ChatAIAssistantDefinition.ID`) */
export const CHAT_ASSISTANT = "chat"

/** Full page of the chat */
export const CHAT_PAGE = "/ai/chat"

/**
 * Path of the full page, on a conversation or not.
 */
export const chatPagePath = (sessionId) => sessionId ? `${CHAT_PAGE}/${sessionId}` : CHAT_PAGE

/**
 * The pages about an entity, by their Next.js route, with the type of their context - the name of
 * the `ProjectEntityType` - and how the chip names it.
 */
export const ENTITY_PAGES = {
    "/project/[id]": {type: "PROJECT", label: "Project"},
    "/branch/[id]": {type: "BRANCH", label: "Branch"},
    "/build/[id]": {type: "BUILD", label: "Build"},
    "/promotionLevel/[id]": {type: "PROMOTION_LEVEL", label: "Promotion level"},
    "/validationStamp/[id]": {type: "VALIDATION_STAMP", label: "Validation stamp"},
}

/**
 * Label of the type of a context.
 */
export const contextTypeLabel = (type) =>
    Object.values(ENTITY_PAGES).find(it => it.type === type)?.label ?? type

/**
 * The entity of the current page, as the context of a message: `{type, id}`, or `null` when the
 * page is about no entity.
 *
 * @param router `{pathname, query}` of the Next.js router
 */
export const pageContext = (router) => {
    const page = router ? ENTITY_PAGES[router.pathname] : undefined
    const id = router?.query?.id
    if (!page || typeof id !== 'string' || !/^[1-9][0-9]*$/.test(id)) return null
    return {type: page.type, id}
}

/**
 * Where a link of a reply goes: `{internal: path}` for a page of Yontrack - a relative path, or an
 * absolute URL of this instance - `{external: url}` for an `https:` URL elsewhere, `null` for
 * anything else, which is not rendered as a link.
 *
 * @param href Link of the reply
 * @param origin Origin of the UI
 */
export const linkTarget = (href, origin) => {
    if (typeof href !== 'string' || !href) return null
    if (href.startsWith('/')) {
        // A protocol-relative URL is another host
        return href.startsWith('//') || href.startsWith('/\\') ? null : {internal: href}
    }
    let url
    try {
        url = new URL(href)
    } catch (ignored) {
        return null
    }
    if (origin && url.origin === origin) {
        return {internal: `${url.pathname}${url.search}${url.hash}`}
    }
    return url.protocol === 'https:' ? {external: url.href} : null
}

const DAY = 24 * 60 * 60 * 1000

const startOfDay = (date) => new Date(date.getFullYear(), date.getMonth(), date.getDate()).getTime()

// The times of the API are UTC, without zone
const parseUTC = (value) => new Date(/[zZ]|[+-]\d\d:?\d\d$/.test(value) ? value : `${value}Z`)

/**
 * The conversations by Today, Last 7 days and Older - by their last activity, in the local day of
 * the user - in their order, the empty groups left out.
 *
 * @param conversations Conversations, the most recently active first
 * @param now Now
 * @return `[{label, items}]`
 */
export const groupConversations = (conversations, now = new Date()) => {
    const today = startOfDay(now)
    const groups = [
        {label: "Today", items: []},
        {label: "Last 7 days", items: []},
        {label: "Older", items: []},
    ]
    ;(conversations ?? []).forEach(conversation => {
        const time = parseUTC(conversation.lastActivity).getTime()
        if (time >= today) {
            groups[0].items.push(conversation)
        } else if (time >= today - 7 * DAY) {
            groups[1].items.push(conversation)
        } else {
            groups[2].items.push(conversation)
        }
    })
    return groups.filter(group => group.items.length > 0)
}

/**
 * Whether a key event opens the chat: ⌘J or Ctrl+J, from anywhere.
 */
export const isChatShortcut = (event) =>
    !event.altKey && !event.shiftKey && (event.metaKey || event.ctrlKey) && event.key?.toLowerCase() === 'j'

/** Name of the tool drawing a chart (`RenderChartAITool.NAME`, #2310) */
export const RENDER_CHART_TOOL = "render_chart"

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
 * - `{key, kind: "user", text, context}` - a message of the user, with the page it was sent about;
 * - `{key, kind: "assistant", text}` - the text of a reply of the model, in Markdown;
 * - `{key, kind: "tools", running, calls}` - the tools a reply called, as one step line, each call
 *   `{id, name, status, message}`, `running` until its result is stored, then `done` or `failed`;
 * - `{key, kind: "chart", id, title, definition}` - a chart of the reply (#2310), after its step
 *   line: a `render_chart` call whose result says it is valid. Its `definition` -
 *   `{query, variables, view}` - is the arguments of the call: the data is never stored, the UI runs
 *   the query to show it;
 * - `{key, kind: "action", actionId, action}` - a change waiting for the approval of the user (#2311),
 *   its card offering Approve and Decline: the `agentAction` of a `PENDING_ACTION` step, null when it
 *   is no longer kept. Left out once the conversation has its outcome;
 * - `{key, kind: "outcome", actionId, action, auto}` - what became of a change: the outcome of a
 *   decision, first step of its follow-up turn, or a change made at once (`auto`, the tool results of
 *   the call carrying its action);
 * - `{key, kind: "error", text}` - a turn which failed;
 * - `{key, kind: "cap", text, cap}` - a turn stopped by a cap.
 *
 * @param steps Steps of the session, by turn, then by number
 */
export const chatItems = (steps) => {
    const results = new Map()
    ;(steps ?? [])
        .filter(step => step.kind === 'TOOL_RESULTS')
        .forEach(step => (step.toolResults ?? []).forEach(result => results.set(result.toolCallId, result)))

    // The actions whose outcome the conversation has
    const decided = new Set(
        (steps ?? []).filter(step => step.kind === 'ACTION_OUTCOME' && step.actionId).map(step => step.actionId)
    )

    const items = []
    ;(steps ?? []).forEach(step => {
        const key = String(step.number)
        switch (step.kind) {
            case 'USER_MESSAGE':
                items.push({key, kind: "user", text: step.text ?? "", context: step.context ?? null})
                break
            case 'MODEL_REPLY': {
                if (step.text && step.text.trim()) {
                    items.push({key, kind: "assistant", text: step.text})
                }
                const charts = []
                const calls = (step.toolCalls ?? []).map(call => {
                    const result = results.get(call.id)
                    const parsed = result ? parseResult(result.content) : null
                    let error = parsed?.error ?? null
                    const pending = !error && parsed?.status === 'pending'
                    if (result && !error && call.name === RENDER_CHART_TOOL) {
                        if (parsed?.valid === true) {
                            charts.push(chartItem(key, call))
                        } else {
                            error = "the chart was not valid"
                        }
                    }
                    return {
                        id: call.id,
                        name: call.name,
                        status: !result ? "running" : error ? "failed" : pending ? "pending" : "done",
                        message: error,
                    }
                })
                if (calls.length > 0) {
                    items.push({key: `${key}-tools`, kind: "tools", running: calls.some(it => it.status === 'running'), calls})
                }
                items.push(...charts)
                break
            }
            case 'PENDING_ACTION':
                if (!decided.has(step.actionId)) {
                    items.push({key, kind: "action", actionId: step.actionId, action: step.agentAction ?? null})
                }
                break
            case 'ACTION_OUTCOME':
                items.push({key, kind: "outcome", actionId: step.actionId, action: step.agentAction ?? null, auto: false})
                break
            case 'TOOL_RESULTS':
                // A change made at once (auto, #2311)
                if (step.actionId) {
                    items.push({key, kind: "outcome", actionId: step.actionId, action: step.agentAction ?? null, auto: true})
                }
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

const chartItem = (key, call) => ({
    key: `${key}-chart-${call.id}`,
    kind: "chart",
    id: call.id,
    title: call.arguments?.title ?? "",
    definition: proposalContent(call.arguments),
})

/**
 * The values a chart runs its query with: the defaults of its variables, by name.
 *
 * @param variables Variables of the chart
 */
export const chartValues = (variables) => {
    const values = {}
    ;(variables ?? []).forEach(variable => {
        values[variable.name] = variable.default ?? null
    })
    return values
}

/**
 * A chart saved as a widget: the content of a new draft of the user, named after its title.
 *
 * @param chart Chart item of `chatItems`
 */
export const chartWidgetContent = (chart) => ({
    name: chart.title,
    description: "",
    ...chart.definition,
})

/**
 * Whether a conversation has a change waiting for the approval of the user, not expired (#2311): its
 * outcome may come from elsewhere - the page of the agent actions - so the conversation is polled.
 *
 * @param items Items of `chatItems`
 * @param now Now, in milliseconds
 */
export const hasPendingAction = (items, now = Date.now()) =>
    (items ?? []).some(item =>
        item.kind === 'action' &&
        item.action?.status === 'PENDING' &&
        !isExpired(item.action, now)
    )

/**
 * Whether a pending action is past its expiry
 */
export const isExpired = (action, now = Date.now()) =>
    !!action?.expiresAt && parseUTC(action.expiresAt).getTime() <= now

/**
 * The arguments of a change, for a human: `[{name, value}]` in their order, a value which is not a
 * text written as JSON. The write tools take the names of the entities, never their IDs.
 */
export const actionArguments = (action) =>
    Object.entries(action?.arguments ?? {}).map(([name, value]) => ({
        name,
        value: typeof value === 'string' ? value : JSON.stringify(value),
    }))

/**
 * The write modes of the chat (#2311), as its badge shows them
 */
export const chatModeLabel = (mode) => {
    switch (mode) {
        case 'CONFIRM':
            return "Confirm changes"
        case 'AUTO':
            return "Auto changes"
        default:
            return "Read-only"
    }
}

/** Page where the user sets the write mode of the chat */
export const CHAT_MODE_PAGE = "/core/admin/userProfile"
