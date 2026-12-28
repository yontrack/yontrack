import {gql} from "graphql-request";
import {callGraphQL} from "@components/services/GraphQL";
import {CHAT_ASSISTANT} from "@components/extension/ai/chat/chatModel";
import {agentActionFields} from "@components/extension/ai/actions/agentActionsGraphQL";

/**
 * The calls of the AI chat (#2309). None of them throws: a refusal - a user error of a payload or
 * a GraphQL error - comes back as a `refusal`, the message the server words.
 */

const gqlBudget = `
    aiAssistantDailyBudget {
        budget
        used
        remaining
        exhausted
        resetsAt
    }
`

const gqlSession = gql`
    fragment ChatSession on AIAssistantSession {
        id
        model
        state
        turns
        title
        lastActivity
    }
`

const gqlSteps = `
    number
    turn
    kind
    text
    toolCalls {
        id
        name
        # A chart is the arguments of its call (#2310)
        arguments
    }
    toolResults {
        toolCallId
        name
        content
    }
    cap
    context {
        type
        id
    }
    # The change of a step (#2311)
    actionId
    agentAction {
        ${agentActionFields}
    }
`

const messageOf = (error) => error?.message ?? String(error)

const refusalOf = (payload) => payload?.errors?.[0]?.message

/**
 * What the chat starts from: the models, the daily budget, and - when given - a conversation of the
 * user, with its steps.
 *
 * @param sessionId Conversation to resume, if any
 * @return `{availability, budget, session}` - `session` being `null` when there is none, or when it
 *     no longer exists - or `{refusal}`
 */
export const loadChat = async (sessionId) => {
    try {
        const data = await callGraphQL({
            query: gql`
                query Chat($id: String!, $withSession: Boolean!) {
                    aiAssistant {
                        available
                        models
                        defaultModel
                        maxMessageLength
                        maxTurnsPerSession
                    }
                    ${gqlBudget}
                    aiAssistantSession(id: $id) @include(if: $withSession) {
                        ...ChatSession
                        steps {
                            ${gqlSteps}
                        }
                    }
                }
                ${gqlSession}
            `,
            variables: {id: sessionId ?? "", withSession: !!sessionId},
        })
        return {
            availability: data.aiAssistant,
            budget: data.aiAssistantDailyBudget,
            session: data.aiAssistantSession ?? null,
        }
    } catch (error) {
        return {refusal: messageOf(error)}
    }
}

/**
 * The conversations of the user, the most recently active first.
 *
 * @return `{sessions}` or `{refusal}`
 */
export const loadConversations = async () => {
    try {
        const data = await callGraphQL({
            query: gql`
                query ChatConversations {
                    aiAssistantSessions(assistant: "${CHAT_ASSISTANT}") {
                        ...ChatSession
                    }
                }
                ${gqlSession}
            `,
        })
        return {sessions: data.aiAssistantSessions ?? []}
    } catch (error) {
        return {refusal: messageOf(error)}
    }
}

/**
 * Starts a conversation - called with its first message.
 *
 * @param model Model of the conversation, the default one when null
 * @return `{session}` or `{refusal}`
 */
export const startConversation = async (model) => {
    try {
        const data = await callGraphQL({
            query: gql`
                mutation ChatStart($model: String) {
                    startAIAssistantSession(input: {assistant: "${CHAT_ASSISTANT}", model: $model}) {
                        errors {
                            message
                        }
                        session {
                            ...ChatSession
                        }
                    }
                }
                ${gqlSession}
            `,
            variables: {model: model ?? null},
        })
        const payload = data?.startAIAssistantSession
        const refusal = refusalOf(payload)
        if (refusal) return {refusal}
        return payload?.session ? {session: payload.session} : {refusal: "The server did not answer."}
    } catch (error) {
        return {refusal: messageOf(error)}
    }
}

/**
 * Sends a message, about the page the user is on, if any: a new turn, which runs on the server.
 *
 * @param context `{type, id}` of the page, or null
 * @return `{session}` - running - or `{refusal}`
 */
export const sendChatMessage = async (sessionId, text, context) => {
    try {
        const data = await callGraphQL({
            query: gql`
                mutation ChatSend($sessionId: String!, $text: String!, $context: AIAssistantSessionContextInput) {
                    sendAIAssistantMessage(input: {sessionId: $sessionId, text: $text, context: $context}) {
                        errors {
                            message
                        }
                        session {
                            ...ChatSession
                        }
                    }
                }
                ${gqlSession}
            `,
            variables: {sessionId, text, context: context ? {type: context.type, id: context.id} : null},
        })
        const payload = data?.sendAIAssistantMessage
        const refusal = refusalOf(payload)
        if (refusal) return {refusal}
        return payload?.session ? {session: payload.session} : {refusal: "The server did not answer."}
    } catch (error) {
        return {refusal: messageOf(error)}
    }
}

/**
 * The steps stored since the last one known, and the budget as it is now.
 *
 * @return `{session, budget}` - `session` being `null` when it no longer exists - or `{refusal}`
 */
export const pollConversation = async (sessionId, since) => {
    try {
        const data = await callGraphQL({
            query: gql`
                query ChatPoll($id: String!, $since: Int) {
                    aiAssistantSession(id: $id) {
                        ...ChatSession
                        steps(since: $since) {
                            ${gqlSteps}
                        }
                    }
                    ${gqlBudget}
                }
                ${gqlSession}
            `,
            variables: {id: sessionId, since},
        })
        return {session: data.aiAssistantSession ?? null, budget: data.aiAssistantDailyBudget}
    } catch (error) {
        return {refusal: messageOf(error)}
    }
}

/**
 * Deletes a conversation of the user.
 *
 * @return `{}` or `{refusal}`
 */
export const deleteConversation = async (sessionId) => {
    try {
        const data = await callGraphQL({
            query: gql`
                mutation ChatDelete($id: String!) {
                    deleteAIAssistantSession(input: {id: $id}) {
                        errors {
                            message
                        }
                    }
                }
            `,
            variables: {id: sessionId},
        })
        const refusal = refusalOf(data?.deleteAIAssistantSession)
        return refusal ? {refusal} : {}
    } catch (error) {
        return {refusal: messageOf(error)}
    }
}

/**
 * Name of the entity of a page, for the chip of the context.
 *
 * @param context `{type, id}`
 * @return The name, `null` when it cannot be read
 */
export const loadContextName = async (context) => {
    const queries = {
        PROJECT: `project(id: $id) { name }`,
        BRANCH: `branch(id: $id) { name }`,
        BUILD: `build(id: $id) { name displayName }`,
        PROMOTION_LEVEL: `promotionLevel(id: $id) { name }`,
        VALIDATION_STAMP: `validationStamp(id: $id) { name }`,
    }
    const field = queries[context?.type]
    if (!field) return null
    try {
        const data = await callGraphQL({
            query: `query ChatContextName($id: Int!) { entity: ${field} }`,
            variables: {id: Number(context.id)},
        })
        const entity = data?.entity
        if (!entity) return null
        return entity.displayName || entity.name || null
    } catch (ignored) {
        return null
    }
}

/**
 * The effective write mode of the user on the chat (#2311): `READ_ONLY`, `CONFIRM` or `AUTO`.
 *
 * @return `{mode}` or `{refusal}`
 */
export const loadChatMode = async () => {
    try {
        const data = await callGraphQL({
            query: gql`
                query ChatMode {
                    agentWriteModes {
                        channel
                        effectiveMode
                    }
                }
            `,
        })
        const chat = (data?.agentWriteModes ?? []).find(it => it.channel === 'CHAT')
        return {mode: chat?.effectiveMode ?? 'READ_ONLY'}
    } catch (error) {
        return {refusal: messageOf(error)}
    }
}
