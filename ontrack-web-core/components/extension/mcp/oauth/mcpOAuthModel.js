/**
 * Pure helpers of the OAuth authorization server of the MCP clients (#2314): the consent page at
 * `/oauth/authorize` and the lists of authorized clients.
 */

/**
 * One parameter of a query string, given as `URLSearchParams` or as the `searchParams` object of
 * an App Router page, whose repeated parameters are arrays.
 */
const param = (params, name) => {
    const value = typeof params?.get === 'function' ? params.get(name) : params?.[name]
    const first = Array.isArray(value) ? value[0] : value
    return typeof first === 'string' ? first : null
}

/**
 * The `MCPOAuthAuthorizationInput` of the GraphQL API, from the query string `/oauth/authorize`
 * received. Nothing is validated here: the backend does it all, and says whether the error may be
 * sent back to the client.
 *
 * @param params `URLSearchParams` or the `searchParams` of the page
 */
export function authorizationInput(params) {
    return {
        clientId: param(params, 'client_id') ?? '',
        redirectUri: param(params, 'redirect_uri') ?? '',
        responseType: param(params, 'response_type') ?? '',
        codeChallenge: param(params, 'code_challenge'),
        codeChallengeMethod: param(params, 'code_challenge_method'),
        scope: param(params, 'scope'),
        resource: param(params, 'resource'),
        state: param(params, 'state'),
    }
}

/**
 * Schemes a browser must never be sent to, whatever the backend says - they run code in the page
 * rather than navigate away from it.
 */
const SCRIPT_SCHEMES = ['javascript:', 'data:', 'vbscript:', 'blob:', 'file:']

/**
 * The redirect URI the backend returned, if the browser may be sent there.
 *
 * The backend has validated it against the client's registration already. This is a second line:
 * a native client may use its own scheme (`cursor://...`), but never a scheme which runs a script.
 *
 * @param url Redirect URI returned by the backend
 * @returns {string|null} The URL, or null when it must not be followed
 */
export function navigableRedirect(url) {
    if (typeof url !== 'string' || !url) return null
    let parsed
    try {
        parsed = new URL(url)
    } catch {
        return null
    }
    if (SCRIPT_SCHEMES.includes(parsed.protocol.toLowerCase())) return null
    return url
}

/**
 * Host of a client ID when it is a URL - a CIMD client - null otherwise (a DCR client ID is random).
 */
export function clientHost(clientId) {
    if (typeof clientId !== 'string') return null
    try {
        return new URL(clientId).host || null
    } catch {
        return null
    }
}
