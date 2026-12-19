const {expect} = require("@playwright/test");
const {test} = require("../../fixtures/connection");
const {login} = require("../login");
const {generate} = require("@ontrack/utils");
const {graphQLCall, graphQLCallMutation} = require("@ontrack/graphql");
const {
    createPrivateWidgetDefinition,
    createSharedWidgetDefinition,
    createWidgetDefinitionDraft,
    findWidgetDefinition,
    openWidgetDefinitionDraft,
} = require("@ontrack/widgetDefinitions");
const {WidgetLibraryPage} = require("./widgetLibrary");

/**
 * A widget definition displaying the number of projects.
 */
const projectsDefinition = (name, description = "Number of projects") => ({
    name,
    description,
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
 * Saves a private dashboard with one configurable widget on a definition, which is then in use.
 * It is not selected.
 */
const useOnDashboard = async (ontrack, definition) => {
    await graphQLCallMutation(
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
            name: generate('library-'),
            widgets: [{
                key: "home/Configurable",
                config: {definition: definition.id, variables: {}},
                layout: {x: 0, y: 0, w: 12, h: 10},
            }],
        }
    )
}

const currentUserFullName = async (ontrack) => {
    const data = await graphQLCall(ontrack.connection, `{ user { account { fullName } } }`)
    return data.user.account.fullName
}

test('the widget library lists the published definitions and the drafts of the user', async ({page, ontrack}) => {
    const shared = await createSharedWidgetDefinition(
        ontrack.connection,
        projectsDefinition(generate('Shared '), generate('Shared description '))
    )
    const privateOne = await createPrivateWidgetDefinition(ontrack.connection, projectsDefinition(generate('Private ')))
    const newDraft = await createWidgetDefinitionDraft(ontrack.connection, projectsDefinition(generate('New draft ')))
    const openedDraft = await openWidgetDefinitionDraft(ontrack.connection, privateOne.id)
    const owner = await currentUserFullName(ontrack)

    await login(page, ontrack)
    // Who edits dashboards has the entry in the user menu
    const library = new WidgetLibraryPage(page, ontrack)
    await library.goToThroughUserMenu()
    await expect(page).toHaveURL(/\/core\/dashboards\/widget-library$/)

    // The published definitions: name, description, scope, owner
    const sharedRow = library.definitionRow(shared.id)
    await expect(sharedRow).toContainText(shared.name)
    await expect(sharedRow).toContainText('Shared description ')
    await expect(sharedRow.getByText('Shared', {exact: true})).toBeVisible()
    await expect(sharedRow.getByText(owner, {exact: true})).toBeVisible()

    const privateRow = library.definitionRow(privateOne.id)
    await expect(privateRow).toContainText(privateOne.name)
    await expect(privateRow.getByText('Private', {exact: true})).toBeVisible()
    // ... and the one which has a draft opened on it says so
    await expect(privateRow.getByText('Draft in progress', {exact: true})).toBeVisible()
    await expect(sharedRow.getByText('Draft in progress', {exact: true})).toHaveCount(0)

    // The drafts are in their own list, each saying where it comes from
    await expect(library.definitionRow(newDraft.id)).toHaveCount(0)
    await expect(library.draftRow(newDraft.id)).toContainText(newDraft.name)
    await expect(library.draftRow(newDraft.id)).toContainText('New definition')
    await expect(library.draftRow(openedDraft.id)).toContainText(`Changes to "${privateOne.name}"`)

    // A shared definition is not shared again, and a draft is never shared
    await expect(library.shareButton(privateOne.id)).toBeVisible()
    await expect(library.shareButton(shared.id)).toHaveCount(0)
    await expect(library.shareButton(newDraft.id)).toHaveCount(0)
})

test('a private widget definition is shared from the library, after a confirmation', async ({page, ontrack}) => {
    const definition = await createPrivateWidgetDefinition(ontrack.connection, projectsDefinition(generate('To share ')))

    await login(page, ontrack)
    const library = new WidgetLibraryPage(page, ontrack)
    await library.goTo()
    await expect(library.definitionRow(definition.id).getByText('Private', {exact: true})).toBeVisible()

    // Declining leaves it private
    await library.shareButton(definition.id).click()
    const dialog = library.dialog()
    await expect(dialog.getByTestId('share-widget-definition-confirmation'))
        .toContainText(`The "${definition.name}" widget definition will be visible to all users`)
    await expect(dialog).toContainText('Sharing cannot be undone')
    await dialog.getByRole('button', {name: 'Cancel'}).click()
    await expect(dialog).not.toBeVisible()
    expect((await findWidgetDefinition(ontrack.connection, definition.id)).scope).toBe('PRIVATE')

    // Accepting shares it
    await library.shareButton(definition.id).click()
    await dialog.getByRole('button', {name: 'Share the widget definition'}).click()
    await expect(dialog).not.toBeVisible()
    await expect(library.definitionRow(definition.id).getByText('Shared', {exact: true})).toBeVisible()
    expect((await findWidgetDefinition(ontrack.connection, definition.id)).scope).toBe('SHARED')
    // ... for good
    await expect(library.shareButton(definition.id)).toHaveCount(0)
})

test('a draft and a widget definition are deleted from the library, unless the definition is in use', async ({page, ontrack}) => {
    const unused = await createPrivateWidgetDefinition(ontrack.connection, projectsDefinition(generate('Unused ')))
    const used = await createPrivateWidgetDefinition(ontrack.connection, projectsDefinition(generate('Used ')))
    await useOnDashboard(ontrack, used)
    const draft = await createWidgetDefinitionDraft(ontrack.connection, projectsDefinition(generate('Draft ')))

    await login(page, ontrack)
    const library = new WidgetLibraryPage(page, ontrack)
    await library.goTo()
    const dialog = library.dialog()

    // Deleting a draft
    await expect(library.draftRow(draft.id)).toBeVisible()
    await library.deleteButton(draft.id).click()
    await expect(dialog).toContainText(`Do you really want to delete the "${draft.name}" draft?`)
    await dialog.getByRole('button', {name: 'Delete', exact: true}).click()
    await expect(library.draftRow(draft.id)).toHaveCount(0)
    expect(await findWidgetDefinition(ontrack.connection, draft.id)).toBeNull()

    // A definition in use is not deleted: the server says why, and by how many dashboards
    await library.delete(used.id)
    await expect(page.getByText(`The widget definition "${used.name}" cannot be deleted: it is used by 1 dashboard.`))
        .toBeVisible()
    await page.getByRole('button', {name: 'OK', exact: true}).click()
    await expect(library.definitionRow(used.id)).toBeVisible()
    expect(await findWidgetDefinition(ontrack.connection, used.id)).not.toBeNull()

    // A definition which no dashboard uses is deleted
    await library.delete(unused.id)
    await expect(library.definitionRow(unused.id)).toHaveCount(0)
    expect(await findWidgetDefinition(ontrack.connection, unused.id)).toBeNull()
})
