const {expect} = require("@playwright/test");
const {test} = require("../../fixtures/connection");
const {login} = require("../login");
const {generate} = require("@ontrack/utils");
const {graphQLCallMutation} = require("@ontrack/graphql");
const {createSharedWidgetDefinition, findWidgetDefinition} = require("@ontrack/widgetDefinitions");
const {WidgetLibraryPage} = require("./widgetLibrary");
const {WidgetDesignerPage} = require("./widgetDesigner");

/**
 * A view displaying one number under a title: how many projects the query returned.
 */
const countView = (title) => ({
    version: 1,
    blocks: [
        {
            type: "Stat",
            options: {
                title,
                value: {"$path": "/projects", transforms: [{type: "count"}]},
            },
        },
    ],
})

/**
 * Saves a private dashboard with one built-in widget, owned by the user of the connection. It is
 * not selected: it is opened by its URL.
 *
 * @return Its UUID
 */
const createPrivateDashboard = async (ontrack) => {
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
            name: generate('designer-'),
            widgets: [{
                key: "home/LastActiveProjects",
                config: {count: 2},
                layout: {x: 0, y: 0, w: 12, h: 10},
            }],
        }
    )
    return data.saveDashboard.dashboard.uuid
}

/**
 * Creates a shared dashboard with one configurable widget on a definition, and returns its UUID.
 * In YAML, a widget refers to its definition by name.
 */
const createDashboardUsing = async (ontrack, definition) => {
    const yaml = [
        `- name: "${generate('designer-')}"`,
        `  widgets:`,
        `    - key: "home/Configurable"`,
        `      layout: {x: 0, y: 0, w: 12, h: 25}`,
        `      config:`,
        `        definition: ${JSON.stringify(definition.name)}`,
        `        variables: {}`,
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

test('a widget definition is created from a dashboard, written, published and placed on that dashboard', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const dashboardUuid = await createPrivateDashboard(ontrack)
    const name = generate('Designed ')

    await login(page, ontrack)
    await openDashboard(page, ontrack, dashboardUuid)

    // "Add a widget" on a dashboard in edition offers to create a definition
    await page.getByRole('button', {name: 'Dashboard', exact: true}).click()
    await page.getByText('Edit current dashboard').click()
    await expect(page.getByText('Dashboard in edition mode')).toBeVisible()
    await page.getByRole('button', {name: 'Add a widget...'}).click()
    await page.getByTestId('widget-selection-create-definition').click()
    await page.getByRole('button', {name: 'Open the designer'}).click()

    // The designer opens on a new draft, which starts with something to display
    const designer = new WidgetDesignerPage(page, ontrack)
    const draftId = await designer.checkLoaded()
    expect((await findWidgetDefinition(ontrack.connection, draftId)).state).toBe('DRAFT')
    await expect(designer.previewWidget().getByText('Projects', {exact: true})).toBeVisible()
    // ... but no name: it cannot be published as it is
    await expect(designer.problems('header')).toContainText('A widget definition needs a name to be published.')
    await expect(designer.publishButton()).toBeDisabled()

    // Name and description in the header
    await designer.name().fill(name)
    await designer.description().fill('Projects whose name matches a pattern')

    // The query, its variable, and the view
    await designer.setQuery('query Projects($pattern: String) {\n  projects(pattern: $pattern) {\n    id\n    name\n  }\n}')
    // ... the variable of the query is not declared yet: the problem is against the query
    await expect(designer.problems('query')).toBeVisible()
    await expect(designer.tab('query')).toContainText('1')
    await designer.addTextVariable({name: 'pattern', label: 'Pattern of the name'})
    await designer.setView(countView('Matching projects'))
    await designer.checkSaved()
    await expect(designer.problems('query')).toHaveCount(0)
    await expect(designer.problems('header')).toHaveCount(0)

    // The preview runs the query as the user, with a sample value for the variable
    await designer.sampleValue('pattern').fill(project.name)
    const preview = designer.previewWidget()
    await expect(preview.getByText('Matching projects', {exact: true})).toBeVisible()
    await expect(preview.getByText('1', {exact: true})).toBeVisible()
    // ... and the raw result can be shown
    await page.getByTestId('widget-designer-preview-raw').click()
    await expect(page.getByTestId('widget-designer-preview-raw-result')).toContainText(project.name)

    // Publishing goes back to the dashboard, in edition, with the definition placed on it
    await designer.publish()
    await expect(page).toHaveURL(new RegExp(`/\\?dashboard=${dashboardUuid}$`))
    await expect(page.getByText('Dashboard in edition mode')).toBeVisible()
    const cell = widgetCell(page, name)
    await expect(cell.getByTestId('widget-type')).toHaveText('Configurable widget')
    const published = await findWidgetDefinition(ontrack.connection, draftId)
    expect(published.state).toBe('PUBLISHED')
    expect(published.scope).toBe('PRIVATE')

    // Once saved, the dashboard displays it
    await page.getByRole('button', {name: 'Save dashboard'}).click()
    await expect(page.getByText('Dashboard in edition mode')).not.toBeVisible()
    await expect(cell.getByText('Matching projects', {exact: true})).toBeVisible()
    // ... and still does after a reload
    await page.reload()
    await expect(widgetCell(page, name).getByText('Matching projects', {exact: true})).toBeVisible()
})

test('a draft is saved by itself, and is found again from the widget library', async ({page, ontrack}) => {
    const name = generate('Unfinished ')

    await login(page, ontrack)
    const library = new WidgetLibraryPage(page, ontrack)
    await library.goTo()

    // "New" opens the designer on a new draft
    await page.getByTestId('widget-library-new').click()
    const designer = new WidgetDesignerPage(page, ontrack)
    const draftId = await designer.checkLoaded()

    // No button to save: writing is enough
    await designer.name().fill(name)
    await designer.description().fill('Work in progress')
    await designer.setView(countView('Unfinished title'))
    await designer.checkSaved()
    await expect(page.getByRole('button', {name: /save/i})).toHaveCount(0)

    // Leaving for the library: the draft is among the drafts of the user
    await page.getByRole('link', {name: 'Close'}).click()
    await library.checkLoaded()
    await expect(library.draftRow(draftId)).toContainText(name)
    await expect(library.draftRow(draftId)).toContainText('New definition')

    // Coming back to it
    await page.getByTestId(`widget-definition-edit-${draftId}`).click()
    expect(await designer.checkLoaded()).toBe(draftId)
    await expect(designer.name()).toHaveValue(name)
    await expect(designer.description()).toHaveValue('Work in progress')
    await designer.tab('view').click()
    await expect(designer.editor('view')).toContainText('Unfinished title')
    await expect(designer.previewWidget().getByText('Unfinished title', {exact: true})).toBeVisible()
    // It is still a draft
    expect((await findWidgetDefinition(ontrack.connection, draftId)).state).toBe('DRAFT')
})

test('editing a published widget definition leaves the dashboards on the published one until the draft is published', async ({page, ontrack}) => {
    const definition = await createSharedWidgetDefinition(ontrack.connection, {
        name: generate('Republished '),
        description: "Number of projects",
        query: "query Projects { projects { id } }",
        variables: [],
        view: countView('Title before'),
    })
    const dashboardUuid = await createDashboardUsing(ontrack, definition)

    await login(page, ontrack)
    const library = new WidgetLibraryPage(page, ontrack)
    await library.goTo()

    // "Edit" on a published definition opens a draft beside it
    await page.getByTestId(`widget-definition-edit-${definition.id}`).click()
    const designer = new WidgetDesignerPage(page, ontrack)
    // The page is first at the address of the definition, then at the one of its draft
    await designer.checkLoaded()
    await expect.poll(() => designer.draftId()).not.toBe(definition.id)
    const draftId = designer.draftId()
    await expect(page.getByTestId('widget-designer-draft-of')).toContainText(definition.name)
    await expect(designer.name()).toHaveValue(definition.name)
    // A shared definition stays shared
    await expect(designer.scope()).toContainText('Shared')

    await designer.setView(countView('Title after'))
    await designer.checkSaved()
    await expect(designer.previewWidget().getByText('Title after', {exact: true})).toBeVisible()

    // The dashboard still displays the published definition
    await openDashboard(page, ontrack, dashboardUuid)
    const cell = widgetCell(page, definition.name)
    await expect(cell.getByText('Title before', {exact: true})).toBeVisible()
    await expect(cell.getByText('Title after', {exact: true})).toHaveCount(0)

    // "Edit" on the definition again comes back to the same draft
    await library.goTo()
    await expect(library.definitionRow(definition.id).getByText('Draft in progress', {exact: true})).toBeVisible()
    await page.getByTestId(`widget-definition-edit-${definition.id}`).click()
    expect(await designer.checkLoaded()).toBe(draftId)
    await designer.tab('view').click()
    await expect(designer.editor('view')).toContainText('Title after')

    // Publishing replaces the content of the definition, and goes back to the library
    await designer.publish()
    await library.checkLoaded()
    await expect(library.draftRow(draftId)).toHaveCount(0)
    await expect(library.definitionRow(definition.id).getByText('Draft in progress', {exact: true})).toHaveCount(0)
    expect(await findWidgetDefinition(ontrack.connection, draftId)).toBeNull()

    // ... and the dashboard displays the new content, under the same definition
    await openDashboard(page, ontrack, dashboardUuid)
    await expect(cell.getByText('Title after', {exact: true})).toBeVisible()
})

test('a widget definition whose query is a mutation is not published', async ({page, ontrack}) => {
    const name = generate('Mutation ')

    await login(page, ontrack)
    const library = new WidgetLibraryPage(page, ontrack)
    await library.goTo()
    await page.getByTestId('widget-library-new').click()
    const designer = new WidgetDesignerPage(page, ontrack)
    const draftId = await designer.checkLoaded()

    await designer.name().fill(name)
    await designer.checkSaved()
    await expect(designer.publishButton()).toBeEnabled()

    // A mutation: a problem against the query, shown on its tab
    await designer.setQuery(`mutation Create {\n  createProject(input: {name: "${generate('never-')}"}) {\n    errors {\n      message\n    }\n  }\n}`)
    await designer.checkSaved()
    await expect(designer.problems('query')).toBeVisible()
    await expect(designer.tab('query')).toContainText('1')
    // ... which is not run for the preview
    await expect(page.getByTestId('widget-designer-preview-refused')).toBeVisible()
    // ... and the publication is refused
    await expect(designer.publishButton()).toBeDisabled()
    expect((await findWidgetDefinition(ontrack.connection, draftId)).state).toBe('DRAFT')

    // A query again: the problem goes, and the definition is published
    await designer.setQuery('query Projects {\n  projects {\n    id\n  }\n}')
    await designer.checkSaved()
    await expect(designer.problems('query')).toHaveCount(0)
    await designer.publish()
    await library.checkLoaded()
    await expect(library.definitionRow(draftId)).toContainText(name)
    expect((await findWidgetDefinition(ontrack.connection, draftId)).state).toBe('PUBLISHED')
})
