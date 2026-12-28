import {createHash, randomBytes} from "crypto";
import {gql} from "graphql-request";
import {graphQLCall, graphQLCallMutation} from "@ontrack/graphql";
import {generate} from "@ontrack/utils";

/**
 * Helpers of the OAuth authorization server of the MCP clients (#2314).
 */

/**
 * A redirect URI no server answers: the browser never reaches it, the test intercepts it with
 * `page.route` and reads the code off it. A loopback `http` URI, which DCR accepts.
 */
export const interceptedRedirectUri = (path) => `http://127.0.0.1:65529/${path}`

/**
 * Registers a public client through Dynamic Client Registration (RFC 7591), as an MCP client does.
 *
 * @returns {Promise<{clientId: string, clientName: string, redirectUri: string}>}
 */
export const registerMCPOAuthClient = async (ontrack, {clientName = generate("MCP client "), redirectUri = interceptedRedirectUri(generate("cb-"))} = {}) => {
    const response = await fetch(`${ontrack.connection.backend}/oauth/register`, {
        method: 'POST',
        headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({
            client_name: clientName,
            redirect_uris: [redirectUri],
            token_endpoint_auth_method: 'none',
            grant_types: ['authorization_code', 'refresh_token'],
            response_types: ['code'],
        }),
    })
    if (response.status !== 201) {
        throw new Error(`Client registration failed with status ${response.status}: ${await response.text()}`)
    }
    const client = await response.json()
    return {clientId: client.client_id, clientName, redirectUri}
}

/**
 * A PKCE pair, S256.
 */
export const pkce = () => {
    const verifier = randomBytes(32).toString('base64url')
    const challenge = createHash('sha256').update(verifier).digest('base64url')
    return {verifier, challenge}
}

/**
 * The URL of the consent page for an authorization request of this client.
 */
export const authorizeUrl = (ontrack, {clientId, redirectUri, challenge, state}) => {
    const params = new URLSearchParams({
        client_id: clientId,
        redirect_uri: redirectUri,
        response_type: 'code',
        code_challenge: challenge,
        code_challenge_method: 'S256',
        scope: 'mcp',
        state,
    })
    return `${ontrack.connection.ui}/oauth/authorize?${params}`
}

/**
 * Approves an authorization request for the account of the connection - the mutation the consent
 * page calls - which creates the grant.
 */
export const approveMCPOAuthAuthorization = async (ontrack, {clientId, redirectUri}) => {
    const {challenge} = pkce()
    const data = await graphQLCallMutation(
        ontrack.connection,
        'approveMCPOAuthAuthorization',
        gql`
            mutation Approve($input: MCPOAuthAuthorizationInput!) {
                approveMCPOAuthAuthorization(input: $input) {
                    errors {
                        message
                    }
                    redirectUri
                    error {
                        code
                        description
                    }
                }
            }
        `,
        {
            input: {
                clientId,
                redirectUri,
                responseType: 'code',
                codeChallenge: challenge,
                codeChallengeMethod: 'S256',
                scope: 'mcp',
                state: generate('s-'),
            },
        }
    )
    const payload = data.approveMCPOAuthAuthorization
    if (payload.error) {
        throw new Error(`Approval refused: ${payload.error.code} ${payload.error.description}`)
    }
    return payload.redirectUri
}

/**
 * The live grants of the account of the connection.
 */
export const mcpOAuthGrants = async (ontrack) => {
    const data = await graphQLCall(
        ontrack.connection,
        gql`
            query {
                mcpOAuthGrants {
                    id
                    client {
                        clientId
                        name
                    }
                }
            }
        `
    )
    return data.mcpOAuthGrants
}
