// @ts-check
const {expect} = require('@playwright/test');
const {login} = require("../login");
const {BranchPage} = require("./branch");
const {test} = require("../../fixtures/connection");

/**
 * Validations a build is expected to get and which have not reported (#2283): waiting and stuck
 * cells, the row label, the State section of the hover card, and the promotions they hold back.
 *
 * TESTS, required by SILVER, ran on six builds right after their creation: its limit is the floor of
 * 15 min. A seventh build, backdated by two hours, has no run: stuck, SILVER blocked. An eighth, just
 * created, has none either: waiting, SILVER pending.
 */
const setup = async (ontrack) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    await branch.setNotGrantedMedals(true)
    const tests = await branch.createValidationStamp('TESTS')
    const silver = await branch.createPromotionLevel('SILVER')
    await silver.setAutoPromotionProperty({validationStamps: [tests]})
    for (let n = 0; n < 6; n++) {
        const build = await branch.createBuild()
        await build.validate(tests)
    }
    const stuckBuild = await branch.createBuild()
    await stuckBuild.updateCreationTime(new Date(Date.now() - 2 * 60 * 60 * 1000))
    const inFlightBuild = await branch.createBuild()
    return {branch, tests, silver, stuckBuild, inFlightBuild}
}

test('waiting and stuck validations, their row labels and the promotions they hold back', async ({page, ontrack}) => {
    const {branch, tests, silver, stuckBuild, inFlightBuild} = await setup(ontrack)
    await login(page, ontrack)
    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo()

    // Cells
    await expect(page.getByRole('img', {name: 'TESTS: stuck'})).toBeVisible()
    await expect(page.getByTestId(`validation-expectation-stuck-${stuckBuild.id}-${tests.id}`)).toBeVisible()
    await expect(page.getByTestId(`validation-expectation-hourglass-${stuckBuild.id}-${tests.id}`)).toBeVisible()
    await expect(page.getByTestId(`validation-expectation-waiting-${inFlightBuild.id}-${tests.id}`))
        .toHaveAccessibleName('TESTS: waiting')

    // Row labels
    await expect(page.getByTestId(`build-expectation-label-${stuckBuild.id}`)).toHaveText(/^Stuck · 2 h/)
    await expect(page.getByTestId(`build-expectation-label-${inFlightBuild.id}`)).toHaveText(/^Waiting · \d+ min$/)

    // State section of the hover card
    const cell = page.getByTestId(`validation-expectation-stuck-${stuckBuild.id}-${tests.id}`)
    const card = page.getByTestId(`validation-expectation-card-${stuckBuild.id}-${tests.id}`)
    await expect(async () => {
        await page.mouse.move(0, 0)
        await cell.hover()
        await expect(card).toBeVisible({timeout: 1000})
    }).toPass()
    const state = card.getByTestId('validation-run-cell-card-state')
    await expect(state).toContainText('Stuck')
    await expect(state).toContainText('Required by SILVER · ran on 6 of the last 6 builds')
    await expect(state).toContainText('Limit 15 min, learned from 6 builds')

    // Promotions
    await expect(branchPage.notGrantedMedal(stuckBuild, silver)).toHaveAccessibleName('SILVER: blocked')
    await expect(page.getByTestId(`branch-promotion-level-blocked-badge-${stuckBuild.id}-${silver.id}`)).toBeVisible()
    await expect(branchPage.notGrantedMedal(inFlightBuild, silver)).toHaveAccessibleName('SILVER: pending')
    await page.mouse.move(0, 0)
    await branchPage.hoverNotGrantedMedal(stuckBuild, silver)
    await expect(page.getByTestId(`promotion-level-not-granted-state-${silver.id}`)).toHaveText('Blocked')
    await expect(page.getByTestId('auto-promotion-vs-stuck-TESTS')).toHaveText('Stuck')
})

test('validations reported as started by their pipelines are running, and a re-run keeps its status (#2291)', async ({page, ontrack}) => {
    const {branch, tests, silver, stuckBuild, inFlightBuild} = await setup(ontrack)
    // Started, not reported: running
    await inFlightBuild.startValidation(tests, 'https://ci.example.com/run/8')
    // A re-run of the last validation of a build which has it
    const lint = await branch.createValidationStamp('LINT')
    await stuckBuild.validate(lint, {status: 'FAILED'})
    await stuckBuild.startValidation(lint)
    await login(page, ontrack)
    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo()

    // Running cell, row label and promotion
    const cell = page.getByTestId(`validation-expectation-running-${inFlightBuild.id}-${tests.id}`)
    await expect(cell).toHaveAccessibleName('TESTS: running')
    await expect(page.getByTestId(`build-expectation-label-${inFlightBuild.id}`)).toHaveText(/^Running · \d+ min$/)
    await expect(branchPage.notGrantedMedal(inFlightBuild, silver)).toHaveAccessibleName('SILVER: pending')

    // Hover card: started, and the link to the pipeline run
    const card = page.getByTestId(`validation-expectation-card-${inFlightBuild.id}-${tests.id}`)
    await expect(async () => {
        await page.mouse.move(0, 0)
        await cell.hover()
        await expect(card).toBeVisible({timeout: 1000})
    }).toPass()
    await expect(card.getByTestId('validation-run-cell-card-state')).toContainText('started by its pipeline')
    await expect(card.getByRole('link', {name: 'Open the pipeline run'})).toHaveAttribute('href', 'https://ci.example.com/run/8')

    // Re-run: the status of the last run, with a running marker
    await expect(page.getByTestId(`validation-expectation-running-badge-${stuckBuild.id}-${lint.id}`)).toBeVisible()
})

test('an expected validation which ran on a newer build is superseded, and so is the promotion requiring it (#2294)', async ({page, ontrack}) => {
    const {branch, tests, silver, stuckBuild, inFlightBuild} = await setup(ontrack)
    // The eighth build gets its run: the seventh is superseded rather than stuck
    await inFlightBuild.validate(tests)
    await login(page, ontrack)
    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo()

    // Cell, and no row label
    const cell = page.getByTestId(`validation-expectation-superseded-${stuckBuild.id}-${tests.id}`)
    await expect(cell).toHaveAccessibleName('TESTS: superseded')
    await expect(page.getByTestId(`build-expectation-label-${stuckBuild.id}`)).toHaveCount(0)

    // State section of the hover card
    const card = page.getByTestId(`validation-expectation-card-${stuckBuild.id}-${tests.id}`)
    await expect(async () => {
        await page.mouse.move(0, 0)
        await cell.hover()
        await expect(card).toBeVisible({timeout: 1000})
    }).toPass()
    const state = card.getByTestId('validation-run-cell-card-state')
    await expect(state).toContainText('Superseded')
    await expect(state).toContainText('Required by SILVER · ran on 6 of the last 6 builds')
    await expect(card.getByTestId('validation-run-cell-card-state-superseded'))
        .toContainText(`Not run on this build: TESTS ran on a newer build, ${inFlightBuild.name}`)
    await expect(card.getByTestId('validation-manual-trigger')).toHaveCount(0)

    // Promotion
    await expect(branchPage.notGrantedMedal(stuckBuild, silver)).toHaveAccessibleName('SILVER: superseded')
    await page.mouse.move(0, 0)
    await branchPage.hoverNotGrantedMedal(stuckBuild, silver)
    await expect(page.getByTestId(`promotion-level-not-granted-state-${silver.id}`)).toHaveText('Superseded')
    await expect(page.getByTestId('auto-promotion-vs-superseded-TESTS')).toHaveText('Superseded')
})
