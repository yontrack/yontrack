const {expect} = require("@playwright/test");
const {test} = require("../../fixtures/connection");
const {login} = require("../login");
const {generate} = require("@ontrack/utils");
const {graphQLCall} = require("@ontrack/graphql");
const {WidgetLibraryPage} = require("./widgetLibrary");
const {WidgetDesignerPage} = require("./widgetDesigner");

/**
 * The Blocks tab of the widget designer (#2286): the view built in a form generated from the
 * schema of the views, its bindings picked from the result of the preview; and the preview
 * expanded to the whole width.
 */

/**
 * Opens the designer on a new draft, from the widget library.
 */
const newDraft = async (page, ontrack) => {
    await login(page, ontrack)
    const library = new WidgetLibraryPage(page, ontrack)
    await library.goTo()
    await page.getByTestId('widget-library-new').click()
    const designer = new WidgetDesignerPage(page, ontrack)
    const draftId = await designer.checkLoaded()
    return {library, designer, draftId}
}

const viewOf = async (ontrack, id) => {
    const data = await graphQLCall(
        ontrack.connection,
        `query WidgetDefinition($id: String!) { widgetDefinition(id: $id) { state view } }`,
        {id}
    )
    return data.widgetDefinition
}

test('a view is built in the Blocks tab, with a dataset and a binding picked from the preview, and published', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const {library, designer, draftId} = await newDraft(page, ontrack)

    await designer.name().fill(generate('Blocks '))
    await designer.setQuery('query Projects($pattern: String) {\n  projects(pattern: $pattern) {\n    id\n    name\n  }\n}')
    await designer.addTextVariable({name: 'pattern', label: 'Pattern of the name'})
    await designer.checkSaved()
    await designer.sampleValue('pattern').fill(project.name)
    // The starter view counts the projects
    await expect(designer.previewWidget().getByText('1', {exact: true})).toBeVisible()

    // A dataset, its pointer picked in the result of the preview
    await designer.addDataset('matching')
    await designer.pick('widget-designer-dataset-binding', '/projects')
    await expect(designer.resolved('widget-designer-dataset-binding')).toContainText('[1 item]')

    // A block, whose content is a binding to the dataset, picked as well
    await designer.addBlock('Text')
    await expect(designer.outlineNode('blocks.1')).toBeVisible()
    await page.getByTestId('widget-designer-option-content-mode').getByText('Binding', {exact: true}).click()
    await page.getByTestId('widget-designer-option-content-binding-source').getByText('$data', {exact: true}).click()
    await designer.pick('widget-designer-option-content-binding', '/matching/0/name')
    await expect(designer.resolved('widget-designer-option-content-binding')).toContainText(project.name)

    // The JSON of the view is rewritten, and the preview shows the block once saved
    await designer.checkSaved()
    await expect(designer.previewWidget().getByText(project.name, {exact: true})).toBeVisible()
    await designer.tab('view').click()
    await expect(designer.editor('view')).toContainText('"$data": "/matching/0/name"')

    // Published as built
    await designer.publish()
    await library.checkLoaded()
    const published = await viewOf(ontrack, draftId)
    expect(published.state).toBe('PUBLISHED')
    expect(published.view.datasets).toEqual({matching: {"$path": "/projects"}})
    expect(published.view.blocks.map(it => it.type)).toEqual(['Stat', 'Text'])
    expect(published.view.blocks[1].options.content).toEqual({"$data": "/matching/0/name"})
})

test('the preview is expanded to the whole width, and collapsed again', async ({page, ontrack}) => {
    const {designer} = await newDraft(page, ontrack)
    const editor = page.getByTestId('widget-designer-editor')

    await expect(designer.expandToggle()).toHaveAttribute('aria-pressed', 'false')
    await expect(editor).toBeVisible()

    await designer.expandToggle().click()
    await expect(designer.expandToggle()).toHaveAttribute('aria-pressed', 'true')
    await expect(editor).toBeHidden()
    await expect(designer.previewWidget()).toBeVisible()
    // The header stays
    await expect(designer.name()).toBeVisible()

    // The button collapses it
    await designer.expandToggle().click()
    await expect(editor).toBeVisible()

    // ... and so does Escape
    await designer.expandToggle().click()
    await expect(editor).toBeHidden()
    await page.keyboard.press('Escape')
    await expect(editor).toBeVisible()
    await expect(designer.expandToggle()).toHaveAttribute('aria-pressed', 'false')

    // The state is never remembered
    await designer.expandToggle().click()
    await page.reload()
    await designer.checkLoaded()
    await expect(designer.expandToggle()).toHaveAttribute('aria-pressed', 'false')
    await expect(editor).toBeVisible()
})
