const {expect} = require("@playwright/test");
const {test} = require("../../fixtures/connection");
const {login} = require("../login");
const {generate} = require("@ontrack/utils");
const {graphQLCall} = require("@ontrack/graphql");
const {findWidgetDefinition} = require("@ontrack/widgetDefinitions");
const {WidgetLibraryPage} = require("./widgetLibrary");
const {WidgetDesignerPage} = require("./widgetDesigner");

/**
 * The conversation with the widget-designer assistant, on the designer page, against Yontrack
 * itself (#2255): the test stack runs the assistant on the `mock` provider, with the scripts of
 * `compose/ai/mock-scripts.json`. The first message names its script with `[mock:<name>]`, the
 * rest of it being the `{{input}}` of the script.
 *
 * The states a shared instance does not reach on demand - a session gone with the retention, a
 * provider failing, a budget nearly used - are in `widgetDesignerAssistant.spec.js`, scripted in
 * the browser.
 */

const conversation = (page) => page.getByTestId("widget-designer-conversation")

const sendMessage = async (page, text) => {
    await page.getByTestId("widget-designer-assistant-message").fill(text)
    await page.getByTestId("widget-designer-assistant-send").click()
}

/**
 * Opens the designer on a new draft, from the widget library.
 *
 * @return The ID of the draft
 */
const newDraft = async (page, ontrack) => {
    const library = new WidgetLibraryPage(page, ontrack)
    await library.goTo()
    await page.getByTestId('widget-library-new').click()
    return new WidgetDesignerPage(page, ontrack).checkLoaded()
}

/**
 * The tokens which remain today to the user of the connection - who is the one signed in.
 */
const remainingTokens = async (ontrack) => {
    const data = await graphQLCall(ontrack.connection, `{ aiAssistantDailyBudget { remaining } }`)
    return data.aiAssistantDailyBudget.remaining
}

const storedQuery = async (ontrack, id) => {
    const data = await graphQLCall(
        ontrack.connection,
        `query StoredQuery($id: String!) { widgetDefinition(id: $id) { query } }`,
        {id}
    )
    return data.widgetDefinition?.query
}

test('from a first message to an accepted proposal and a published definition', async ({page, ontrack}) => {
    const title = generate('Assisted ')
    const name = generate('Assisted definition ')

    await login(page, ontrack)
    const draftId = await newDraft(page, ontrack)
    const designer = new WidgetDesignerPage(page, ontrack)

    // The conversation is there, the instance enabling the assistant
    await expect(conversation(page)).toBeVisible()
    await expect(page.getByTestId("widget-designer-assistant-notice"))
        .toContainText("sent to the AI provider configured for Yontrack")
    const before = await remainingTokens(ontrack)
    await expect(page.getByTestId("widget-designer-assistant-budget"))
        .toContainText(`${before.toLocaleString('en-US')} tokens left today`)

    // The two models of the test stack: the user chooses before the first message
    const model = page.getByTestId("widget-designer-assistant-model")
    await expect(model).toBeVisible()
    await model.locator('.ant-select').click()
    await page.getByTitle("mock-large").click()
    await expect(model).toContainText("mock-large")

    await designer.name().fill(name)
    await sendMessage(page, `[mock:designer] ${title}`)

    // The steps, as the engine stores them: the real tools, an invalid proposal never offered...
    await expect(conversation(page).getByText("Let me look at the blocks.")).toBeVisible()
    await expect(conversation(page).getByText("Lists the blocks a view can use")).toBeVisible()
    await expect(page.getByTestId("widget-designer-assistant-invalid-proposal")).toContainText("problem")
    await expect(page.getByTestId("widget-designer-assistant-proposal-c2")).toHaveCount(0)
    // ... and the valid one, with its preview
    await expect(conversation(page).getByText("Here is a widget showing the number of projects.")).toBeVisible()
    const proposal = page.getByTestId("widget-designer-assistant-proposal-c3")
    await expect(proposal.getByText(title, {exact: true})).toBeVisible()
    // The model of the session is set, and the tokens of the four calls are counted
    await expect(model).toHaveCount(0)
    await expect(conversation(page)).toContainText("mock-large")
    await expect(page.getByTestId("widget-designer-assistant-budget"))
        .toContainText(`${(before - 4800).toLocaleString('en-US')} tokens left today`)

    // The assistant saved nothing: accepting is the user's, and saves the draft
    await proposal.getByTestId("widget-designer-assistant-accept").click()
    await expect(proposal.getByTestId("widget-designer-assistant-accepted")).toBeVisible()
    await designer.checkSaved()
    await expect(designer.previewWidget().getByText(title, {exact: true})).toBeVisible()
    await expect.poll(() => storedQuery(ontrack, draftId)).toContain('projects')
    expect((await findWidgetDefinition(ontrack.connection, draftId)).name).toBe(name)

    // The definition is published as any other
    await designer.publish()
    await new WidgetLibraryPage(page, ontrack).checkLoaded()
    const published = await findWidgetDefinition(ontrack.connection, draftId)
    expect(published.state).toBe('PUBLISHED')
    expect(published.name).toBe(name)
})

test('a user who may not use the assistant gets the manual editor only', async ({page, ontrack}) => {
    // The demo user holds no role giving the assistant
    await login(page, ontrack, "demo@ontrack.local", "demo")
    await newDraft(page, ontrack)
    const designer = new WidgetDesignerPage(page, ontrack)

    await expect(designer.editor('query')).toBeVisible()
    await expect(designer.preview()).toBeVisible()
    await expect(conversation(page)).toHaveCount(0)
    await expect(page.getByTestId(/^widget-designer-assistant/)).toHaveCount(0)
})
