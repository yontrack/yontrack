/**
 * @jest-environment node
 */
/*
 * The proxy as an adapter: the framing override of #1770 must reach both
 * kinds of answer it gives - a page served as asked, and a redirect to the
 * mobile UI. The redirect rules themselves are tested in mobileRedirect.test.js.
 */
import {NextRequest} from "next/server"
import {getPathMatch} from "next/dist/shared/lib/router/utils/path-match"
import {createHash} from "crypto"
import {config, proxy} from "../proxy"
import {themeInitScript} from "@components/theme/themeInitScript"

const PHONE = 'Mozilla/5.0 (iPhone; CPU iPhone OS 17_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Mobile/15E148 Safari/604.1'
const DESKTOP = 'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Safari/605.1.15'

const request = (path, userAgent) => new NextRequest(`http://localhost:3000${path}`, {
    headers: {'user-agent': userAgent},
})

/** Parses a CSP into {directive: [sources]}. */
const parseCsp = (policy) => Object.fromEntries(
    policy.split(';')
        .map(part => part.trim())
        .filter(part => part.length > 0)
        .map(part => {
            const [name, ...sources] = part.split(/\s+/)
            return [name, sources]
        })
)

/** The policy the proxy hands to Next's rendering, on the request it forwards. */
const forwardedPolicy = (response) => response.headers.get('x-middleware-request-content-security-policy')

describe('proxy Content-Security-Policy', () => {

    const original = {
        YONTRACK_UI_FRAME_ANCESTORS: process.env.YONTRACK_UI_FRAME_ANCESTORS,
        NEXTAUTH_ISSUER: process.env.NEXTAUTH_ISSUER,
    }

    beforeEach(() => {
        // The discovery document of the identity provider: its authorization endpoint is where
        // the browser is sent to sign in
        jest.spyOn(global, 'fetch').mockImplementation(async () => new Response(JSON.stringify({
            authorization_endpoint: 'https://login.example.com/realms/yontrack/protocol/openid-connect/auth',
        })))
    })

    afterEach(() => {
        jest.restoreAllMocks()
        for (const [name, value] of Object.entries(original)) {
            if (value === undefined) {
                delete process.env[name]
            } else {
                process.env[name] = value
            }
        }
    })

    it('lets forms reach the identity provider, where next-auth\'s sign-in page redirects', async () => {
        process.env.NEXTAUTH_ISSUER = 'https://auth.example.com/realms/yontrack'
        const csp = parseCsp((await proxy(request('/', DESKTOP))).headers.get('content-security-policy'))
        expect(csp['form-action']).toEqual(["'self'", 'https://auth.example.com', 'https://login.example.com'])
    })

    it('lets forms post to the UI only when no identity provider is known', async () => {
        delete process.env.NEXTAUTH_ISSUER
        const csp = parseCsp((await proxy(request('/', DESKTOP))).headers.get('content-security-policy'))
        expect(csp['form-action']).toEqual(["'self'"])
    })

    it.each([DESKTOP, PHONE])('sends the policy on next-auth\'s own pages, never redirecting them (%s)', async (userAgent) => {
        process.env.NEXTAUTH_ISSUER = 'https://auth.example.com/realms/yontrack'
        const response = await proxy(request('/api/auth/signin?callbackUrl=%2F', userAgent))
        expect(response.headers.get('location')).toBeNull()
        const csp = parseCsp(response.headers.get('content-security-policy'))
        expect(csp['form-action']).toContain('https://auth.example.com')
    })

    it.each([DESKTOP, PHONE])('serves the consent page of the MCP clients as asked, with its nonce (%s)', async (userAgent) => {
        // #2314: a phone authorizing an MCP client must stay on the consent page, query string
        // included - it is the authorization request
        const response = await proxy(request('/oauth/authorize?client_id=c&redirect_uri=http%3A%2F%2Flocalhost%3A4321%2Fcallback&state=s', userAgent))
        expect(response.headers.get('location')).toBeNull()
        const policy = response.headers.get('content-security-policy')
        expect(parseCsp(policy)['script-src'].some(source => source.startsWith("'nonce-"))).toBe(true)
        expect(forwardedPolicy(response)).toEqual(policy)
    })

    it('allows the theme script by its hash, and no other inline script', async () => {
        const csp = parseCsp((await proxy(request('/', DESKTOP))).headers.get('content-security-policy'))
        const hash = `'sha256-${createHash('sha256').update(themeInitScript).digest('base64')}'`
        expect(csp['script-src']).toContain(hash)
        expect(csp['script-src']).not.toContain("'unsafe-inline'")
    })

    it('sends a new nonce with every page, and hands it to Next on the request', async () => {
        const first = await proxy(request('/mobile', PHONE))
        const second = await proxy(request('/mobile', PHONE))
        const nonceOf = (policy) => parseCsp(policy)['script-src'].find(source => source.startsWith("'nonce-"))
        expect(nonceOf(first.headers.get('content-security-policy'))).toMatch(/^'nonce-[A-Za-z0-9+/=]{16,}'$/)
        expect(nonceOf(first.headers.get('content-security-policy'))).not.toEqual(nonceOf(second.headers.get('content-security-policy')))
        expect(forwardedPolicy(first)).toEqual(first.headers.get('content-security-policy'))
    })

    it.each([
        '../app/mobile/layout',
        '../app/(auth)/layout',
    ])('renders the App Router root %s per request, so that its scripts carry the nonce', async (path) => {
        const layout = await import(path)
        expect(layout.dynamic).toEqual('force-dynamic')
    })

    it('lets the UI be framed by itself only when the variable is not set', async () => {
        delete process.env.YONTRACK_UI_FRAME_ANCESTORS
        const csp = parseCsp((await proxy(request('/', DESKTOP))).headers.get('content-security-policy'))
        expect(csp['frame-ancestors']).toEqual(["'self'"])
    })

    it('overrides frame-ancestors on a page served as asked', async () => {
        process.env.YONTRACK_UI_FRAME_ANCESTORS = "'self' https://portal.example.com"
        const response = await proxy(request('/', DESKTOP))
        expect(response.headers.get('location')).toBeNull()
        const csp = parseCsp(response.headers.get('content-security-policy'))
        expect(csp['frame-ancestors']).toEqual(["'self'", "https://portal.example.com"])
        // The rest of the policy stays
        expect(csp['default-src']).toEqual(["'self'"])
    })

    it('overrides frame-ancestors on a redirect to the mobile UI', async () => {
        process.env.YONTRACK_UI_FRAME_ANCESTORS = "'self' https://portal.example.com"
        const response = await proxy(request('/', PHONE))
        expect(response.headers.get('location')).toMatch(/\/mobile$/)
        const csp = parseCsp(response.headers.get('content-security-policy'))
        expect(csp['frame-ancestors']).toEqual(["'self'", "https://portal.example.com"])
    })

    it('keeps the default frame-ancestors when the variable is more than a source list', async () => {
        process.env.YONTRACK_UI_FRAME_ANCESTORS = "'self'; script-src *"
        const warn = jest.spyOn(console, 'warn').mockImplementation(() => {})
        try {
            const csp = parseCsp((await proxy(request('/', DESKTOP))).headers.get('content-security-policy'))
            expect(csp['frame-ancestors']).toEqual(["'self'"])
            expect(csp['script-src']).not.toContain('*')
        } finally {
            warn.mockRestore()
        }
    })
})

describe('proxy matcher', () => {

    const matches = (pathname) => config.matcher.some(source => getPathMatch(source)(pathname) !== false)

    it.each(['/', '/mobile', '/project/12', '/api/auth/signin', '/api/auth/signout', '/api/auth/error'])('runs on %s', (pathname) => {
        expect(matches(pathname)).toBe(true)
    })

    // next-auth's JSON end points stay out: with the proxy on them, the mobile UI reloaded in a
    // loop instead of going to sign in (seen with `next dev`)
    it.each(['/api/auth/session', '/api/auth/providers', '/api/auth/csrf', '/api/auth/signin/keycloak', '/api/protected/graphql', '/favicon.ico'])('leaves %s alone', (pathname) => {
        expect(matches(pathname)).toBe(false)
    })
})
