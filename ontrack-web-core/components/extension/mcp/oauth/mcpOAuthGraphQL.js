import {gql} from "graphql-request";

/**
 * GraphQL of the OAuth authorization server of the MCP clients (#2314), in
 * `ontrack-extension-mcp`'s `extension-mcp.graphqls`.
 */

const gqlClient = gql`
    fragment MCPOAuthClientData on MCPOAuthClient {
        clientId
        kind
        name
        clientUri
        logoUri
    }
`

const gqlError = gql`
    fragment MCPOAuthAuthorizationErrorData on MCPOAuthAuthorizationError {
        code
        description
        redirectUri
    }
`

export const mcpOAuthAuthorizationCheckQuery = gql`
    query MCPOAuthAuthorizationCheck($input: MCPOAuthAuthorizationInput!) {
        mcpOAuthAuthorizationCheck(input: $input) {
            request {
                client {
                    ...MCPOAuthClientData
                }
                redirectUri
                redirectHost
                scope
                resource
                alreadyGranted
            }
            error {
                ...MCPOAuthAuthorizationErrorData
            }
        }
    }
    ${gqlClient}
    ${gqlError}
`

const gqlAuthorizationPayload = gql`
    fragment MCPOAuthAuthorizationPayloadData on MCPOAuthAuthorizationPayload {
        errors {
            message
        }
        redirectUri
        error {
            ...MCPOAuthAuthorizationErrorData
        }
    }
    ${gqlError}
`

export const approveMCPOAuthAuthorizationMutation = gql`
    mutation ApproveMCPOAuthAuthorization($input: MCPOAuthAuthorizationInput!) {
        approveMCPOAuthAuthorization(input: $input) {
            ...MCPOAuthAuthorizationPayloadData
        }
    }
    ${gqlAuthorizationPayload}
`

export const denyMCPOAuthAuthorizationMutation = gql`
    mutation DenyMCPOAuthAuthorization($input: MCPOAuthAuthorizationInput!) {
        denyMCPOAuthAuthorization(input: $input) {
            ...MCPOAuthAuthorizationPayloadData
        }
    }
    ${gqlAuthorizationPayload}
`

export const mcpOAuthGrantsQuery = gql`
    query MCPOAuthGrants($accountId: Int) {
        mcpOAuthGrants(accountId: $accountId) {
            id
            client {
                ...MCPOAuthClientData
            }
            redirectUri
            createdAt
            lastUsedAt
        }
    }
    ${gqlClient}
`

export const revokeMCPOAuthGrantMutation = gql`
    mutation RevokeMCPOAuthGrant($id: String!) {
        revokeMCPOAuthGrant(input: {id: $id}) {
            errors {
                message
            }
            count
        }
    }
`

export const revokeMCPOAuthGrantsMutation = gql`
    mutation RevokeMCPOAuthGrants($accountId: Int) {
        revokeMCPOAuthGrants(input: {accountId: $accountId}) {
            errors {
                message
            }
            count
        }
    }
`

/**
 * Whether the authorization server of the MCP clients is served by this instance: the MCP server
 * enabled and the licence with the `extension.ai` feature. The profile shows the write mode of the
 * MCP server whatever; the authorized clients only when Yontrack can authorize any.
 */
export const mcpOAuthAvailableQuery = gql`
    query MCPOAuthAvailable {
        mcpOAuthAvailable
    }
`

/**
 * The availability, out of the answer to mcpOAuthAvailableQuery - false when the answer says
 * nothing
 */
export const mcpOAuthAvailableOf = data => data?.mcpOAuthAvailable === true
