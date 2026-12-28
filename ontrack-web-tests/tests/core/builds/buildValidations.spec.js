import {expect} from "@playwright/test";
import {test} from "../../fixtures/connection";
import {login} from "../login";
import {BuildPage} from "./BuildPage";

/**
 * The Validations section of the build page (#2307): runs grouped by status by default, a table
 * view, and status quick filters applying to both.
 *
 * The build has one FAILED run, one WARNING run, two PASSED runs, and one stamp of its branch never
 * run on it.
 */
const setup = async (ontrack) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const failedStamp = await branch.createValidationStamp('FAILING')
    const warningStamp = await branch.createValidationStamp('WARNED')
    const passedStamp1 = await branch.createValidationStamp('PASSING-1')
    const passedStamp2 = await branch.createValidationStamp('PASSING-2')
    const notRunStamp = await branch.createValidationStamp('NEVER-RUN')
    const build = await branch.createBuild()
    const failed = await build.validate(failedStamp, {status: 'FAILED'})
    const warning = await build.validate(warningStamp, {status: 'WARNING'})
    const passed1 = await build.validate(passedStamp1, {status: 'PASSED'})
    const passed2 = await build.validate(passedStamp2, {status: 'PASSED'})
    return {build, failed, warning, passed1, passed2, notRunStamp}
}

const expectPressed = async (chip, pressed) => {
    await expect(chip).toHaveAttribute('aria-pressed', pressed ? 'true' : 'false')
}

test('the validations of the build page are grouped by status, passed runs collapsed', async ({page, ontrack}) => {
    const {build, failed, warning, passed1, passed2, notRunStamp} = await setup(ontrack)

    await login(page, ontrack)
    const buildPage = new BuildPage(page, build)
    await buildPage.goTo()

    // The count of the section: the runs
    await expect(page.getByTestId('validations-count')).toHaveText('4')

    // The quick filters, with their counts, All on
    await expectPressed(buildPage.validationStatusFilter('all'), true)
    await expect(buildPage.validationStatusFilter('FAILED')).toContainText('1')
    await expect(buildPage.validationStatusFilter('WARNING')).toContainText('1')
    await expect(buildPage.validationStatusFilter('PASSED')).toContainText('2')
    await expect(buildPage.validationStatusFilter('NOT_RUN')).toContainText('Not run')
    await expect(buildPage.validationStatusFilter('NOT_RUN')).toContainText('1')

    // Failures open
    await expect(buildPage.validationRunStatus(failed)).toBeVisible()
    await expect(buildPage.validationRunStatus(warning)).toBeVisible()
    // Passed runs collapsed...
    const passedToggle = page.getByTestId('build-validations-group-PASSED-toggle')
    await expect(passedToggle).toHaveAttribute('aria-expanded', 'false')
    await expect(buildPage.validationRunStatus(passed1)).toHaveCount(0)
    // ... until opened
    await buildPage.toggleValidationGroup('PASSED')
    await expect(passedToggle).toHaveAttribute('aria-expanded', 'true')
    await expect(buildPage.validationRunStatus(passed1)).toBeVisible()
    await expect(buildPage.validationRunStatus(passed2)).toBeVisible()

    // The stamp without a run
    await expect(buildPage.validationGroup('NOT_RUN').getByTestId(`build-validation-not-run-${notRunStamp.id}`)).toBeVisible()

    // Failures first, passed runs last, then the stamps without a run
    const groups = buildPage.validationsSection().getByTestId(/^build-validations-group-[A-Z_]+$/)
    await expect(groups).toHaveCount(4)
    await expect(groups.first()).toHaveAttribute('data-testid', /^build-validations-group-(FAILED|WARNING)$/)
    await expect(groups.nth(2)).toHaveAttribute('data-testid', 'build-validations-group-PASSED')
    await expect(groups.last()).toHaveAttribute('data-testid', 'build-validations-group-NOT_RUN')
})

test('filtering the validations of the build page by status', async ({page, ontrack}) => {
    const {build, failed, warning, passed1, notRunStamp} = await setup(ontrack)

    await login(page, ontrack)
    const buildPage = new BuildPage(page, build)
    await buildPage.goTo()
    await expect(buildPage.validationRunStatus(failed)).toBeVisible()

    const all = buildPage.validationStatusFilter('all')
    const failedChip = buildPage.validationStatusFilter('FAILED')
    const passedChip = buildPage.validationStatusFilter('PASSED')

    // FAILED only
    await failedChip.click()
    await expectPressed(failedChip, true)
    await expectPressed(all, false)
    await expect(buildPage.validationGroup('FAILED')).toBeVisible()
    await expect(buildPage.validationGroup('WARNING')).toHaveCount(0)
    await expect(buildPage.validationGroup('PASSED')).toHaveCount(0)
    await expect(buildPage.validationGroup('NOT_RUN')).toHaveCount(0)
    await expect(buildPage.validationRunStatus(failed)).toBeVisible()
    await expect(buildPage.validationRunStatus(warning)).toHaveCount(0)

    // FAILED and PASSED, combined
    await passedChip.click()
    await expectPressed(failedChip, true)
    await expectPressed(passedChip, true)
    await expect(buildPage.validationGroup('FAILED')).toBeVisible()
    await expect(buildPage.validationGroup('PASSED')).toBeVisible()
    await expect(buildPage.validationGroup('WARNING')).toHaveCount(0)

    // Toggling FAILED off again
    await failedChip.click()
    await expectPressed(failedChip, false)
    await expect(buildPage.validationGroup('FAILED')).toHaveCount(0)
    await expect(buildPage.validationGroup('PASSED')).toBeVisible()

    // The same filter applies to the table view, which lists the passed runs without grouping them
    await buildPage.switchValidationsView('Table')
    await expectPressed(passedChip, true)
    await expect(buildPage.validationRunStatus(passed1)).toBeVisible()
    await expect(buildPage.validationRunStatus(failed)).toHaveCount(0)
    await expect(buildPage.validationRunStatus(warning)).toHaveCount(0)

    // All resets the filter
    await all.click()
    await expectPressed(all, true)
    await expectPressed(passedChip, false)
    await expect(buildPage.validationRunStatus(failed)).toBeVisible()
    await expect(buildPage.validationRunStatus(warning)).toBeVisible()
    await expect(buildPage.validationRunStatus(passed1)).toBeVisible()

    // Not run only: the table has no run to list, the grouped view lists the stamp
    await buildPage.validationStatusFilter('NOT_RUN').click()
    await expect(buildPage.validationsSection().getByTestId('build-validations-table-not-run')).toBeVisible()
    await buildPage.switchValidationsView('By status')
    await expect(buildPage.validationGroup('NOT_RUN').getByTestId(`build-validation-not-run-${notRunStamp.id}`)).toBeVisible()
    await expect(buildPage.validationGroup('FAILED')).toHaveCount(0)
})

test('the table view of the build page validations is remembered', async ({page, ontrack}) => {
    const {build, passed1} = await setup(ontrack)

    await login(page, ontrack)
    const buildPage = new BuildPage(page, build)
    await buildPage.goTo()

    await buildPage.switchValidationsView('Table')
    // Not grouped: the passed runs are listed straight away
    await expect(buildPage.validationRunStatus(passed1)).toBeVisible()

    await page.reload()
    await buildPage.checkOnBuildPage()
    await expect(buildPage.validationsSection().getByTestId('build-validations-table')).toBeVisible()
})

/**
 * The by stamp view (#2312): a stamp running again and again takes one row, and hides none of the
 * others.
 *
 * SOAK runs 15 times, failing at its 3rd, 7th and 11th runs, its latest one passed. WARNED and
 * BUILT run once, and NEVER-RUN has no run.
 */
const setupRepeated = async (ontrack) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const builtStamp = await branch.createValidationStamp('BUILT')
    const soakStamp = await branch.createValidationStamp('SOAK')
    const warnedStamp = await branch.createValidationStamp('WARNED')
    const notRunStamp = await branch.createValidationStamp('NEVER-RUN')
    const build = await branch.createBuild()
    const built = await build.validate(builtStamp, {status: 'PASSED'})
    const soakRuns = []
    for (let n = 1; n <= 15; n++) {
        soakRuns.push(await build.validate(soakStamp, {status: [3, 7, 11].includes(n) ? 'FAILED' : 'PASSED'}))
    }
    const warned = await build.validate(warnedStamp, {status: 'WARNING'})
    return {build, builtStamp, soakStamp, warnedStamp, notRunStamp, built, soakRuns, warned}
}

test('the validations of the build page grouped by stamp, one row per stamp', async ({page, ontrack}) => {
    const {build, builtStamp, soakStamp, warnedStamp, notRunStamp, soakRuns, warned} = await setupRepeated(ontrack)

    await login(page, ontrack)
    const buildPage = new BuildPage(page, build)
    await buildPage.goTo()
    await buildPage.switchValidationsView('By stamp')

    // Every stamp is visible, without any Load more: the latest run not passed first, no run last
    const rows = buildPage.validationsSection().getByTestId(/^build-validation-stamp-\d+$/)
    await expect(rows).toHaveCount(4)
    await expect(rows.nth(0)).toHaveAttribute('data-testid', `build-validation-stamp-${warnedStamp.id}`)
    await expect(rows.nth(1)).toHaveAttribute('data-testid', `build-validation-stamp-${builtStamp.id}`)
    await expect(rows.nth(2)).toHaveAttribute('data-testid', `build-validation-stamp-${soakStamp.id}`)
    await expect(rows.nth(3)).toHaveAttribute('data-testid', `build-validation-stamp-${notRunStamp.id}`)
    await expect(buildPage.validationStampRow(notRunStamp)).toContainText('Not run')

    // The repeated stamp: its latest run, and the strip of its runs
    const soakRow = buildPage.validationStampRow(soakStamp)
    await expect(soakRow.getByTestId(`validation-run-table-status-${soakRuns[14].id}`)).toContainText('Passed')
    const strip = buildPage.validationStampStrip(soakStamp)
    await expect(strip).toContainText('15 runs')
    await expect(strip).toHaveAttribute('aria-label', 'Last 15 runs of SOAK: 12 passed, 3 failed')

    // Its history: the 14 other runs, 10 at a time
    await buildPage.toggleValidationStamp(soakStamp)
    const more = buildPage.validationsSection().getByTestId(`build-validations-stamp-${soakStamp.id}-more`)
    await expect(more).toHaveText('Load more (4 left)')
    await expect(buildPage.validationRunStatus(soakRuns[13])).toBeVisible()
    await more.click()
    await expect(buildPage.validationRunStatus(soakRuns[0])).toBeVisible()
    await expect(more).toHaveCount(0)

    // A quick transition on a latest run updates its row, which stays open on its history
    const popover = await buildPage.validationRunQuickTransition(warned)
    await popover.applyStatus('Fixed')
    await expect(buildPage.validationRunStatus(warned)).toContainText('Fixed')
    await expect(buildPage.validationRunStatus(soakRuns[0])).toBeVisible()
})

test('filtering the validations of the build page grouped by stamp', async ({page, ontrack}) => {
    const {build, builtStamp, soakStamp, warnedStamp, notRunStamp, soakRuns} = await setupRepeated(ontrack)

    await login(page, ontrack)
    const buildPage = new BuildPage(page, build)
    await buildPage.goTo()
    await buildPage.switchValidationsView('By stamp')
    await expect(buildPage.validationStampRow(builtStamp)).toBeVisible()

    // Failed: the repeated stamp only, its history restricted to its failures
    await buildPage.validationStatusFilter('FAILED').click()
    await expect(buildPage.validationStampRow(builtStamp)).toHaveCount(0)
    await expect(buildPage.validationStampRow(warnedStamp)).toHaveCount(0)
    await expect(buildPage.validationStampRow(notRunStamp)).toHaveCount(0)
    // The latest run is still shown, passed
    await expect(buildPage.validationRunStatus(soakRuns[14])).toContainText('Passed')
    await buildPage.toggleValidationStamp(soakStamp)
    await expect(buildPage.validationRunStatus(soakRuns[10])).toBeVisible()
    await expect(buildPage.validationRunStatus(soakRuns[6])).toBeVisible()
    await expect(buildPage.validationRunStatus(soakRuns[2])).toBeVisible()
    await expect(buildPage.validationRunStatus(soakRuns[13])).toHaveCount(0)

    // The stamp filter narrows the rows
    await buildPage.validationStatusFilter('all').click()
    await buildPage.validationsSection().getByTestId('build-validations-stamp-filter').fill('war')
    await expect(buildPage.validationStampRow(soakStamp)).toHaveCount(0)
    await expect(buildPage.validationStampRow(warnedStamp)).toBeVisible()

    // The view is remembered
    await page.reload()
    await buildPage.checkOnBuildPage()
    await expect(buildPage.validationsSection().getByTestId('build-validations-stamps')).toBeVisible()
})
