const {expect} = require("@playwright/test");
const {test} = require("../../fixtures/connection");
const {login} = require("../login");
const {generate} = require("@ontrack/utils");
const {graphQLCall} = require("@ontrack/graphql");
const {findWidgetDefinition} = require("@ontrack/widgetDefinitions");
const {WidgetLibraryPage} = require("./widgetLibrary");
const {WidgetDesignerPage} = require("./widgetDesigner");
const {mockDesignerAssistant, reply, results} = require("./designerAssistant");

/**
 * The conversation with the widget-designer assistant, on the designer page (#2254).
 *
 * The assistant is scripted in the browser (`designerAssistant.js`): the test stack enables none
 * yet (#2255). The drafts, their checks and their publication are Yontrack's.
 */

const proposedQuery = 'query Projects {\n  projects {\n    id\n    name\n  }\n}'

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

/**
 * A turn going from the catalogue of the blocks to a valid proposal, through an invalid one.
 */
const proposalTurn = (title) => [
    reply("Let me look at the blocks.", {id: "c1", name: "widget_list_blocks", arguments: {}}),
    results(["c1", "widget_list_blocks", {blocks: [{key: "Stat"}]}]),
    reply(null, {
        id: "c2",
        name: "widget_propose_definition",
        arguments: {query: "{ projects { noSuchField } }", view: {version: 1, blocks: [{type: "NoSuchBlock"}]}},
    }),
    results(["c2", "widget_propose_definition", {
        valid: false,
        problems: [{location: "/query", code: "QUERY_INVALID", message: "No field noSuchField"}],
    }]),
    reply(null, {
        id: "c3",
        name: "widget_propose_definition",
        arguments: {query: proposedQuery, variables: [], view: proposedView(title)},
    }),
    results(["c3", "widget_propose_definition", {valid: true}]),
    reply("Here is a widget showing the number of projects."),
]

/**
 * The query of a definition, as stored.
 */
const storedQuery = async (ontrack, id) => {
    const data = await graphQLCall(
        ontrack.connection,
        `query StoredQuery($id: String!) { widgetDefinition(id: $id) { query } }`,
        {id}
    )
    return data.widgetDefinition?.query
}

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

test('the assistant proposes a widget definition, which is accepted into the draft and published', async ({page, ontrack}) => {
    const title = generate('Assisted ')
    const name = generate('Assisted definition ')
    const assistant = await mockDesignerAssistant(page, {
        models: ["mock-small", "mock-large"],
        turns: [proposalTurn(title)],
    })

    await login(page, ontrack)
    const draftId = await newDraft(page, ontrack)
    const designer = new WidgetDesignerPage(page, ontrack)

    // The conversation, with the notice about the provider and the budget of the day
    await expect(conversation(page)).toBeVisible()
    await expect(page.getByTestId("widget-designer-assistant-notice"))
        .toContainText("sent to the AI provider configured for Yontrack")
    await expect(page.getByTestId("widget-designer-assistant-budget")).toContainText("2,000,000 tokens left today")
    await expect(page.getByTestId("widget-designer-assistant-expired")).toHaveCount(0)

    // Several models: the user chooses, before the first message
    const model = page.getByTestId("widget-designer-assistant-model")
    await expect(model).toBeVisible()
    await model.locator('.ant-select').click()
    await page.getByTitle("mock-large").click()
    await expect(model).toContainText("mock-large")

    // What waits is saved when the message is sent: the assistant reads the draft on the server
    await designer.name().fill(name)
    await sendMessage(page, "Show the number of projects")
    await expect.poll(async () => (await findWidgetDefinition(ontrack.connection, draftId)).name).toBe(name)

    // The intermediate steps, as they are stored
    await expect(conversation(page).getByText("Show the number of projects")).toBeVisible()
    await expect(conversation(page).getByText("Let me look at the blocks.")).toBeVisible()
    await expect(conversation(page).getByText("Lists the blocks a view can use")).toBeVisible()
    // ... an invalid proposal, sent back to the assistant and never offered
    await expect(page.getByTestId("widget-designer-assistant-invalid-proposal")).toContainText("1 problem")
    // ... the valid one, with its preview
    await expect(conversation(page).getByText("Here is a widget showing the number of projects.")).toBeVisible()
    const proposal = page.getByTestId("widget-designer-assistant-proposal-c3")
    await expect(proposal.getByText(title, {exact: true})).toBeVisible()
    await expect(page.getByTestId("widget-designer-assistant-proposal-c2")).toHaveCount(0)
    // The model of the session is set once a message is sent
    await expect(model).toHaveCount(0)
    await expect(conversation(page)).toContainText("mock-large")
    // ... and the tokens used are counted
    await expect(page.getByTestId("widget-designer-assistant-budget")).toContainText("1,995,200 tokens left today")
    expect(assistant.messages).toEqual(["Show the number of projects"])

    // Accepting it loads it into the editor and the preview, and saves the draft
    await proposal.getByTestId("widget-designer-assistant-accept").click()
    await expect(proposal.getByTestId("widget-designer-assistant-accepted")).toBeVisible()
    await designer.checkSaved()
    await designer.tab('query').click()
    await expect(designer.editor('query')).toContainText('projects')
    await designer.tab('view').click()
    await expect(designer.editor('view')).toContainText(title)
    await expect(designer.previewWidget().getByText(title, {exact: true})).toBeVisible()
    await expect.poll(() => storedQuery(ontrack, draftId)).toBe(proposedQuery)
    // ... the name being the user's
    expect((await findWidgetDefinition(ontrack.connection, draftId)).name).toBe(name)

    // The definition is published as any other
    await designer.publish()
    await new WidgetLibraryPage(page, ontrack).checkLoaded()
    const published = await findWidgetDefinition(ontrack.connection, draftId)
    expect(published.state).toBe('PUBLISHED')
    expect(published.name).toBe(name)
})

test('without the assistant, the designer page is the manual editor', async ({page, ontrack}) => {
    // The test stack enables no assistant: nothing is scripted here
    await login(page, ontrack)
    await newDraft(page, ontrack)
    const designer = new WidgetDesignerPage(page, ontrack)

    await expect(designer.editor('query')).toBeVisible()
    await expect(designer.preview()).toBeVisible()
    await expect(conversation(page)).toHaveCount(0)
    await expect(page.getByTestId(/^widget-designer-assistant/)).toHaveCount(0)
})

test('reopening a draft shows its conversation, and a new one starts once it is gone', async ({page, ontrack}) => {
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

    await sendMessage(page, "A first message")
    await expect(conversation(page).getByText("A first answer.")).toBeVisible()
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

    // The conversation is gone - the retention deleted it: the page says so, and a new one starts
    // from the draft as it is
    assistant.expire(draftId)
    await page.reload()
    expect(await designer.checkLoaded()).toBe(draftId)
    await expect(page.getByTestId("widget-designer-assistant-expired"))
        .toContainText("The previous conversation about this draft no longer exists")
    await expect(conversation(page).getByText("A first message")).toHaveCount(0)
    await designer.tab('view').click()
    await expect(designer.editor('view')).toContainText(title)
    await sendMessage(page, "Starting again")
    await expect(conversation(page).getByText("A first answer.")).toBeVisible()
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
