const {expect} = require("@playwright/test");
const {test} = require("../../fixtures/connection");
const {login} = require("../login");
const {generate} = require("@ontrack/utils");
const {WidgetLibraryPage} = require("./widgetLibrary");
const {WidgetDesignerPage} = require("./widgetDesigner");
const {mockDesignerAssistant, reply, results} = require("./designerAssistant");

/**
 * The conversation with the widget-designer assistant, on the designer page (#2254): the states
 * which a shared instance does not reach on demand - a session gone with the retention, a provider
 * failing, a budget nearly used up.
 *
 * The assistant is scripted in the browser (`designerAssistant.js`). The drafts, their checks and
 * their publication are Yontrack's. The way from a first message to a published definition runs
 * against the assistant of the test stack itself, on the `mock` provider:
 * `widgetDesignerAssistantMockProvider.spec.js` (#2255).
 */

const proposedView = (title) => ({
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

test('reopening a draft shows its conversation, and a new one starts with a message once it is gone', async ({page, ontrack}) => {
    const title = generate('Resumed ')
    const assistant = await mockDesignerAssistant(page, {
        turns: [[reply("A first answer.")], [reply("A second answer.")]],
    })

    await login(page, ontrack)
    const draftId = await newDraft(page, ontrack)
    const designer = new WidgetDesignerPage(page, ontrack)
    // A single model: nothing to choose
    await expect(conversation(page)).toBeVisible()
    await expect(page.getByTestId("widget-designer-assistant-model")).toHaveCount(0)
    await expect(page.getByTestId("widget-designer-assistant-message")).toBeVisible()

    // Opening and reopening the draft starts no session, nor says that a conversation is gone (#2265)
    await page.reload()
    expect(await designer.checkLoaded()).toBe(draftId)
    await expect(page.getByTestId("widget-designer-assistant-message")).toBeVisible()
    await expect(page.getByTestId("widget-designer-assistant-expired")).toHaveCount(0)
    expect(assistant.starts()).toBe(0)

    // The first message starts it
    await sendMessage(page, "A first message")
    await expect(conversation(page).getByText("A first answer.")).toBeVisible()
    expect(assistant.starts()).toBe(1)
    await designer.setView(proposedView(title))
    await designer.checkSaved()

    // Reopened, the page shows the conversation of the draft
    await page.reload()
    expect(await designer.checkLoaded()).toBe(draftId)
    await expect(conversation(page).getByText("A first message")).toBeVisible()
    await expect(conversation(page).getByText("A first answer.")).toBeVisible()
    await expect(page.getByTestId("widget-designer-assistant-expired")).toHaveCount(0)
    // ... and it carries on
    await sendMessage(page, "A second message")
    await expect(conversation(page).getByText("A second answer.")).toBeVisible()

    // The conversation is gone - the retention deleted it: the page says so, and the next message
    // starts a new one from the draft as it is
    assistant.expire(draftId)
    await page.reload()
    expect(await designer.checkLoaded()).toBe(draftId)
    await expect(page.getByTestId("widget-designer-assistant-expired"))
        .toContainText("The previous conversation about this draft no longer exists")
    await expect(conversation(page).getByText("A first message")).toHaveCount(0)
    await designer.tab('view').click()
    await expect(designer.editor('view')).toContainText(title)
    expect(assistant.sessions.size).toBe(0)
    await sendMessage(page, "Starting again")
    await expect(conversation(page).getByText("A first answer.")).toBeVisible()
    await expect(page.getByTestId("widget-designer-assistant-expired")).toHaveCount(0)
    expect(assistant.sessions.size).toBe(1)
})

test('a failed turn and a cap reached are shown in the conversation, and the page carries on', async ({page, ontrack}) => {
    const name = generate('Capped ')
    await mockDesignerAssistant(page, {
        budget: {budget: 10000, used: 8000},
        turns: [
            [{kind: "ERROR", text: "The AI provider did not answer in time."}],
            [
                {...reply("Looking at the schema.", {id: "c1", name: "graphql_search_schema", arguments: {query: "project"}}), inputTokens: 1800, outputTokens: 200},
                results(["c1", "graphql_search_schema", {error: "The tool failed."}]),
                {kind: "CAP_REACHED", text: "Your daily token budget is used up. It is renewed at midnight UTC.", cap: "DAILY_BUDGET"},
            ],
        ],
    })

    await login(page, ontrack)
    await newDraft(page, ontrack)
    const designer = new WidgetDesignerPage(page, ontrack)
    await expect(page.getByTestId("widget-designer-assistant-budget")).toContainText("2,000 tokens left today")

    // A failure of the turn is a step of the conversation
    await sendMessage(page, "Something")
    await expect(page.getByTestId("widget-designer-assistant-error")).toContainText("The AI provider did not answer in time.")

    // ... after which the user can send again, until a cap stops the turn
    await sendMessage(page, "Something else")
    await expect(conversation(page).getByText('Searches the GraphQL schema for "project"')).toBeVisible()
    await expect(conversation(page).getByText("The tool failed.")).toBeVisible()
    await expect(page.getByTestId("widget-designer-assistant-cap"))
        .toContainText("Your daily token budget is used up. It is renewed at midnight UTC.")
    await expect(page.getByTestId("widget-designer-assistant-budget")).toContainText("The daily token budget is used up")

    // The page carries on: the draft is still edited by hand
    await designer.name().fill(name)
    await designer.checkSaved()
    await expect(designer.previewWidget()).toBeVisible()
})
