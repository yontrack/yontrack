import {gql} from "graphql-request";
import {callGraphQL} from "@components/services/GraphQL";
import {DRAFT_CONTEXT_TYPE, WIDGET_DESIGNER_ASSISTANT} from "@components/dashboards/designer/assistant/designerConversation";

/**
 * The calls of the conversation area of the designer. None of them throws: a refusal - a user
 * error of a payload or a GraphQL error - comes back as a `refusal`, the message the server words.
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
    fragment DesignerAssistantSession on AIAssistantSession {
        id
        model
        state
        turns
    }
`

const gqlSteps = `
    number
    turn
    kind
    timestamp
    text
    toolCalls {
        id
        name
        arguments
    }
    toolResults {
        toolCallId
        name
        content
    }
    inputTokens
    outputTokens
    cap
`

const messageOf = (error) => error?.message ?? String(error)

const draftContext = (draftId) => ({type: DRAFT_CONTEXT_TYPE, id: draftId})

const refusalOf = (payload) => payload?.errors?.[0]?.message

/**
 * What the conversation starts from: the models, the daily budget, the session of the user about
 * the draft, with its steps, if there is one, and whether a previous one expired.
 *
 * @return `{availability, budget, session, expired}` - `availability` carrying the models and the
 *     maximum length of a message, `session` being `null` when there is none, `expired` true when a
 *     conversation about the draft was deleted after a time without activity (#2265) - or `{refusal}`
 */
export const loadAssistant = async (draftId) => {
    try {
        const data = await callGraphQL({
            query: gql`
                query DesignerAssistant($context: AIAssistantSessionContextInput!) {
                    aiAssistant {
                        available
                        models
                        defaultModel
                        maxMessageLength
                        maxTurnsPerSession
                    }
                    ${gqlBudget}
                    aiAssistantSessions(context: $context) {
                        ...DesignerAssistantSession
                        steps {
                            ${gqlSteps}
                        }
                    }
                    aiAssistantExpiredSession(context: $context)
                }
                ${gqlSession}
            `,
            variables: {context: draftContext(draftId)},
        })
        return {
            availability: data.aiAssistant,
            budget: data.aiAssistantDailyBudget,
            session: data.aiAssistantSessions?.[0] ?? null,
            expired: data.aiAssistantExpiredSession === true,
        }
    } catch (error) {
        return {refusal: messageOf(error)}
    }
}

/**
 * Starts the session about the draft - or gets it back, there being one per draft. Called with the
 * first message only (#2265).
 *
 * @param model Model of the session, the default one when null
 * @return `{session}` - with no steps - or `{refusal}`
 */
export const startSession = async (draftId, model) => {
    try {
        const data = await callGraphQL({
            query: gql`
                mutation DesignerAssistantStart($model: String, $context: AIAssistantSessionContextInput!) {
                    startAIAssistantSession(input: {assistant: "${WIDGET_DESIGNER_ASSISTANT}", model: $model, context: $context}) {
                        errors {
                            message
                        }
                        session {
                            ...DesignerAssistantSession
                        }
                    }
                }
                ${gqlSession}
            `,
            variables: {model: model ?? null, context: draftContext(draftId)},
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
 * Sends a message: a new turn, which runs on the server.
 *
 * @return `{session}` - running - or `{refusal}`
 */
export const sendMessage = async (sessionId, text) => {
    try {
        const data = await callGraphQL({
            query: gql`
                mutation DesignerAssistantSend($sessionId: String!, $text: String!) {
                    sendAIAssistantMessage(input: {sessionId: $sessionId, text: $text}) {
                        errors {
                            message
                        }
                        session {
                            ...DesignerAssistantSession
                        }
                    }
                }
                ${gqlSession}
            `,
            variables: {sessionId, text},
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
 * @param since Number of the last step known
 * @return `{session, budget}` - `session` being `null` when it no longer exists, with only the
 * new steps - or `{refusal}`
 */
export const pollSession = async (sessionId, since) => {
    try {
        const data = await callGraphQL({
            query: gql`
                query DesignerAssistantPoll($id: String!, $since: Int) {
                    aiAssistantSession(id: $id) {
                        ...DesignerAssistantSession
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
 * Deletes a session: before its first turn, to change its model, or to start a new conversation
 * about the draft - started with the next message.
 *
 * @return `{}` or `{refusal}`
 */
export const deleteSession = async (sessionId) => {
    try {
        const data = await callGraphQL({
            query: gql`
                mutation DesignerAssistantDelete($id: String!) {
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
