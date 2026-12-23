/**
 * The origins the browser is sent to for signing in, for `form-action` (#2297).
 *
 * next-auth's own sign-in page posts a form to the UI, which redirects to the provider's
 * authorization endpoint, and browsers apply `form-action` to that redirect. The issuer
 * (`NEXTAUTH_ISSUER`) is not always where the browser goes: the acceptance stack, for one, reaches
 * Keycloak at `http://keycloak:8080` from the UI and at `localhost:<port>` from the browser
 * (`KC_HOSTNAME`). The authorization endpoint of the provider's discovery document is the URL
 * next-auth actually redirects to, so it is read from there - once, then cached - with the issuer's
 * origin kept besides it, and alone while the discovery cannot be read.
 */
import {originOf} from "@components/security/securityHeaders"

/** How long a discovery that failed is left alone before trying again. */
const RETRY_AFTER_MS = 30_000

/** How long a page waits for the discovery document, at most. */
const TIMEOUT_MS = 3_000

/**
 * @param {object} [options]
 * @param {() => Record<string, string|undefined>} [options.env] The environment, read on each call.
 * @param {typeof fetch} [options.fetch]
 * @param {() => number} [options.now]
 * @returns {() => Promise<string[]>} The origins, the issuer's first, without duplicates.
 */
export function identityProviderOrigins({
                                            env = () => process.env,
                                            fetch: fetcher = (...args) => fetch(...args),
                                            now = () => Date.now(),
                                        } = {}) {
    let cached = null       // {issuer, origin} of a discovery read
    let failedAt = null     // {issuer, time} of the last failure
    let pending = null      // the discovery being read

    const discover = async (issuer, discoveryBase) => {
        try {
            const response = await fetcher(`${discoveryBase}/.well-known/openid-configuration`, {
                signal: AbortSignal.timeout(TIMEOUT_MS),
            })
            if (!response.ok) throw new Error(`HTTP ${response.status}`)
            const origin = originOf((await response.json())?.authorization_endpoint)
            if (!origin) throw new Error('no authorization_endpoint')
            cached = {issuer, origin}
            failedAt = null
        } catch {
            failedAt = {issuer, time: now()}
        } finally {
            pending = null
        }
    }

    return async () => {
        const {NEXTAUTH_ISSUER: issuer, NEXTAUTH_ISSUER_INTERNAL: internal} = env()
        const issuerOrigin = originOf(issuer)
        if (!issuerOrigin) return []

        const known = cached?.issuer === issuer
        const resting = failedAt?.issuer === issuer && now() - failedAt.time < RETRY_AFTER_MS
        if (!known && !resting) {
            pending ??= discover(issuer, (internal || issuer).replace(/\/+$/, ''))
            await pending
        }

        const origins = [issuerOrigin]
        if (cached?.issuer === issuer && cached.origin !== issuerOrigin) {
            origins.push(cached.origin)
        }
        return origins
    }
}
