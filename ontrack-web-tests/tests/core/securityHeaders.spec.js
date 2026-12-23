const {devices, expect} = require('@playwright/test');
const {login} = require("./login");
const {test} = require("../fixtures/connection");

/**
 * The security headers of the UI (#1770), and its enforced Content-Security-Policy (#2297), on
 * the image the acceptance stack runs - a production build, where `headers()` comes out of the
 * routes manifest written at build time rather than out of `next.config.js`, and where the
 * policy has no `'unsafe-inline'` in `script-src`.
 *
 * The values themselves are pinned by the unit tests of `components/security/securityHeaders.js`
 * and of `proxy.js`; this checks they reach the wire on the three kinds of route the passive
 * scan crawls, and that the desktop UI, the mobile UI and the sign-in page run under the policy
 * without the browser refusing anything.
 */

const {defaultBrowserType: _ignored, ...PHONE} = devices['Pixel 5']

/** Parses a CSP into {directive: [sources]}. */
const parseCsp = (policy) => Object.fromEntries(
    (policy ?? '').split(';')
        .map(part => part.trim())
        .filter(part => part.length > 0)
        .map(part => {
            const [name, ...sources] = part.split(/\s+/)
            return [name, sources]
        })
)

const expectSecurityHeaders = (headers) => {
    expect(headers['x-content-type-options']).toEqual('nosniff')
    expect(headers['referrer-policy']).toEqual('strict-origin-when-cross-origin')
    expect(headers['permissions-policy']).toContain('camera=()')
    expect(headers['x-frame-options']).toEqual('SAMEORIGIN')
    const csp = parseCsp(headers['content-security-policy'])
    expect(csp['default-src']).toEqual(["'self'"])
    expect(csp['frame-ancestors']).toBeDefined()
    // The UI, then the identity provider's origins - the issuer's, and the authorization
    // endpoint's when it differs (`http://keycloak:8080` and `http://localhost:<port>` on the
    // acceptance stack): an origin each, never a wildcard
    const [first, ...providers] = csp['form-action']
    expect(first).toEqual("'self'")
    for (const origin of providers) {
        expect(origin).toMatch(/^https?:\/\/[^/*\s]+$/)
    }
    expect(csp['script-src']).not.toContain("'unsafe-inline'")
    expect(csp['script-src']).not.toContain("'unsafe-eval'")
    expect(headers['content-security-policy-report-only']).toBeUndefined()
    // HSTS is the ingress's to send, never the application's.
    expect(headers['strict-transport-security']).toBeUndefined()
    // Nothing to tell a scanner which framework to try
    expect(headers['x-powered-by']).toBeUndefined()
}

/**
 * Collects what the browser refuses under the policy. Chromium reports every refusal on the
 * console, which is the one channel catching them all - scripts, styles, images, connections,
 * workers.
 */
const collectCspViolations = (page) => {
    const violations = []
    page.on('console', message => {
        if (message.text().includes('Content Security Policy')) {
            violations.push(message.text())
        }
    })
    return violations
}

/** The theme script ran: it is inline, allowed by its hash only. */
const expectThemeScriptRan = async (page) => {
    await expect(page.locator('html')).toHaveAttribute('data-theme', /^(light|dark)$/)
}

test.describe('security headers', () => {

    for (const path of ['/', '/mobile', '/api/health']) {
        test(`are sent on ${path}`, async ({request, ontrack}) => {
            const response = await request.get(`${ontrack.connection.ui}${path}`, {maxRedirects: 0})
            expectSecurityHeaders(response.headers())
        })
    }

    test('the sign-in page runs under the policy', async ({page, ontrack}) => {
        const violations = collectCspViolations(page)
        const response = await page.goto(`${ontrack.connection.ui}/auth/signin`)
        expectSecurityHeaders(response.headers())
        await expect(page.getByRole('button', {name: /sign in/i}).first()).toBeVisible()
        await expectThemeScriptRan(page)
        expect(violations).toEqual([])
    })

    test('the desktop UI runs under the policy', async ({page, ontrack}) => {
        const project = await ontrack.createProject()
        const violations = collectCspViolations(page)
        await login(page, ontrack)
        await expectThemeScriptRan(page)

        const response = await page.goto(`${ontrack.connection.ui}/project/${project.id}`)
        expectSecurityHeaders(response.headers())
        await expect(page.getByText(project.name).first()).toBeVisible()

        await page.goto(`${ontrack.connection.ui}/graphiql`)
        await expect(page.locator('.graphiql-container')).toBeVisible()

        expect(violations).toEqual([])
    })

    test.describe('on a phone', () => {

        test.use(PHONE)

        test('the mobile UI runs under the policy', async ({page, ontrack}) => {
            const violations = collectCspViolations(page)
            await login(page, ontrack, undefined, undefined, {
                ready: page => page.getByTestId('mobile-screen-title'),
            })
            const response = await page.goto(`${ontrack.connection.ui}/mobile`)
            expectSecurityHeaders(response.headers())
            // The App Router's scripts carry the nonce of the response
            expect(parseCsp(response.headers()['content-security-policy'])['script-src'].some(source => source.startsWith("'nonce-"))).toBe(true)
            await expect(page.getByTestId('mobile-header')).toBeVisible()
            await expect(page.getByTestId('mobile-nav')).toBeVisible()
            await expectThemeScriptRan(page)
            expect(violations).toEqual([])
        })
    })
})
