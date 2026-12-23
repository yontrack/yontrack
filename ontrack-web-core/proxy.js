/**
 * Sends phones to the mobile UI.
 *
 * The proxy is the only place this decision can be taken before anything is
 * rendered, which is what makes it a redirect rather than a flash of the desktop
 * UI followed by a jump. A **redirect** and not a rewrite, deliberately: the PWA
 * is scoped to `/mobile`, and a scope only works if that path actually appears
 * in the URL.
 *
 * All of the reasoning lives in `@components/mobile/mobileRedirect`, as a pure
 * function of four facts. This file is the adapter: it pulls those facts off the
 * request and turns an answer into a response.
 */
import {NextResponse} from "next/server"
import {decideMobileRedirect} from "@components/mobile/mobileRedirect"
import {DESKTOP_UI_COOKIE_NAME, DESKTOP_UI_COOKIE_VALUE} from "@components/mobile/desktopUiCookie"
import {contentSecurityPolicy, frameAncestorsOverride, scriptHash} from "@components/security/securityHeaders"
import {themeInitScript} from "@components/theme/themeInitScript"
import {identityProviderOrigins} from "@components/security/identityProviderOrigins"

/** The theme script painted before the first render, the one inline script the UI writes. */
const THEME_SCRIPT_HASH = scriptHash(themeInitScript)

/** Where the browser is sent to sign in, read from the provider's discovery and cached. */
const signInOrigins = identityProviderOrigins()

/**
 * The Content-Security-Policy of a page, for this request (#2297).
 *
 * Here and not only in `headers()` of `next.config.js`, which is fixed when the image is
 * built, for three things known at run time only:
 *
 * - the nonce of the response, which the server rendering puts on the inline scripts Next writes
 *   into every page, reading it from the policy of the *request* (`pages/_document.js` for the
 *   Pages Router, Next itself for the App Router);
 * - who may frame the page, from `YONTRACK_UI_FRAME_ANCESTORS` - the proxy runs with the
 *   environment of the running container (#1770);
 * - the origins of the identity provider, which next-auth's sign-in page posts a form towards,
 *   through a redirect (see `identityProviderOrigins`);
 * - the hash of the theme script, which the CommonJS config cannot import.
 *
 * A header set here replaces the config's one of the same name. On the pages, and on
 * next-auth's own pages under `/api/auth`: a policy on a JSON answer or a script
 * means nothing.
 *
 * @returns {Promise<string>}
 */
export async function pageContentSecurityPolicy() {
    const development = process.env.NODE_ENV === 'development'
    return contentSecurityPolicy({
        development,
        frameAncestors: frameAncestorsOverride(process.env.YONTRACK_UI_FRAME_ANCESTORS) ?? undefined,
        scriptHashes: [THEME_SCRIPT_HASH],
        nonce: development ? null : btoa(crypto.randomUUID()),
        formActions: await signInOrigins(),
    })
}

export async function proxy(request) {

    const policy = await pageContentSecurityPolicy()

    // next-auth's own pages: the policy only, none of the redirects below
    if (request.nextUrl.pathname.startsWith('/api/')) {
        const response = NextResponse.next()
        response.headers.set('Content-Security-Policy', policy)
        return response
    }

    const decision = decideMobileRedirect({
        pathname: request.nextUrl.pathname,
        search: request.nextUrl.search,
        userAgent: request.headers.get('user-agent'),
        desktopOptOut: request.cookies.get(DESKTOP_UI_COOKIE_NAME)?.value === DESKTOP_UI_COOKIE_VALUE,
    })

    if (!decision) {
        // On the request too: that is where Next reads the nonce from
        const requestHeaders = new Headers(request.headers)
        requestHeaders.set('Content-Security-Policy', policy)
        const response = NextResponse.next({request: {headers: requestHeaders}})
        response.headers.set('Content-Security-Policy', policy)
        return response
    }

    const url = request.nextUrl.clone()
    url.pathname = decision.pathname
    url.search = decision.search

    // 307, so the browser keeps the method and - more to the point - does not
    // remember the answer. Which UI a path resolves to depends on the device and
    // on a cookie, both of which can change.
    const response = NextResponse.redirect(url)
    // Belt and braces for anything caching in front of the instance: the same
    // path legitimately answers differently per device and per cookie.
    response.headers.set('Cache-Control', 'no-store')
    response.headers.set('Vary', 'User-Agent, Cookie')
    response.headers.set('Content-Security-Policy', policy)
    return response
}

export const config = {
    /*
     * Pages only.
     *
     * `api` and `_next` are data and build output. The final `.*\.[A-Za-z0-9]+$`
     * excludes anything ending in a file extension - `favicon.ico`, the SVGs,
     * and (once the PWA lands) the service worker, the manifest and the icons,
     * which the redirect must not touch or installation breaks.
     *
     * It asks for an **extension** rather than for a dot anywhere, which is what
     * it used to do. A workflow instance id is `ISO_LOCAL_DATE_TIME-UUID` and
     * the timestamp is not truncated, so the id carries fractional seconds and
     * therefore a dot - `/extension/workflows/instances/2026-09-12T14:27:57.595125-<uuid>`
     * would have been read as a file and the proxy would never have run on
     * it. `mobileRoutes.js` makes the same distinction in `LOOKS_LIKE_A_FILE`,
     * and the two have to agree.
     */
    matcher: [
        '/((?!api|_next/static|_next/image|.*\\.[A-Za-z0-9]+$).*)',
        // next-auth's own pages, for their Content-Security-Policy - the pages only: its JSON
        // end points (session, providers, csrf...) are answered without the proxy, as before
        '/api/auth/signin',
        '/api/auth/signout',
        '/api/auth/error',
    ],
}
