// @ts-check
const {expect} = require('@playwright/test');
const {login} = require("../login");
const {BranchPage} = require("./branch");
const {test} = require("../../fixtures/connection");
const {ValidationRunQuickTransition} = require("../validationRuns/ValidationRunQuickTransition");

/**
 * The hover card of a validation cell in the branch builds view (#2277).
 */

const provisionRun = async (ontrack) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const validationStamp = await branch.createValidationStamp()
    const build = await branch.createBuild()
    const run = await build.validate(validationStamp, {status: "WARNING", description: "Two flaky tests"})
    return {branch, build, validationStamp, run}
}

const openBranchPage = async (page, ontrack, branch) => {
    await login(page, ontrack)
    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo()
    return branchPage
}

test('hovering a validation cell shows its card, with a header, a Run section and a footer', async ({page, ontrack}) => {
    const {branch, build, validationStamp, run} = await provisionRun(ontrack)
    const branchPage = await openBranchPage(page, ontrack, branch)

    const card = await branchPage.hoverValidationRunCell(run)

    // Header
    const header = card.getByTestId('validation-run-cell-card-header')
    await expect(header).toContainText(validationStamp.name)
    await expect(header).toContainText('Warning')
    await expect(header).toContainText(build.name)
    // Run section
    const runSection = card.getByTestId('validation-run-cell-card-run')
    await expect(runSection).toContainText('Two flaky tests')
    await expect(runSection).toContainText('Created on')
    // Footer
    const footer = card.getByTestId('validation-run-cell-card-footer')
    await expect(footer).toContainText('Click to change the status')
    await expect(footer.getByRole('link', {name: 'Run details'})).toBeVisible()
})

test('focusing a validation cell shows its card', async ({page, ontrack}) => {
    const {branch, run} = await provisionRun(ontrack)
    const branchPage = await openBranchPage(page, ontrack, branch)

    await branchPage.validationRunCellTrigger(run).focus()
    await expect(branchPage.validationRunCellCard(run)).toBeVisible()

    // Escape closes the card
    await page.keyboard.press('Escape')
    await expect(branchPage.validationRunCellCard(run)).toBeHidden()
})

test('clicking a validation cell opens the quick transition and hides the card', async ({page, ontrack}) => {
    const {branch, run} = await provisionRun(ontrack)
    const branchPage = await openBranchPage(page, ontrack, branch)

    await branchPage.hoverValidationRunCell(run)
    await branchPage.validationRunCell(run).click()

    const quickTransition = new ValidationRunQuickTransition(page, run)
    await quickTransition.waitFor()
    await expect(branchPage.validationRunCellCard(run)).toBeHidden()
})

test('the Run details link of the card leads to the validation run page', async ({page, ontrack}) => {
    const {branch, run} = await provisionRun(ontrack)
    const branchPage = await openBranchPage(page, ontrack, branch)

    const card = await branchPage.hoverValidationRunCell(run)
    await card.getByRole('link', {name: 'Run details'}).click()

    await expect(page).toHaveURL(new RegExp(`/validationRun/${run.id}$`))
})
