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
