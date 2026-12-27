const {expect} = require('@playwright/test')
const {test} = require("../../fixtures/connection")
const {login} = require("../../core/login");
const {generate} = require("@ontrack/utils");
const {
    agentActionStatus,
    createPendingAgentAction,
    pendingAgentActionsCount
} = require("@ontrack/extensions/ai/agentActions");

/**
 * The *Agent actions* page and the badge of the top bar (#2305): an agent of the current user asks,
 * through the MCP server in the confirm mode, to create a build; its owner approves it - Yontrack then
 * creates the build - or rejects it.
 */

const withConfirmCeiling = async (ontrack, code) => {
    try {
        await code()
    } finally {
        await ontrack.settings.agentWriteModes.saveSettings({mcp: 'READ_ONLY'})
    }
}

const newBranch = async (ontrack) => {
    const project = await ontrack.createProject()
    return project.createBranch()
}

test('a pending agent action is approved from the Agent actions page, and the build created', async ({page, ontrack}) => {
    await withConfirmCeiling(ontrack, async () => {
        const branch = await newBranch(ontrack)
        const buildName = generate("b-")
        const {id, summary} = await createPendingAgentAction(ontrack, branch, buildName)

        await login(page, ontrack)
        await page.goto(`${ontrack.connection.ui}/extension/ai/agent-actions?id=${id}`)

        const row = page.getByTestId(`agent-action-pending-${id}`)
        await expect(row).toBeVisible()
        await expect(row).toContainText(summary)
        await expect(row).toContainText("create_build")
        await expect(row).toContainText("ui-tests/1.0")
        await expect(row).toHaveClass(/ot-agent-action-highlight/)

        await row.getByTestId("agent-action-approve").click()
        await expect(row).not.toBeVisible()

        // In the history, executed
        const history = page.getByTestId(`agent-action-history-${id}`)
        await expect(history).toBeVisible()
        await expect(history.getByTestId("agent-action-status")).toHaveText("Executed")
        expect(await agentActionStatus(ontrack, id)).toBe('EXECUTED')

        // The build exists
        await page.goto(`${ontrack.connection.ui}/branch/${branch.id}`)
        await expect(page.getByText(buildName)).toBeVisible()
    })
})

test('a pending agent action is rejected from the Agent actions page, and nothing created', async ({page, ontrack}) => {
    await withConfirmCeiling(ontrack, async () => {
        const branch = await newBranch(ontrack)
        const {id} = await createPendingAgentAction(ontrack, branch, generate("b-"))

        await login(page, ontrack)
        await page.goto(`${ontrack.connection.ui}/extension/ai/agent-actions`)

        const row = page.getByTestId(`agent-action-pending-${id}`)
        await row.getByTestId("agent-action-reject").click()
        await expect(row).not.toBeVisible()

        const history = page.getByTestId(`agent-action-history-${id}`)
        await expect(history.getByTestId("agent-action-status")).toHaveText("Rejected")
        expect(await agentActionStatus(ontrack, id)).toBe('REJECTED')
    })
})

test('the badge of the top bar counts the pending agent actions, and links to their page', async ({page, ontrack}) => {
    await withConfirmCeiling(ontrack, async () => {
        const branch = await newBranch(ontrack)
        await createPendingAgentAction(ontrack, branch, generate("b-"))
        const count = await pendingAgentActionsCount(ontrack)
        expect(count).toBeGreaterThan(0)

        await login(page, ontrack)
        const badge = page.getByTestId("agent-actions-badge")
        await expect(badge).toBeVisible()
        await expect(badge.getByTestId("agent-actions-badge-count")).toContainText(`${count}`)
        await badge.click()
        await expect(page).toHaveURL(/\/extension\/ai\/agent-actions$/)
        await expect(page.getByTestId("agent-actions-pending")).toBeVisible()
    })
})
