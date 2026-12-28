import {gql} from "graphql-request";

/**
 * The GraphQL of the agent actions (#2305), shared by the desktop pages and the mobile screen.
 */

export const agentActionFields = `
    id
    channel
    tool
    arguments
    summary
    clientName
    agentSession
    agentSessionLink
    status
    created
    expiresAt
    decided
    decidedBy
    executed
    result
    error
    account
    accountName
    agent
    owner
    project
`

export const agentActionsSummaryQuery = gql`
    query AgentActionsSummary {
        agentActionsSummary {
            available
            pendingCount
        }
    }
`

export const pendingAgentActionsQuery = gql`
    query PendingAgentActions {
        pendingAgentActions {
            ${agentActionFields}
        }
    }
`

export const agentActionsHistoryQuery = gql`
    query AgentActionsHistory($status: AgentActionStatus) {
        agentActionsHistory(status: $status) {
            ${agentActionFields}
        }
    }
`

export const agentActionsAuditQuery = gql`
    query AgentActionsAudit(
        $offset: Int!,
        $size: Int!,
        $owner: String,
        $agent: String,
        $status: AgentActionStatus,
        $project: String,
    ) {
        agentActionsAudit(
            filter: {owner: $owner, agent: $agent, status: $status, project: $project},
            offset: $offset,
            size: $size,
        ) {
            pageInfo {
                totalSize
                nextPage {
                    offset
                    size
                }
            }
            pageItems {
                ${agentActionFields}
            }
        }
    }
`

export const approveAgentActionMutation = gql`
    mutation ApproveAgentAction($id: String!) {
        approveAgentAction(input: {id: $id}) {
            errors {
                message
            }
            action {
                id
                status
                error
            }
        }
    }
`

export const rejectAgentActionMutation = gql`
    mutation RejectAgentAction($id: String!) {
        rejectAgentAction(input: {id: $id}) {
            errors {
                message
            }
            action {
                id
                status
            }
        }
    }
`
