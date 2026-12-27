const {expect} = require('@playwright/test')
const {test} = require("../../fixtures/connection")
const {login} = require("../../core/login");
const {UserProfilePage} = require("../../core/user/userProfile");

/**
 * The write mode of the MCP server on the profile page (#2304): a select limited by the ceiling.
 */
test('the agent write mode on the profile, limited by the ceiling', async ({page, ontrack}) => {
    await ontrack.settings.agentWriteModes.saveSettings({mcp: 'CONFIRM'})
    try {
        await ontrack.settings.agentWriteModes.setMode('READ_ONLY')
        await login(page, ontrack)
        const profile = new UserProfilePage(page, ontrack)
        await profile.goTo()
        await expect(page.getByText("Agent write mode")).toBeVisible()

        const select = page.getByTestId("agent-write-mode-MCP")
        await expect(select).toContainText("Read-only")
        await expect(page.getByTestId("agent-write-mode-MCP-ceiling")).toContainText("Confirm")

        // Auto is above the ceiling: offered, but disabled
        await select.click()
        const auto = page.locator('.ant-select-item-option').filter({hasText: 'Auto'})
        await expect(auto).toHaveClass(/ant-select-item-option-disabled/)

        // Confirm, within the ceiling, marked as available soon
        await page.locator('.ant-select-item-option').filter({hasText: 'Confirm (available soon)'}).click()
        await expect(select).toContainText("Confirm (available soon)")
        await expect(page.getByTestId("agent-write-mode-MCP-description")).toContainText("Not available yet")
        await expect(page.getByTestId("agent-write-mode-MCP-effective")).toContainText("Confirm")
    } finally {
        await ontrack.settings.agentWriteModes.setMode('READ_ONLY')
        await ontrack.settings.agentWriteModes.saveSettings({mcp: 'READ_ONLY'})
    }
})
