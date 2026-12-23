/**
 * The security headers the UI sends (#1770).
 *
 * Asserted on `next.config.js` itself rather than only on the module that
 * builds the list: the config is what Next reads, and a list nobody wires into
 * `headers()` would pass every other test in this file.
 */
import {getPathMatch} from "next/dist/shared/lib/router/utils/path-match"
import nextConfig from "../../../next.config"
import {createHash} from "crypto"
import {
    FRAME_ANCESTORS_ENV,
    contentSecurityPolicy,
    frameAncestorsOverride,
    nonceOf,
    originOf,
    scriptHash,
    securityHeaders,
} from "@components/security/securityHeaders"

const headerMap = (headers) => Object.fromEntries(headers.map(({key, value}) => [key, value]))

/** Every header rule of the config which applies to this path, merged in order. */
const configHeadersFor = async (pathname) => {
    const rules = await nextConfig.headers()
    return rules
        .filter(rule => getPathMatch(rule.source)(pathname) !== false)
        .reduce((acc, rule) => ({...acc, ...headerMap(rule.headers)}), {})
}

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

describe('next.config.js headers()', () => {

    it.each([
        '/',
        '/mobile',
        '/mobile/build/12',
        '/project/1',
        '/auth/signin',
        '/api/health',
        '/api/protected/graphql',
        '/_next/static/chunks/main.js',
        '/favicon.ico',
    ])('sends the security headers on %s', async (pathname) => {
        const headers = await configHeadersFor(pathname)
        expect(headers['X-Content-Type-Options']).toEqual('nosniff')
        expect(headers['Referrer-Policy']).toEqual('strict-origin-when-cross-origin')
        expect(headers['X-Frame-Options']).toEqual('SAMEORIGIN')
        const csp = parseCsp(headers['Content-Security-Policy'])
        expect(csp['default-src']).toEqual(["'self'"])
        expect(csp['frame-ancestors']).toEqual(["'self'"])
        expect(headers['Permissions-Policy']).toContain('camera=()')
        // Enforced now (#2297)
        expect(headers['Content-Security-Policy-Report-Only']).toBeUndefined()
    })

    it('leaves the Content-Security-Policy of an evidence download to its route', async () => {
        const headers = await configHeadersFor('/api/protected/downloads/audit-trail/evidence/42')
        // The route passes the policy of the backend on: a sandbox, which the policy of the UI
        // would replace
        expect(headers['Content-Security-Policy']).toBeUndefined()
        expect(headers['X-Content-Type-Options']).toEqual('nosniff')
        expect(headers['Referrer-Policy']).toEqual('strict-origin-when-cross-origin')
        expect(headers['X-Frame-Options']).toEqual('SAMEORIGIN')
        expect(headers['Permissions-Policy']).toContain('camera=()')
    })

    it('keeps the Content-Security-Policy of the UI on the other downloads', async () => {
        const headers = await configHeadersFor('/api/protected/downloads/audit-trail/builds/5/export')
        expect(parseCsp(headers['Content-Security-Policy'])['frame-ancestors']).toEqual(["'self'"])
    })

    it('does not send HSTS: that is the ingress\'s to send', async () => {
        const headers = await configHeadersFor('/')
        expect(Object.keys(headers).map(key => key.toLowerCase())).not.toContain('strict-transport-security')
    })
})

describe('securityHeaders', () => {

    it('denies the browser features the UI does not use', () => {
        const policy = headerMap(securityHeaders())['Permissions-Policy']
        for (const feature of ['camera', 'microphone', 'geolocation', 'payment', 'usb']) {
            expect(policy).toContain(`${feature}=()`)
        }
    })

    it('does not deny the features the UI does use', () => {
        const policy = headerMap(securityHeaders())['Permissions-Policy']
        // Copy buttons all over the UI, and the editors' full-screen mode.
        expect(policy).not.toContain('clipboard-write')
        expect(policy).not.toContain('fullscreen')
    })
})

describe('contentSecurityPolicy', () => {

    it('lets Ant Design inject its styles', () => {
        const csp = parseCsp(contentSecurityPolicy())
        expect(csp['style-src']).toEqual(["'self'", "'unsafe-inline'"])
    })

    it('closes what the UI never needs', () => {
        const csp = parseCsp(contentSecurityPolicy())
        expect(csp['default-src']).toEqual(["'self'"])
        expect(csp['object-src']).toEqual(["'none'"])
        expect(csp['base-uri']).toEqual(["'self'"])
    })

    it('defines the directives with no fallback to default-src', () => {
        const csp = parseCsp(contentSecurityPolicy())
        expect(csp['form-action']).toEqual(["'self'"])
        expect(csp['frame-ancestors']).toEqual(["'self'"])
    })

    it('takes the origins forms may post to besides the UI', () => {
        const csp = parseCsp(contentSecurityPolicy({formActions: ['https://auth.example.com']}))
        expect(csp['form-action']).toEqual(["'self'", 'https://auth.example.com'])
    })

    it('takes who may frame the UI', () => {
        const csp = parseCsp(contentSecurityPolicy({frameAncestors: "'self' https://portal.example.com"}))
        expect(csp['frame-ancestors']).toEqual(["'self'", "https://portal.example.com"])
    })

    it('allows no inline script but the ones it is given, by hash or nonce', () => {
        expect(parseCsp(contentSecurityPolicy())['script-src']).toEqual(["'self'"])
        const csp = parseCsp(contentSecurityPolicy({scriptHashes: ['sha256-abc='], nonce: 'xyz'}))
        expect(csp['script-src']).toEqual(["'self'", "'sha256-abc='", "'nonce-xyz'"])
        expect(csp['script-src']).not.toContain("'unsafe-inline'")
        expect(csp['script-src']).not.toContain("'unsafe-eval'")
    })

    it('keeps the dev runtime working in development, without hash nor nonce which would cancel unsafe-inline', () => {
        const csp = parseCsp(contentSecurityPolicy({development: true, scriptHashes: ['sha256-abc='], nonce: 'xyz'}))
        expect(csp['script-src']).toEqual(["'self'", "'unsafe-inline'", "'unsafe-eval'"])
    })
})

describe('scriptHash', () => {

    it('is the base64 SHA-256 of the exact script', () => {
        const script = "console.log('x')"
        expect(scriptHash(script)).toEqual(`sha256-${createHash('sha256').update(script).digest('base64')}`)
    })
})

describe('frameAncestorsOverride', () => {

    it('is named like the other UI environment variables', () => {
        expect(FRAME_ANCESTORS_ENV).toEqual('YONTRACK_UI_FRAME_ANCESTORS')
    })

    it.each([undefined, null, '', '   '])('keeps the default when the variable is %p', (raw) => {
        expect(frameAncestorsOverride(raw)).toBeNull()
    })

    it('replaces the frame-ancestors source list', () => {
        expect(frameAncestorsOverride("'self' https://portal.example.com")).toEqual("'self' https://portal.example.com")
    })

    it('trims the value', () => {
        expect(frameAncestorsOverride("  'none'  ")).toEqual("'none'")
    })

    it.each([
        "'self'; script-src *",
        "'self', https://evil.example.com",
        "'self'\r\nSet-Cookie: x=y",
    ])('refuses a value which would be more than a source list: %p', (raw) => {
        const warn = jest.spyOn(console, 'warn').mockImplementation(() => {})
        try {
            expect(frameAncestorsOverride(raw)).toBeNull()
        } finally {
            warn.mockRestore()
        }
    })
})

describe('nonceOf', () => {

    it('reads the nonce of a policy', () => {
        expect(nonceOf("default-src 'self'; script-src 'self' 'sha256-abc=' 'nonce-Zm9v+/='; style-src 'self'")).toEqual('Zm9v+/=')
    })

    it.each([undefined, null, '', "script-src 'self'"])('finds none in %p', (policy) => {
        expect(nonceOf(policy)).toBeUndefined()
    })

    it('reads the first of repeated headers', () => {
        expect(nonceOf(["script-src 'nonce-a'", "script-src 'nonce-b'"])).toEqual('a')
    })
})

describe('originOf', () => {

    it('is the origin of the URL', () => {
        expect(originOf('https://auth.example.com:8443/realms/yontrack')).toEqual('https://auth.example.com:8443')
    })

    it.each([undefined, null, '', '  ', 'not a url', 'data:text/plain,x'])('is null for %p', (url) => {
        expect(originOf(url)).toBeNull()
    })
})
