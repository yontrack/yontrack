/**
 * @jest-environment node
 */
/*
 * Where the browser is sent to sign in, for the form-action of the UI's policy (#2297).
 */
import {identityProviderOrigins} from "@components/security/identityProviderOrigins"

const discovery = (authorizationEndpoint) => async () => new Response(JSON.stringify({
    authorization_endpoint: authorizationEndpoint,
}))

describe('identityProviderOrigins', () => {

    it('has none without an issuer', async () => {
        const fetch = jest.fn()
        const origins = identityProviderOrigins({env: () => ({}), fetch})
        expect(await origins()).toEqual([])
        expect(fetch).not.toHaveBeenCalled()
    })

    it('adds the origin of the authorization endpoint to the issuer\'s, when they differ', async () => {
        // The acceptance stack: the UI reaches Keycloak by its service name, the browser by localhost
        const fetch = jest.fn(discovery('http://localhost:8008/realms/ontrack/protocol/openid-connect/auth'))
        const origins = identityProviderOrigins({
            env: () => ({NEXTAUTH_ISSUER: 'http://keycloak:8080/realms/ontrack'}),
            fetch,
        })
        expect(await origins()).toEqual(['http://keycloak:8080', 'http://localhost:8008'])
        expect(fetch.mock.calls[0][0]).toEqual('http://keycloak:8080/realms/ontrack/.well-known/openid-configuration')
    })

    it('lists one origin when the issuer is where the browser goes', async () => {
        const origins = identityProviderOrigins({
            env: () => ({NEXTAUTH_ISSUER: 'https://auth.example.com/realms/yontrack'}),
            fetch: discovery('https://auth.example.com/realms/yontrack/protocol/openid-connect/auth'),
        })
        expect(await origins()).toEqual(['https://auth.example.com'])
    })

    it('reads the discovery through the internal issuer when there is one', async () => {
        const fetch = jest.fn(discovery('https://auth.example.com/auth'))
        const origins = identityProviderOrigins({
            env: () => ({
                NEXTAUTH_ISSUER: 'https://auth.example.com/realms/yontrack/',
                NEXTAUTH_ISSUER_INTERNAL: 'http://keycloak.auth.svc:8080/realms/yontrack',
            }),
            fetch,
        })
        await origins()
        expect(fetch.mock.calls[0][0]).toEqual('http://keycloak.auth.svc:8080/realms/yontrack/.well-known/openid-configuration')
    })

    it('reads the discovery once', async () => {
        const fetch = jest.fn(discovery('http://localhost:8008/auth'))
        const origins = identityProviderOrigins({env: () => ({NEXTAUTH_ISSUER: 'http://keycloak:8080/realms/ontrack'}), fetch})
        await Promise.all([origins(), origins()])
        await origins()
        expect(fetch).toHaveBeenCalledTimes(1)
    })

    it('keeps the issuer\'s origin alone while the discovery fails, and tries again later', async () => {
        let time = 0
        const fetch = jest.fn()
            .mockRejectedValueOnce(new Error('connection refused'))
            .mockImplementation(discovery('http://localhost:8008/auth'))
        const origins = identityProviderOrigins({
            env: () => ({NEXTAUTH_ISSUER: 'http://keycloak:8080/realms/ontrack'}),
            fetch,
            now: () => time,
        })
        expect(await origins()).toEqual(['http://keycloak:8080'])
        time = 10_000
        expect(await origins()).toEqual(['http://keycloak:8080'])
        expect(fetch).toHaveBeenCalledTimes(1)
        time = 60_000
        expect(await origins()).toEqual(['http://keycloak:8080', 'http://localhost:8008'])
    })

    it.each([
        ['an error status', async () => new Response('', {status: 503})],
        ['no authorization endpoint', async () => new Response('{}')],
        ['no JSON', async () => new Response('<html>')],
    ])('keeps the issuer\'s origin alone on %s', async (_, fetch) => {
        const origins = identityProviderOrigins({env: () => ({NEXTAUTH_ISSUER: 'http://keycloak:8080/realms/ontrack'}), fetch})
        expect(await origins()).toEqual(['http://keycloak:8080'])
    })

    it('reads the discovery again when the issuer changes', async () => {
        let issuer = 'https://a.example.com/realms/x'
        const fetch = jest.fn(async (url) => new Response(JSON.stringify({
            authorization_endpoint: url.replace('/.well-known/openid-configuration', '/auth').replace('https://', 'https://login.'),
        })))
        const origins = identityProviderOrigins({env: () => ({NEXTAUTH_ISSUER: issuer}), fetch})
        expect(await origins()).toEqual(['https://a.example.com', 'https://login.a.example.com'])
        issuer = 'https://b.example.com/realms/x'
        expect(await origins()).toEqual(['https://b.example.com', 'https://login.b.example.com'])
    })
})
