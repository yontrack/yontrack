const {expect} = require("@playwright/test");
const {test} = require("../../fixtures/connection");
const {login} = require("../login");
const {generate} = require("@ontrack/utils");
const {graphQLCall, graphQLCallMutation} = require("@ontrack/graphql");
const {createSharedWidgetDefinition, republishWidgetDefinition} = require("@ontrack/widgetDefinitions");

/**
 * A widget definition listing the projects whose name matches a pattern, as links.
 */
const projectsDefinition = (name) => ({
    name,
    description: "Projects whose name matches a pattern",
    query: "query Projects($pattern: String) { projects(pattern: $pattern) { id name } }",
    variables: [
        {name: "pattern", label: "Pattern of the name", type: "STRING", required: true},
    ],
    view: {
        version: 1,
        blocks: [
            {
                type: "Table",
                options: {
                    rows: {"$path": "/projects"},
                    columns: [
                        {
                            title: "Matching project",
                            cell: {type: "EntityLink", options: {kind: "PROJECT", entity: {"$item": ""}}},
                        },
                    ],
                },
            },
        ],
    },
})

/**
 * Creates a shared dashboard and returns its UUID.
 *
 * @param widgets Lines of the YAML of its widgets, without their indentation; none for an empty dashboard
 */
const createDashboard = async (ontrack, widgets = []) => {
    const yaml = [
        `- name: "${generate('configurable-')}"`,
        widgets.length ? `  widgets:` : `  widgets: []`,
        ...widgets.map(line => `    ${line}`),
    ].join('\n')
    const data = await graphQLCallMutation(
        ontrack.connection,
        'applyDashboards',
        `
            mutation ApplyDashboards($yaml: String!) {
                applyDashboards(input: { yaml: $yaml }) {
                    dashboards { uuid name }
                    errors { message }
                }
            }
        `,
        {yaml}
    )
    return data.applyDashboards.dashboards[0].uuid
}

/**
 * Lines of the YAML of a configurable widget.
 */
const configurableWidget = (definitionId, variables) => [
    `- key: "home/Configurable"`,
    `  layout: {x: 0, y: 0, w: 12, h: 25}`,
    `  config:`,
    `    definition: "${definitionId}"`,
    `    variables: ${JSON.stringify(variables)}`,
]

/**
 * Displays a dashboard using its URL: selecting it from the menu would make it the dashboard of
 * the user for the next tests as well.
 */
const openDashboard = async (page, ontrack, uuid) => {
    await page.goto(`${ontrack.connection.ui}/?dashboard=${uuid}`)
}

/**
 * The cell of a widget, by its title.
 */
const widgetCell = (page, title) => page.locator('.react-grid-item').filter({hasText: title})

test('a published widget definition is added to a dashboard, configured and displays the result of its query', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const other = await ontrack.createProject()
    const definition = await createSharedWidgetDefinition(
        ontrack.connection,
        projectsDefinition(generate('Projects like '))
    )
    const dashboardUuid = await createDashboard(ontrack)

    await login(page, ontrack)
    await openDashboard(page, ontrack, dashboardUuid)

    // Entering the edition mode
    await page.getByRole('button', {name: 'Dashboard', exact: true}).click()
    await page.getByText('Edit current dashboard').click()
    await expect(page.getByText('Dashboard in edition mode')).toBeVisible()

    // The definition is offered beside the built-in widgets, by name and description
    await page.getByRole('button', {name: 'Add a widget...'}).click()
    const dialog = page.getByRole('dialog')
    await expect(dialog.getByText('Last active projects', {exact: true})).toBeVisible()
    // ... the configurable widget itself is not: it is nothing without a definition
    await expect(dialog.getByText('Configurable widget', {exact: true})).toHaveCount(0)
    await dialog.getByPlaceholder('Search for widgets').fill(definition.name)
    const card = dialog.getByTestId(`widget-definition-${definition.id}`)
    await expect(card).toContainText(definition.name)
    await expect(card).toContainText('Projects whose name matches a pattern')
    await card.getByRole('button').click()
    await expect(dialog).not.toBeVisible()

    // The cell is there, under the name of the definition, and tells that its required variable has no value yet
    const cell = widgetCell(page, definition.name)
    await expect(cell.getByTestId('widget-type')).toHaveText('Configurable widget')
    await expect(cell.getByTestId('widget-configuration-notice'))
        .toContainText('The variable "Pattern of the name" needs a value.')

    // Configuring the widget: the first command of the header is "Configure this widget"
    await cell.locator('.ant-card-head').getByRole('button').first().click()
    const pattern = cell.getByTestId('widget-variable-pattern')
    await expect(pattern).toBeVisible()

    // A required variable is enforced: the dashboard is not saved without it
    await page.getByRole('button', {name: 'Save dashboard'}).click()
    await expect(cell.getByText('Pattern of the name is required.')).toBeVisible()
    await expect(page.getByText('Dashboard in edition mode')).toBeVisible()

    // Filling the variable and saving the dashboard
    await pattern.fill(project.name)
    await page.getByRole('button', {name: 'Save dashboard'}).click()
    await expect(page.getByText('Dashboard in edition mode')).not.toBeVisible()

    // The query ran with the value of the cell, and its result is displayed by the view
    await expect(cell.getByRole('columnheader', {name: 'Matching project'})).toBeVisible()
    await expect(cell.getByRole('link', {name: project.name, exact: true})).toBeVisible()
    await expect(cell.getByRole('link', {name: other.name, exact: true})).toHaveCount(0)

    // ... and still after the page is loaded again: the configuration was saved
    await page.reload()
    await expect(widgetCell(page, definition.name).getByRole('link', {name: project.name, exact: true})).toBeVisible()
})

test('a widget whose definition does not exist shows a notice', async ({page, ontrack}) => {
    const dashboardUuid = await createDashboard(
        ontrack,
        configurableWidget(generate('no-such-definition-'), {pattern: "any"})
    )

    await login(page, ontrack)
    await openDashboard(page, ontrack, dashboardUuid)

    await expect(page.getByTestId('widget-definition-unavailable'))
        .toContainText('The definition of this widget no longer exists, or you cannot see it.')
})

test('a widget whose values no longer match the variables of its definition shows a configuration notice', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const content = projectsDefinition(generate('Projects like '))
    const definition = await createSharedWidgetDefinition(ontrack.connection, content)
    const dashboardUuid = await createDashboard(
        ontrack,
        configurableWidget(definition.id, {pattern: project.name})
    )

    await login(page, ontrack)
    await openDashboard(page, ontrack, dashboardUuid)

    // The values match the definition
    const cell = widgetCell(page, definition.name)
    await expect(cell.getByRole('link', {name: project.name, exact: true})).toBeVisible()

    // The definition gets another variable
    await republishWidgetDefinition(ontrack.connection, definition.id, {
        ...content,
        variables: [
            ...content.variables,
            {name: "limit", label: "Number of projects", type: "NUMBER", required: false},
        ],
    })
    await page.reload()

    // The query is not run any longer: the cell tells what to configure
    const notice = cell.getByTestId('widget-configuration-notice')
    await expect(notice).toContainText('The configuration of this widget does not match its definition.')
    await expect(notice).toContainText('The variable "Number of projects" was added to the definition.')
    await expect(cell.getByRole('link', {name: project.name, exact: true})).toHaveCount(0)
})

test('a widget whose definition holds a mutation refuses to run it', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const definition = await createSharedWidgetDefinition(
        ontrack.connection,
        projectsDefinition(generate('Projects like '))
    )
    const dashboardUuid = await createDashboard(
        ontrack,
        configurableWidget(definition.id, {pattern: project.name})
    )

    // Publishing a definition refuses a mutation: the browser is given one all the same, in place
    // of the query of the definition, as if it had been stored some other way
    const victim = generate('never-created-')
    const mutation = `mutation Projects($pattern: String) { createProject(input: {name: "${victim}", description: $pattern}) { errors { message } } }`
    const requests = []
    await page.route('**/api/protected/graphql', async route => {
        const request = route.request().postDataJSON()
        requests.push(request.query)
        if (request.query.includes('widgetDefinition(id: $id)')) {
            const response = await route.fetch()
            const json = await response.json()
            json.widgetDefinition.query = mutation
            await route.fulfill({response, json})
        } else {
            await route.continue()
        }
    })

    await login(page, ontrack)
    await openDashboard(page, ontrack, dashboardUuid)

    // The widget says that it did not run it
    const notice = widgetCell(page, definition.name).getByTestId('widget-query-refused')
    await expect(notice).toContainText('The query of this widget was not run.')
    await expect(notice).toContainText('Only a query can run in a widget: this one is a mutation.')

    // ... and it did not: the mutation never left the browser, and created nothing
    expect(requests.some(it => it.includes('widgetDefinition(id: $id)'))).toBe(true)
    expect(requests.some(it => it.includes('createProject'))).toBe(false)
    const data = await graphQLCall(
        ontrack.connection,
        `query Projects($name: String!) { projects(name: $name) { id } }`,
        {name: victim}
    )
    expect(data.projects).toEqual([])
})
