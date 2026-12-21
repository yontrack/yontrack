// @ts-check
const {expect} = require('@playwright/test');
const {gql} = require("graphql-request");
const {login} = require("../login");
const {BranchPage} = require("./branch");
const {test} = require("../../fixtures/connection");
const {graphQLCallMutation} = require("@ontrack/graphql");

/**
 * Continuous validation stamps on the branch page (#2278): count badges of the earlier runs on the
 * cell, and the History section of its hover card.
 */

const setSchedule = async (ontrack, validationStamp, cron) => {
    await graphQLCallMutation(
        ontrack.connection,
        'setValidationStampValidationSchedulePropertyById',
        gql`
            mutation ValidationSchedule($id: Int!, $cron: String!) {
                setValidationStampValidationSchedulePropertyById(input: {id: $id, cron: $cron}) {
                    errors {
                        message
                    }
                }
            }
        `,
        {id: Number(validationStamp.id), cron}
    )
}

const provisionSoakTest = async (ontrack, {schedule = true} = {}) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const validationStamp = await branch.createValidationStamp()
    if (schedule) {
        await setSchedule(ontrack, validationStamp, "*/15 * * * *")
    }
    const build = await branch.createBuild()
    const statuses = ["PASSED", "WARNING", "PASSED", "FAILED", "WARNING", "PASSED", "PASSED"]
    let run = undefined
    for (const status of statuses) {
        run = await build.validate(validationStamp, {status})
    }
    return {branch, build, validationStamp, run}
}

const openBranchPage = async (page, ontrack, branch) => {
    await login(page, ontrack)
    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo()
    return branchPage
}

test('a cell shows the counts of the earlier warnings and failures, and says them', async ({page, ontrack}) => {
    const {branch, build, validationStamp} = await provisionSoakTest(ontrack)
    await openBranchPage(page, ontrack, branch)

    await expect(page.getByTestId(`validation-run-cell-badge-warning-${build.id}-${validationStamp.id}`)).toHaveText('2')
    await expect(page.getByTestId(`validation-run-cell-badge-failed-${build.id}-${validationStamp.id}`)).toHaveText('1')
    await expect(page.getByRole('button', {name: `${validationStamp.name} — Passed, 2 earlier warnings, 1 earlier failure`}))
        .toBeVisible()
})

test('the hover card of a continuous validation shows its run history', async ({page, ontrack}) => {
    const {branch, validationStamp, run} = await provisionSoakTest(ontrack)
    const branchPage = await openBranchPage(page, ontrack, branch)

    const card = await branchPage.hoverValidationRunCell(run)
    const history = card.getByTestId('validation-run-cell-card-history')
    await expect(history.getByTestId('validation-run-cell-card-history-schedule')).toHaveText('Scheduled · Every 15 minutes')
    await expect(history).toContainText('7 runs')
    await expect(history.getByTestId('validation-run-cell-card-history-passed')).toContainText('4')
    await expect(history.getByTestId('validation-run-cell-card-history-warning')).toContainText('2')
    await expect(history.getByTestId('validation-run-cell-card-history-failed')).toContainText('1')
    await expect(history.getByTestId('validation-run-cell-card-history-pass-rate')).toContainText('57%')
    await expect(history.getByTestId('validation-run-cell-card-history-bars').getByRole('link')).toHaveCount(7)
    await expect(history.getByTestId('validation-run-cell-card-history-next-run')).toContainText('Next expected run')

    // All runs
    await history.getByRole('button', {name: 'All runs'}).click()
    await expect(page.getByRole('dialog')).toContainText(validationStamp.name)
})

test('a single run of a stamp without schedule has no History section and no badge', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const validationStamp = await branch.createValidationStamp()
    const build = await branch.createBuild()
    const run = await build.validate(validationStamp, {status: "FAILED"})
    const branchPage = await openBranchPage(page, ontrack, branch)

    const card = await branchPage.hoverValidationRunCell(run)
    await expect(card.getByTestId('validation-run-cell-card-header')).toBeVisible()
    await expect(card.getByTestId('validation-run-cell-card-history')).toHaveCount(0)
    await expect(page.getByTestId(`validation-run-cell-badge-failed-${build.id}-${validationStamp.id}`)).toHaveCount(0)
})
