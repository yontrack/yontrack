// @ts-check
const {expect} = require('@playwright/test');
const {login} = require("../login");
const {BranchPage} = require("./branch");
const {test} = require("../../fixtures/connection");
const {createFindingsValidationStamp, finding, scanWithFindingsRun} = require("@ontrack/extensions/findings/findings");

/**
 * The data of a validation run, summarised in the hover card of its cell (#2279).
 */

const openBranchPage = async (page, ontrack, branch) => {
    await login(page, ontrack)
    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo()
    return branchPage
}

test('the card of a failed security scan shows its findings by severity, and links to them', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const validationStamp = await createFindingsValidationStamp(branch)
    const {build, validationRun} = await scanWithFindingsRun(branch, validationStamp, [
        finding({externalId: "CVE-1", severity: "CRITICAL"}),
        finding({externalId: "CVE-2", severity: "HIGH"}),
        finding({externalId: "CVE-3", severity: "HIGH"}),
    ])
    const run = {id: validationRun.id, build, validationStamp}

    const branchPage = await openBranchPage(page, ontrack, branch)
    const card = await branchPage.hoverValidationRunCell(run)

    const runData = card.getByTestId('validation-run-cell-card-run-data')
    await expect(runData).toContainText('Image scan · 3 findings')
    await expect(runData.getByTestId('run-data-severity-CRITICAL')).toContainText('1')
    await expect(runData.getByTestId('run-data-severity-CRITICAL')).toHaveAttribute('data-tripped', 'true')
    await expect(runData.getByTestId('run-data-severity-HIGH')).toContainText('2')
    await expect(runData.getByTestId('run-data-thresholds')).toContainText('Fails at 1 Critical')

    const footer = card.getByTestId('validation-run-cell-card-footer')
    await footer.getByRole('link', {name: 'View 3 findings'}).click()
    await expect(page).toHaveURL(new RegExp(`/validationRun/${run.id}$`))
})

test('the card of a run without data has no Run data section', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const validationStamp = await branch.createValidationStamp()
    const build = await branch.createBuild()
    const run = await build.validate(validationStamp, {status: "PASSED"})

    const branchPage = await openBranchPage(page, ontrack, branch)
    const card = await branchPage.hoverValidationRunCell(run)

    await expect(card.getByTestId('validation-run-cell-card-footer')).toBeVisible()
    await expect(card.getByTestId('validation-run-cell-card-run-data')).toHaveCount(0)
    await expect(card.getByRole('link', {name: 'Run details'})).toBeVisible()
})
