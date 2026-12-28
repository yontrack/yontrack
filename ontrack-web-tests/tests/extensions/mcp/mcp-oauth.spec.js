const {devices, expect} = require('@playwright/test')
const {test} = require("../../fixtures/connection")
const {expectNoSidewaysScroll} = require("../../support/page-utils")
const {login, signInButton} = require("../../core/login")
const {UserProfilePage} = require("../../core/user/userProfile")
const {generate} = require("@ontrack/utils")
const {
    approveMCPOAuthAuthorization,
    authorizeUrl,
    mcpOAuthGrants,
    pkce,
    registerMCPOAuthClient,
} = require("./mcpOAuth")

/**
 * Yontrack as the OAuth authorization server of its MCP clients (#2314): the consent page, and
 * the authorized clients of the profile.
 */

test('the consent page signs in, shows the client and the host it sends back to, and Approve sends a code', async ({page, ontrack}) => {
    const client = await registerMCPOAuthClient(ontrack)
    const {challenge} = pkce()
    const state = generate('state-')

    // The browser never reaches the client: the redirect is caught here
    let callback = null
    await page.route(`${new URL(client.redirectUri).origin}/**`, async (route) => {
        callback = new URL(route.request().url())
        await route.fulfill({status: 200, contentType: 'text/plain', body: 'Back at the MCP client'})
    })

    // Not signed in: through the identity provider, and back to the consent page
    await page.goto(authorizeUrl(ontrack, {...client, challenge, state}))
    const signIn = await signInButton(page)
    await signIn.click()
    const usernameField = page.getByRole("textbox", {exact: false, name: "Username"})
    await expect(usernameField).toBeVisible()
    await usernameField.fill(ontrack.connection.credentials.username)
    await page.getByRole("textbox", {exact: false, name: "Password"}).fill(ontrack.connection.credentials.password)
    await page.getByRole("button", {name: "Sign In", exact: true}).click()

    // The consent card
    await expect(page).toHaveURL(/\/oauth\/authorize\?/)
    await expect(page.getByRole('heading', {level: 1})).toHaveText(`Authorize ${client.clientName}`)
    await expect(page.getByTestId('oauth-redirect-host')).toHaveText(new URL(client.redirectUri).hostname)
    await expect(page.getByTestId('oauth-redirect-uri')).toHaveText(client.redirectUri)

    // Approve: back to the client with a code and the state
    await page.getByRole('button', {name: `Approve ${client.clientName}`}).click()
    await expect(page.getByText('Back at the MCP client')).toBeVisible()
    expect(callback).not.toBeNull()
    expect(`${callback.origin}${callback.pathname}`).toEqual(client.redirectUri)
    expect(callback.searchParams.get('code')).toMatch(/^ytac_/)
    expect(callback.searchParams.get('state')).toEqual(state)
})

test.describe('on a phone', () => {

    // A phone 360 px wide, minus `defaultBrowserType`, which Playwright refuses inside a group
    const {defaultBrowserType: _ignored, ...PIXEL} = devices['Pixel 5']
    test.use({...PIXEL, viewport: {width: 360, height: 740}})

    test('the consent page is not sent to the mobile UI, fits the screen, and Deny sends access_denied', async ({page, ontrack}) => {
        const client = await registerMCPOAuthClient(ontrack)
        const {challenge} = pkce()
        const state = generate('state-')

        let callback = null
        await page.route(`${new URL(client.redirectUri).origin}/**`, async (route) => {
            callback = new URL(route.request().url())
            await route.fulfill({status: 200, contentType: 'text/plain', body: 'Back at the MCP client'})
        })

        // Signing in from a phone lands on the mobile home
        await login(page, ontrack, undefined, undefined, {
            ready: page => page.getByTestId('mobile-screen-title'),
        })
        await page.goto(authorizeUrl(ontrack, {...client, challenge, state}))

        // Not redirected to the mobile UI, and no sideways scroll at 360 px
        await expect(page).toHaveURL(/\/oauth\/authorize\?/)
        const deny = page.getByRole('button', {name: `Deny ${client.clientName}`})
        await expect(deny).toBeVisible()
        await expectNoSidewaysScroll(page)

        await deny.click()
        await expect(page.getByText('Back at the MCP client')).toBeVisible()
        expect(callback.searchParams.get('error')).toEqual('access_denied')
        expect(callback.searchParams.get('code')).toBeNull()
        expect(callback.searchParams.get('state')).toEqual(state)
    })
})

test('an unknown client gets an error page, and no redirect', async ({page, ontrack}) => {
    const {challenge} = pkce()
    let redirected = false
    await page.route('http://127.0.0.1:65529/**', async (route) => {
        redirected = true
        await route.abort()
    })
    await login(page, ontrack)
    await page.goto(authorizeUrl(ontrack, {
        clientId: generate('unknown-client-'),
        redirectUri: 'http://127.0.0.1:65529/callback',
        challenge,
        state: 's',
    }))
    await expect(page.getByTestId('oauth-error')).toBeVisible()
    await expect(page.getByTestId('oauth-error-code')).toHaveText('invalid_client')
    expect(redirected).toBe(false)
})

test('the profile lists an authorized client, and revoking it removes it', async ({page, ontrack}) => {
    const client = await registerMCPOAuthClient(ontrack)
    await approveMCPOAuthAuthorization(ontrack, client)
    const grant = (await mcpOAuthGrants(ontrack)).find(it => it.client.clientId === client.clientId)
    expect(grant).toBeDefined()

    await login(page, ontrack)
    const profile = new UserProfilePage(page, ontrack)
    await profile.goTo()
    await profile.checkAuthorizedClient(grant.id, client.clientName)

    await profile.revokeAuthorizedClient(grant.id)
    const left = (await mcpOAuthGrants(ontrack)).filter(it => it.id === grant.id)
    expect(left).toEqual([])
})
