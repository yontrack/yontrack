import {
    authorizationInput,
    clientHost,
    navigableRedirect,
} from "@components/extension/mcp/oauth/mcpOAuthModel";

describe('authorizationInput', () => {

    it('maps the OAuth parameters of /oauth/authorize to the GraphQL input', () => {
        expect(authorizationInput({
            client_id: 'https://claude.ai/oauth/mcp-client.json',
            redirect_uri: 'https://claude.ai/api/mcp/auth_callback',
            response_type: 'code',
            code_challenge: 'abc',
            code_challenge_method: 'S256',
            scope: 'mcp',
            resource: 'https://yontrack.example.com/mcp',
            state: 'xyz',
        })).toEqual({
            clientId: 'https://claude.ai/oauth/mcp-client.json',
            redirectUri: 'https://claude.ai/api/mcp/auth_callback',
            responseType: 'code',
            codeChallenge: 'abc',
            codeChallengeMethod: 'S256',
            scope: 'mcp',
            resource: 'https://yontrack.example.com/mcp',
            state: 'xyz',
        })
    })

    it('leaves the backend to refuse the missing mandatory parameters', () => {
        expect(authorizationInput({})).toEqual({
            clientId: '',
            redirectUri: '',
            responseType: '',
            codeChallenge: null,
            codeChallengeMethod: null,
            scope: null,
            resource: null,
            state: null,
        })
    })

    it('takes the first value of a repeated parameter', () => {
        expect(authorizationInput({client_id: ['a', 'b'], state: ['s1', 's2']}))
            .toEqual(expect.objectContaining({clientId: 'a', state: 's1'}))
    })

    it('reads URLSearchParams too', () => {
        const input = authorizationInput(new URLSearchParams('client_id=c&redirect_uri=http%3A%2F%2Flocalhost%3A1234%2Fcallback&response_type=code'))
        expect(input.clientId).toBe('c')
        expect(input.redirectUri).toBe('http://localhost:1234/callback')
        expect(input.responseType).toBe('code')
        expect(input.state).toBeNull()
    })
})

describe('navigableRedirect', () => {

    it.each([
        'https://claude.ai/api/mcp/auth_callback?code=ytac_x&state=y',
        'http://localhost:33418/callback?code=ytac_x',
        'http://127.0.0.1:6274/oauth/callback?error=access_denied',
        'cursor://anysphere.cursor-mcp/oauth/callback?code=ytac_x',
    ])('lets the browser go to %s', (url) => {
        expect(navigableRedirect(url)).toBe(url)
    })

    it.each([
        'javascript:alert(1)',
        ' JavaScript:alert(1)',
        'data:text/html,<script>alert(1)</script>',
        'vbscript:msgbox',
        'not a url',
        '',
        null,
        undefined,
    ])('refuses %s', (url) => {
        expect(navigableRedirect(url)).toBeNull()
    })
})

describe('clientHost', () => {

    it('is the host of a URL', () => {
        expect(clientHost('https://claude.ai/oauth/mcp-client.json')).toBe('claude.ai')
        expect(clientHost('http://localhost:1234/x')).toBe('localhost:1234')
    })

    it('is null for a client ID which is not a URL', () => {
        expect(clientHost('3f0a2c')).toBeNull()
        expect(clientHost(null)).toBeNull()
    })
})
