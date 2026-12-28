const {expect} = require('@playwright/test')
const {test} = require("../../fixtures/connection")
const {login} = require("../../core/login");
const {generate} = require("@ontrack/utils");
const {graphQLCall} = require("@ontrack/graphql");

/**
 * The AI chat (#2309), against Yontrack itself: the test stack runs the assistant on the `mock`
 * provider, with the scripts of `compose/ai/mock-scripts.json`. The first message names its script
 * with `[mock:chat]`, whose first reply is a Markdown table, raw HTML and two links, and whose
 * second one declines an off-topic question.
 */

const drawer = (page) => page.getByTestId("ai-chat-drawer")

const sendMessage = async (page, text) => {
    await page.getByTestId("ai-chat-message").fill(text)
    await page.getByTestId("ai-chat-send").click()
}

const newBuild = async (ontrack) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    return branch.createBuild(generate("b-"))
}

/**
 * A conversation of the signed-in user, started through the API, its first turn over.
 */
const conversationWith = async (ontrack, text) => {
    const started = await graphQLCall(
        ontrack.connection,
        `mutation { startAIAssistantSession(input: {assistant: "chat"}) { session { id } } }`
    )
    const id = started.startAIAssistantSession.session.id
    await graphQLCall(
        ontrack.connection,
        `mutation Send($id: String!, $text: String!) { sendAIAssistantMessage(input: {sessionId: $id, text: $text}) { errors { message } } }`,
        {id, text}
    )
    await expect.poll(async () => {
        const data = await graphQLCall(ontrack.connection, `query S($id: String!) { aiAssistantSession(id: $id) { state } }`, {id})
        return data.aiAssistantSession.state
    }, {timeout: 30000}).toBe("IDLE")
    return id
}

test('the drawer opens from the header on a build page, sends the page, and renders Markdown without raw HTML', async ({page, ontrack}) => {
    const build = await newBuild(ontrack)
    await login(page, ontrack)
    await page.goto(`${ontrack.connection.ui}/build/${build.id}`)

    await page.getByTestId("ask-ai").click()
    await expect(drawer(page)).toBeVisible()
    await expect(drawer(page).getByTestId("ai-chat-empty")).toBeVisible()

    // The page goes with the message
    const chip = drawer(page).getByTestId("ai-chat-context")
    await expect(chip).toContainText(`Build ${build.name}`)

    await sendMessage(page, "[mock:chat] this build")
    const reply = drawer(page).getByTestId("ai-chat-reply").first()
    await expect(reply).toBeVisible({timeout: 30000})
    await expect(drawer(page).getByTestId("ai-chat-user-message-context")).toContainText(`build #${build.id}`)

    // A Markdown table
    const table = reply.locator("table")
    await expect(table).toBeVisible()
    await expect(table.locator("th").first()).toHaveText("Validation")
    await expect(table.locator("td", {hasText: "kdsl-acceptance"})).toBeVisible()
    // Raw HTML is never rendered
    await expect(reply.locator('[data-testid="chat-raw-html"]')).toHaveCount(0)
    await expect(reply.locator("b")).toHaveCount(0)
    // A relative link is a link, a javascript: one is not
    await expect(reply.getByRole("link", {name: "the home page"})).toHaveAttribute("href", "/")
    await expect(reply.getByRole("link", {name: "an outside link"})).toHaveCount(0)
    await expect(reply).toContainText("an outside link")

    // The chip removed, the next message goes without the page
    await chip.getByTestId("ai-chat-context-remove").click()
    await expect(chip).toHaveCount(0)
    await sendMessage(page, "What's the weather in Paris?")
    await expect(drawer(page).getByTestId("ai-chat-reply").nth(1))
        .toContainText("I can only help with Yontrack", {timeout: 30000})
    await expect(drawer(page).getByTestId("ai-chat-user-message-context")).toHaveCount(1)

    // Tools, model and budget in the footer
    await expect(drawer(page).getByTestId("ai-chat-model")).toContainText("Model:")
    await expect(drawer(page).getByTestId("ai-chat-budget")).toContainText("tokens")
})

test('the drawer opens and closes with the shortcut, and keeps its conversation across pages', async ({page, ontrack}) => {
    const build = await newBuild(ontrack)
    await login(page, ontrack)
    await page.goto(`${ontrack.connection.ui}/build/${build.id}`)
    await expect(page.getByTestId("ask-ai")).toBeVisible()

    await page.keyboard.press("ControlOrMeta+J")
    await expect(drawer(page)).toBeVisible()
    await expect(drawer(page).getByTestId("ai-chat-context")).toContainText(`Build ${build.name}`)
    const text = generate("[mock:chat] across pages ")
    await sendMessage(page, text)
    const reply = drawer(page).getByTestId("ai-chat-reply").first()
    await expect(reply).toBeVisible({timeout: 30000})

    // A link of the reply navigates inside the app: the same conversation, on a page about no entity
    await reply.getByRole("link", {name: "the home page"}).click()
    await expect(page).toHaveURL(new RegExp(`${ontrack.connection.ui}/?$`))
    await expect(drawer(page).getByTestId("ai-chat-context")).toHaveCount(0)
    await expect(drawer(page).getByTestId("ai-chat-user-message")).toHaveText(text)

    await page.keyboard.press("ControlOrMeta+J")
    await expect(drawer(page)).toBeHidden()
    await page.keyboard.press("ControlOrMeta+J")
    await expect(drawer(page)).toBeVisible()
    await expect(drawer(page).getByTestId("ai-chat-user-message")).toHaveText(text)

    // A new conversation, then the full page, on that conversation
    await drawer(page).getByTestId("ai-chat-drawer-new").click()
    await expect(drawer(page).getByTestId("ai-chat-user-message")).toHaveCount(0)
    await sendMessage(page, "[mock:chat] full page")
    await expect(drawer(page).getByTestId("ai-chat-reply").first()).toBeVisible({timeout: 30000})
    await drawer(page).getByTestId("ai-chat-drawer-full-page").click()
    await expect(page).toHaveURL(/\/ai\/chat\/[0-9a-f-]+$/)
    await expect(page.getByTestId("ai-chat-page-conversation").getByTestId("ai-chat-user-message"))
        .toHaveText("[mock:chat] full page")
    // No drawer, nor button, on the full page
    await expect(page.getByTestId("ask-ai")).toHaveCount(0)
})

test('the full page lists the conversations, resumes one and deletes one', async ({page, ontrack}) => {
    const title = generate("[mock:chat] history ")
    const id = await conversationWith(ontrack, title)

    await login(page, ontrack)
    await page.goto(`${ontrack.connection.ui}/ai/chat`)

    const item = page.getByTestId(`ai-chat-conversation-${id}`)
    await expect(item).toBeVisible()
    await expect(item).toContainText(title)
    await expect(page.getByTestId("ai-chat-conversations")).toContainText("Today")

    // Resumed
    await item.getByRole("link").click()
    await expect(page).toHaveURL(new RegExp(`/ai/chat/${id}$`))
    const conversation = page.getByTestId("ai-chat-page-conversation")
    await expect(conversation.getByTestId("ai-chat-user-message")).toHaveText(title)
    await expect(conversation.getByTestId("ai-chat-reply").locator("table")).toBeVisible()

    // Deleted
    await page.getByTestId(`ai-chat-conversation-delete-${id}`).click()
    await page.getByRole("button", {name: "Delete", exact: true}).click()
    await expect(item).toHaveCount(0)
    await expect(page).toHaveURL(/\/ai\/chat$/)
    const data = await graphQLCall(ontrack.connection, `query S($id: String!) { aiAssistantSession(id: $id) { id } }`, {id})
    expect(data.aiAssistantSession).toBeNull()
})

/**
 * Charts (#2310): the `[mock:chart]` script draws a line chart of the builds of the project named by
 * the rest of the first message.
 */
const projectWithBuilds = async (ontrack) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    await branch.createBuild("1.0")
    await branch.createBuild("1.1")
    return project
}

test('a chart step is rendered with live data, as the user viewing it', async ({page, ontrack}) => {
    const project = await projectWithBuilds(ontrack)
    const id = await conversationWith(ontrack, `[mock:chart] ${project.name}`)

    await login(page, ontrack)
    await page.goto(`${ontrack.connection.ui}/ai/chat/${id}`)
    const conversation = page.getByTestId("ai-chat-page-conversation")

    const chart = conversation.getByTestId("ai-chat-chart")
    await expect(chart).toBeVisible()
    await expect(chart.getByTestId("ai-chat-chart-title")).toHaveText(`Builds of ${project.name}`)
    await expect(chart.getByTestId("ai-chat-chart-live")).toHaveText("live data")
    await expect(chart.getByTestId("block-chart-line")).toBeVisible()
    await expect(chart.getByTestId("ai-chat-chart-error")).toHaveCount(0)
    // The chart comes before the comment of the model
    await expect(conversation.getByTestId("ai-chat-reply").last()).toContainText("Here is the chart of the builds.")
})

test('a chart which no longer runs shows its error in its frame, the conversation going on', async ({page, ontrack}) => {
    const project = await projectWithBuilds(ontrack)
    const id = await conversationWith(ontrack, `[mock:chart] ${project.name}`)

    // The schema changed since the chart was drawn: its query is refused
    await page.route('**/api/protected/graphql', async (route) => {
        const body = route.request().postDataJSON()
        if (!body?.query?.includes('query ChatChartBuilds(')) {
            return route.continue()
        }
        // As the API route answers a GraphQL error: a 500 holding the serialized client error
        await route.fulfill({
            status: 500,
            json: {error: {response: {errors: [{message: "Field 'buildsPaginated' in type 'Branch' is undefined"}]}}},
        })
    })

    await login(page, ontrack)
    await page.goto(`${ontrack.connection.ui}/ai/chat/${id}`)
    const conversation = page.getByTestId("ai-chat-page-conversation")

    const chart = conversation.getByTestId("ai-chat-chart")
    await expect(chart.getByTestId("ai-chat-chart-error")).toBeVisible()
    await expect(chart.getByTestId("ai-chat-chart-error")).toContainText("buildsPaginated")
    await expect(chart.getByTestId("block-chart-line")).toHaveCount(0)
    await expect(conversation.getByTestId("ai-chat-reply").last()).toContainText("Here is the chart of the builds.")
})

test('Save as widget opens the widget designer on a new draft made of the chart', async ({page, ontrack}) => {
    const project = await projectWithBuilds(ontrack)
    const id = await conversationWith(ontrack, `[mock:chart] ${project.name}`)

    await login(page, ontrack)
    await page.goto(`${ontrack.connection.ui}/ai/chat/${id}`)
    const chart = page.getByTestId("ai-chat-page-conversation").getByTestId("ai-chat-chart")
    await expect(chart.getByTestId("block-chart-line")).toBeVisible()

    await chart.getByTestId("ai-chat-chart-save").click()
    await expect(page).toHaveURL(/\/core\/dashboards\/widget-designer\/[0-9a-f-]{36}(\?.*)?$/)
    await expect(page.getByTestId("widget-designer")).toBeVisible()
    await expect(page.getByTestId("widget-designer-name")).toHaveValue(`Builds of ${project.name}`)

    // A draft of the user, with the definition of the chart
    const draftId = new URL(page.url()).pathname.split('/').pop()
    const data = await graphQLCall(
        ontrack.connection,
        `query D($id: String!) { widgetDefinition(id: $id) { state query variables { name default } view } }`,
        {id: draftId}
    )
    expect(data.widgetDefinition.state).toBe("DRAFT")
    expect(data.widgetDefinition.query).toContain("query ChatChartBuilds(")
    expect(data.widgetDefinition.variables).toEqual([{name: "project", default: project.name}])
    expect(data.widgetDefinition.view.blocks[0].type).toBe("ChartLine")
})

/**
 * The changes of the chat (#2311): the signed-in user in a write mode of the chat, within its ceiling.
 * The script `chat-write` asks for the build `1.0` on `main` of the project its first message names.
 */
const withChatMode = async (ontrack, mode, code) => {
    await ontrack.settings.agentWriteModes.saveSettings({chat: mode})
    try {
        await ontrack.settings.agentWriteModes.setMode(mode, 'CHAT')
        await code()
    } finally {
        await ontrack.settings.agentWriteModes.setMode('READ_ONLY', 'CHAT')
        await ontrack.settings.agentWriteModes.saveSettings({})
    }
}

const askForBuild = async (page, ontrack) => {
    const project = await ontrack.createProject()
    await project.createBranch('main')
    await login(page, ontrack)
    await page.goto(`${ontrack.connection.ui}/`)
    await page.getByTestId("ask-ai").click()
    await expect(drawer(page)).toBeVisible()
    return project
}

test('in confirm mode, the badge says so, and a change waits on its card until approved', async ({page, ontrack}) => {
    await withChatMode(ontrack, 'CONFIRM', async () => {
        const project = await askForBuild(page, ontrack)
        const badge = drawer(page).getByTestId("ai-chat-mode")
        await expect(badge).toHaveText("Confirm changes")
        await expect(badge).toHaveAttribute("href", "/core/admin/userProfile")

        await sendMessage(page, `[mock:chat-write] ${project.name}`)
        const card = drawer(page).getByTestId("ai-chat-action")
        await expect(card).toBeVisible({timeout: 30000})
        await expect(card).toContainText("Approval needed")
        await expect(card).toContainText("create_build")
        await expect(card.getByTestId("ai-chat-action-summary")).toHaveText(`Create the build 1.0 on the branch main of ${project.name}`)
        await expect(card.getByTestId("ai-chat-action-arguments")).toContainText(project.name)
        await expect(card.getByTestId("ai-chat-action-expires")).toContainText("expires in")

        await card.getByTestId("ai-chat-action-approve").click()
        const executed = drawer(page).getByTestId("ai-chat-action-executed")
        await expect(executed).toContainText("Approved by you", {timeout: 30000})
        await expect(card).toHaveCount(0)
        // The follow-up turn
        await expect(drawer(page).getByTestId("ai-chat-reply").last())
            .toContainText("I have taken the outcome of the change into account.", {timeout: 30000})
    })
})

test('in confirm mode, a declined change shows as declined, nothing changed', async ({page, ontrack}) => {
    await withChatMode(ontrack, 'CONFIRM', async () => {
        const project = await askForBuild(page, ontrack)
        await sendMessage(page, `[mock:chat-write] ${project.name}`)
        const card = drawer(page).getByTestId("ai-chat-action")
        await expect(card).toBeVisible({timeout: 30000})
        await card.getByTestId("ai-chat-action-decline").click()
        await expect(drawer(page).getByTestId("ai-chat-action-declined"))
            .toContainText("Declined by you", {timeout: 30000})
        await expect(drawer(page).getByTestId("ai-chat-reply").last())
            .toContainText("I have taken the outcome of the change into account.", {timeout: 30000})
    })
})

test('in auto mode, a change is made at once and shows as done', async ({page, ontrack}) => {
    await withChatMode(ontrack, 'AUTO', async () => {
        const project = await askForBuild(page, ontrack)
        await expect(drawer(page).getByTestId("ai-chat-mode")).toHaveText("Auto changes")
        await sendMessage(page, `[mock:chat-write] ${project.name}`)
        await expect(drawer(page).getByTestId("ai-chat-action-executed"))
            .toContainText(`Done - Create the build 1.0 on the branch main of ${project.name}`, {timeout: 30000})
        await expect(drawer(page).getByTestId("ai-chat-action")).toHaveCount(0)
    })
})
