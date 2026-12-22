// @ts-check
const {expect} = require('@playwright/test');
const {login} = require("../login");
const {BranchPage} = require("./branch");
const {test} = require("../../fixtures/connection");

/**
 * Validations a build is expected to get and which have not reported (#2283): in flight and stuck
 * cells, the row label, the State section of the hover card, and the promotions they hold back.
 *
 * TESTS, required by SILVER, ran on six builds right after their creation: its limit is the floor of
 * 15 min. A seventh build, backdated by two hours, has no run: stuck, SILVER blocked. An eighth, just
 * created, has none either: in flight, SILVER pending.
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

test('in-flight and stuck validations, their row labels and the promotions they hold back', async ({page, ontrack}) => {
    const {branch, tests, silver, stuckBuild, inFlightBuild} = await setup(ontrack)
    await login(page, ontrack)
    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo()

    // Cells
    await expect(page.getByRole('img', {name: 'TESTS: stuck'})).toBeVisible()
    await expect(page.getByTestId(`validation-expectation-stuck-${stuckBuild.id}-${tests.id}`)).toBeVisible()
    await expect(page.getByTestId(`validation-expectation-hourglass-${stuckBuild.id}-${tests.id}`)).toBeVisible()
    await expect(page.getByTestId(`validation-expectation-in_flight-${inFlightBuild.id}-${tests.id}`))
        .toHaveAccessibleName('TESTS: in flight')

    // Row labels
    await expect(page.getByTestId(`build-expectation-label-${stuckBuild.id}`)).toHaveText(/^Stuck · 2 h/)
    await expect(page.getByTestId(`build-expectation-label-${inFlightBuild.id}`)).toHaveText(/^In flight · \d+ min$/)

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
