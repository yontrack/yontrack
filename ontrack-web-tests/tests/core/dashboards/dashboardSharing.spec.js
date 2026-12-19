const {expect} = require("@playwright/test");
const {test} = require("../../fixtures/connection");
const {login} = require("../login");
const {generate} = require("@ontrack/utils");
const {graphQLCall, graphQLCallMutation} = require("@ontrack/graphql");
const {createPrivateWidgetDefinition, findWidgetDefinition} = require("@ontrack/widgetDefinitions");

/**
 * A widget definition displaying the number of projects.
 */
const projectsDefinition = (name) => ({
    name,
    description: "Number of projects",
    query: "query Projects { projects { id } }",
    variables: [],
    view: {
        version: 1,
        blocks: [
            {type: "Stat", options: {title: "Projects", value: 12}},
        ],
    },
})

/**
 * Saves a private dashboard, owned by the user of the connection, with one configurable widget per
 * definition. It is not selected: it is opened by its URL.
 *
 * @return `{uuid, name}`
 */
const createPrivateDashboard = async (ontrack, definitions) => {
    const data = await graphQLCallMutation(
        ontrack.connection,
        'saveDashboard',
        `
            mutation SaveDashboard($name: String!, $widgets: [WidgetInstanceInput!]!) {
                saveDashboard(input: {name: $name, userScope: PRIVATE, widgets: $widgets, select: false}) {
                    dashboard { uuid name }
                    errors { message }
                }
            }
        `,
        {
            name: generate('sharing-'),
            widgets: definitions.map((definition, index) => ({
                key: "home/Configurable",
                config: {definition: definition.id, variables: {}},
                layout: {x: 0, y: index * 10, w: 12, h: 10},
            })),
        }
    )
    return data.saveDashboard.dashboard
}

const dashboardScope = async (ontrack, uuid) => {
    const data = await graphQLCall(ontrack.connection, `{ userDashboards { uuid userScope } }`)
    return data.userDashboards.find(it => it.uuid === uuid)?.userScope
}

test('sharing a dashboard offers to share the private widget definitions it uses, in one step', async ({page, ontrack}) => {
    const first = await createPrivateWidgetDefinition(ontrack.connection, projectsDefinition(generate('Private one ')))
    const second = await createPrivateWidgetDefinition(ontrack.connection, projectsDefinition(generate('Private two ')))
    const dashboard = await createPrivateDashboard(ontrack, [first, second])

    await login(page, ontrack)
    // By its URL: selecting it from the menu would make it the dashboard of the user for the next tests
    await page.goto(`${ontrack.connection.ui}/?dashboard=${dashboard.uuid}`)
    await expect(page.locator('.react-grid-item').filter({hasText: first.name})).toBeVisible()

    // Asking to share the dashboard
    await page.getByRole('button', {name: 'Dashboard', exact: true}).click()
    await page.getByText('Share current dashboard').click()

    // Nothing is shared before the confirmation, which names the private definitions
    const dialog = page.getByRole('dialog')
    await expect(dialog.locator('.ant-modal-confirm-title')).toHaveText('Sharing a dashboard')
    await expect(dialog.getByTestId('share-dashboard-confirmation'))
        .toContainText(`The "${dashboard.name}" dashboard will be visible to all users.`)
    await expect(dialog.getByTestId('share-dashboard-definitions')).toContainText('they will be shared too')
    await expect(dialog.getByTestId(`share-dashboard-definition-${first.id}`)).toHaveText(first.name)
    await expect(dialog.getByTestId(`share-dashboard-definition-${second.id}`)).toHaveText(second.name)
    // ... and tells that there is no way back
    await expect(dialog).toContainText('Sharing cannot be undone')
    expect(await dashboardScope(ontrack, dashboard.uuid)).toBe('PRIVATE')
    expect((await findWidgetDefinition(ontrack.connection, first.id)).scope).toBe('PRIVATE')

    // Accepting shares the dashboard and its definitions
    await dialog.getByRole('button', {name: 'Share the dashboard and its 2 widget definitions'}).click()
    await expect(dialog).not.toBeVisible()
    await expect.poll(() => dashboardScope(ontrack, dashboard.uuid)).toBe('SHARED')
    expect((await findWidgetDefinition(ontrack.connection, first.id)).scope).toBe('SHARED')
    expect((await findWidgetDefinition(ontrack.connection, second.id)).scope).toBe('SHARED')

    // The dashboard is now a shared one: it cannot be shared again
    await page.getByRole('button', {name: 'Dashboard', exact: true}).click()
    await expect(page.getByText('Edit current dashboard')).toBeVisible()
    await expect(page.getByText('Share current dashboard')).toHaveCount(0)
})

test('declining to share a dashboard leaves it and its widget definitions private', async ({page, ontrack}) => {
    const definition = await createPrivateWidgetDefinition(ontrack.connection, projectsDefinition(generate('Kept private ')))
    const dashboard = await createPrivateDashboard(ontrack, [definition])

    await login(page, ontrack)
    await page.goto(`${ontrack.connection.ui}/?dashboard=${dashboard.uuid}`)
    await expect(page.locator('.react-grid-item').filter({hasText: definition.name})).toBeVisible()

    await page.getByRole('button', {name: 'Dashboard', exact: true}).click()
    await page.getByText('Share current dashboard').click()

    const dialog = page.getByRole('dialog')
    await expect(dialog.getByTestId(`share-dashboard-definition-${definition.id}`)).toHaveText(definition.name)
    await expect(dialog.getByRole('button', {name: 'Share the dashboard and its widget definition'})).toBeVisible()
    await dialog.getByRole('button', {name: 'Cancel'}).click()
    await expect(dialog).not.toBeVisible()

    expect(await dashboardScope(ontrack, dashboard.uuid)).toBe('PRIVATE')
    expect((await findWidgetDefinition(ontrack.connection, definition.id)).scope).toBe('PRIVATE')
    // Still to be shared
    await page.getByRole('button', {name: 'Dashboard', exact: true}).click()
    await expect(page.getByText('Share current dashboard')).toBeVisible()
})
