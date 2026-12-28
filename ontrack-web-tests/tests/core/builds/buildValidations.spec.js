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
    await buildPage.switchValidationsView('Grouped')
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
