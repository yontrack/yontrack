/**
 * The security headers the UI sends on every response (#1770).
 *
 * CommonJS on purpose: `next.config.js` is loaded by Node without any
 * transpilation and has to `require` this file, while `proxy.js` imports
 * it like any other module.
 *
 * Two layers, because of *when* each one is evaluated:
 *
 * - `securityHeaders()` feeds `headers()` in `next.config.js`. Next evaluates
 *   that at **build** time and writes the result into the routes manifest, so
 *   it covers every route - pages, `/mobile`, `/api/*`, static assets - but
 *   cannot read anything from the environment of a running container.
 * - `proxy.js` sends the full `Content-Security-Policy` of every page at
 *   **run** time (#2297): the theme script's hash, a nonce per request, and
 *   `frame-ancestors` from `YONTRACK_UI_FRAME_ANCESTORS`
 *   (`frameAncestorsOverride()`), for the customers who embed Yontrack pages
 *   in another site. A header set by the proxy replaces the one of the same
 *   name coming from the config.
 *
 * No `Strict-Transport-Security`: HSTS belongs to whatever terminates TLS in
 * front of Yontrack - it is the only component which knows whether the host is
 * HTTPS-only.
 */

/** The environment variable overriding who may frame the UI's pages. */
const FRAME_ANCESTORS_ENV = 'YONTRACK_UI_FRAME_ANCESTORS'

/** Who may frame the UI when nothing is configured: the UI itself. */
const DEFAULT_FRAME_ANCESTORS = "'self'"

/**
 * Browser features the UI never uses, denied to the UI and to anything it
 * frames. The clipboard and full-screen are deliberately absent: the copy
 * buttons and the editors use them.
 */
const DENIED_FEATURES = [
    'accelerometer',
    'autoplay',
    'camera',
    'display-capture',
    'geolocation',
    'gyroscope',
    'magnetometer',
    'microphone',
    'midi',
    'payment',
    'usb',
    'xr-spatial-tracking',
]

/**
 * The Content-Security-Policy of the UI, enforced (#2297, after the report-only phase of #1770).
 *
 * - `script-src` has no `'unsafe-inline'`. Next writes inline scripts into every page - the
 *   Turbopack bootstrap of the Pages Router, the RSC payload of the App Router roots (`/mobile`,
 *   the sign-in page) - which differ per page, so `proxy.js` sends a nonce with every page, and
 *   the pages are rendered per request to put it on those scripts (`App.getInitialProps` and
 *   `Document.getInitialProps` for the Pages Router, `dynamic` in the App Router root layouts).
 *   The theme script painted before the first render (`themeInitScript`) is allowed by its hash
 *   as well, which does not depend on who renders it. One page stays prerendered: Next's own
 *   404 (`/_not-found`), whose message shows but whose scripts are refused.
 * - `'unsafe-inline'` stays in `style-src`, deliberately. Ant Design injects its CSS-in-JS
 *   `<style>` elements from the browser, so does the Ace editor, and React writes `style`
 *   attributes everywhere: a nonce would need every one of them to carry it. Accepted in
 *   `security/dast/suppressions.yaml`: style injection without script execution.
 * - development (`next dev`) keeps `'unsafe-inline'` and `'unsafe-eval'` in `script-src`, and no
 *   hash or nonce, which would turn `'unsafe-inline'` off: the dev runtime evaluates its modules
 *   and inlines its own scripts.
 * - `https:` images: issue trackers' status icons are served by the trackers.
 * - `blob:` workers: the graph layout and the editors run in workers.
 * - `form-action 'self'` plus the identity provider: next-auth's own sign-in page (the default,
 *   unless `YONTRACK_UI_AUTH_SIGNIN_CUSTOM`) posts a form to the UI, which redirects to the
 *   provider, and browsers apply `form-action` to that redirect. The provider is known at run
 *   time only, so `proxy.js` adds its origin, on the pages and on `/api/auth/*`.
 * - `frame-ancestors`: who may frame the UI, `'self'` unless `YONTRACK_UI_FRAME_ANCESTORS` says
 *   otherwise (see `frameAncestorsOverride`).
 *
 * @param {object} [options]
 * @param {boolean} [options.development] Whether the UI runs with `next dev`.
 * @param {string} [options.frameAncestors] Source list of `frame-ancestors`.
 * @param {string[]} [options.scriptHashes] `sha256-...` hashes of allowed inline scripts.
 * @param {string|null} [options.nonce] Nonce of the response, for the scripts Next writes.
 * @param {string[]} [options.formActions] Origins forms may post to, besides the UI.
 * @returns {string}
 */
function contentSecurityPolicy({
                                   development = false,
                                   frameAncestors = DEFAULT_FRAME_ANCESTORS,
                                   scriptHashes = [],
                                   nonce = null,
                                   formActions = [],
                               } = {}) {
    const scriptSources = development
        ? ["'self'", "'unsafe-inline'", "'unsafe-eval'"]
        : [
            "'self'",
            ...scriptHashes.map(hash => `'${hash}'`),
            ...(nonce ? [`'nonce-${nonce}'`] : []),
        ]
    const directives = [
        ["default-src", "'self'"],
        ["script-src", ...scriptSources],
        ["style-src", "'self'", "'unsafe-inline'"],
        ["img-src", "'self'", "data:", "blob:", "https:"],
        ["font-src", "'self'", "data:"],
        ["connect-src", "'self'"],
        ["worker-src", "'self'", "blob:"],
        ["frame-src", "'self'"],
        ["object-src", "'none'"],
        ["base-uri", "'self'"],
        ["form-action", "'self'", ...formActions],
        ["frame-ancestors", frameAncestors],
    ]
    return directives.map(directive => directive.join(' ')).join('; ')
}

/**
 * The CSP source of an inline script: the base64 SHA-256 of its exact text.
 *
 * @param {string} script
 * @returns {string} `sha256-...`, without quotes
 */
function scriptHash(script) {
    return `sha256-${require('crypto').createHash('sha256').update(script, 'utf8').digest('base64')}`
}

/**
 * The origin of a URL, as a CSP source - for the identity provider's issuer.
 *
 * @param {string|null|undefined} url
 * @returns {string|null} `null` when there is no URL, or no valid one
 */
function originOf(url) {
    if (typeof url !== 'string' || url.trim().length === 0) return null
    try {
        const origin = new URL(url.trim()).origin
        return origin === 'null' ? null : origin
    } catch {
        return null
    }
}

/**
 * The nonce of a Content-Security-Policy - the one `proxy.js` puts on the request it forwards,
 * for the server rendering to hand to the scripts it writes.
 *
 * @param {string|string[]|null|undefined} policy
 * @returns {string|undefined}
 */
function nonceOf(policy) {
    const value = Array.isArray(policy) ? policy[0] : policy
    return value?.match(/'nonce-([A-Za-z0-9+/=_-]+)'/)?.[1]
}

/**
 * The headers sent on every route.
 *
 * @param {object} [options]
 * @param {boolean} [options.development] Whether the UI runs with `next dev`.
 * @returns {{key: string, value: string}[]}
 */
function securityHeaders({development = false} = {}) {
    return [
        {key: 'X-Content-Type-Options', value: 'nosniff'},
        {key: 'Referrer-Policy', value: 'strict-origin-when-cross-origin'},
        {key: 'Permissions-Policy', value: DENIED_FEATURES.map(feature => `${feature}=()`).join(', ')},
        // The policy without the theme script's hash, which this CommonJS file cannot import:
        // every page gets its full policy from `proxy.js`, which replaces this one. What is left
        // with it - API answers, static assets - runs no inline script.
        {key: 'Content-Security-Policy', value: contentSecurityPolicy({development})},
        // For the browsers which predate frame-ancestors. A browser which knows frame-ancestors
        // ignores X-Frame-Options, which is what lets the override work.
        {key: 'X-Frame-Options', value: 'SAMEORIGIN'},
    ]
}

/**
 * The downloads of evidence, whose `Content-Security-Policy` is the backend's — a sandbox for
 * anything but an inline PDF, with no resource allowed — passed on by their route
 * (`app/api/protected/downloads/downloads.js`), which adds `frame-ancestors 'self'` to it. The
 * policy of `securityHeaders()` would replace it: Next applies the headers of the config over the
 * ones of a route.
 */
const EVIDENCE_DOWNLOADS = '/api/protected/downloads/audit-trail/evidence'

/**
 * The header rules of `headers()` in `next.config.js`: the security headers on every route, but
 * the `Content-Security-Policy` of the evidence downloads, which is their route's.
 *
 * @param {object} [options]
 * @param {boolean} [options.development] Whether the UI runs with `next dev`.
 * @returns {{source: string, headers: {key: string, value: string}[]}[]}
 */
function securityHeaderRules({development = false} = {}) {
    const headers = securityHeaders({development})
    return [
        {
            source: `/((?!${EVIDENCE_DOWNLOADS.substring(1)}/).*)`,
            headers,
        },
        {
            source: `${EVIDENCE_DOWNLOADS}/:path*`,
            headers: headers.filter(({key}) => key !== 'Content-Security-Policy'),
        },
    ]
}

/**
 * A source list and nothing else: no `;` starting another directive, no `,`
 * starting another policy, no line break starting another header.
 */
const NOT_A_SOURCE_LIST = /[;,\r\n]/

/** The proxy asks on every page request; a wrong value is said once. */
let refusalLogged = false

/**
 * The `frame-ancestors` source list replacing the default one, from the raw value of
 * `YONTRACK_UI_FRAME_ANCESTORS` - a CSP source list such as
 * `'self' https://portal.example.com`.
 *
 * @param {string|null|undefined} raw
 * @returns {string|null} `null` to keep the default -
 *   when the variable is unset or blank, or when it holds more than a source
 *   list, which is refused rather than passed through.
 */
function frameAncestorsOverride(raw) {
    if (typeof raw !== 'string') return null
    const sources = raw.trim()
    if (sources.length === 0) return null
    if (NOT_A_SOURCE_LIST.test(sources)) {
        if (!refusalLogged) {
            refusalLogged = true
            console.warn(`${FRAME_ANCESTORS_ENV} must be a CSP source list; ignored, framing stays ${DEFAULT_FRAME_ANCESTORS}.`)
        }
        return null
    }
    return sources
}

module.exports = {
    FRAME_ANCESTORS_ENV,
    DEFAULT_FRAME_ANCESTORS,
    contentSecurityPolicy,
    scriptHash,
    nonceOf,
    originOf,
    frameAncestorsOverride,
    securityHeaderRules,
    securityHeaders,
}
