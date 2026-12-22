// @ts-check
const {expect} = require('@playwright/test');
const {login} = require("../login");
const {BranchPage} = require("./branch");
const {test} = require("../../fixtures/connection");
const {gql} = require("graphql-request");
const {graphQLCallMutation} = require("@ontrack/graphql");

/**
 * Validations which only run on a schedule, on the latest build of the branch (#2284): the clock badge
 * of the column header, scheduled and superseded cells with their hover card, and the promotions which
 * require them.
 *
 * NIGHTLY runs every day at 02:00 on the latest build, and GOLD requires it. Build 1 has no run, build 2
 * has one: build 1 is superseded by build 2. Build 3, the latest, has none: scheduled - created a moment
 * ago, its scheduled run is the next night's.
 */
const setSchedule = async (ontrack, validationStamp) => {
    await graphQLCallMutation(
        ontrack.connection,
        'setValidationStampValidationSchedulePropertyById',
        gql`
            mutation ValidationSchedule($id: Int!) {
                setValidationStampValidationSchedulePropertyById(input: {
                    id: $id,
                    cron: "0 2 * * *",
                    runsOn: "LATEST_BUILD",
                    triggerText: "gh workflow run nightly.yml"
                }) {
                    errors {
                        message
                    }
                }
            }
        `,
        {id: Number(validationStamp.id)}
    )
}

const setup = async (ontrack) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    await branch.setNotGrantedMedals(true)
    const nightly = await branch.createValidationStamp('NIGHTLY')
    await setSchedule(ontrack, nightly)
    const gold = await branch.createPromotionLevel('GOLD')
    await gold.setAutoPromotionProperty({validationStamps: [nightly]})
    const supersededBuild = await branch.createBuild()
    const ranBuild = await branch.createBuild()
    await ranBuild.validate(nightly)
    const latestBuild = await branch.createBuild()
    return {branch, nightly, gold, supersededBuild, ranBuild, latestBuild}
}

test('scheduled and superseded validations, and the promotions which require them', async ({page, ontrack}) => {
    const {branch, nightly, gold, supersededBuild, ranBuild, latestBuild} = await setup(ontrack)
    await login(page, ontrack)
    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo()

    // Header - the sticky header of the table draws its header row twice
    await expect(page.getByTestId(`validation-stamp-scheduled-badge-${nightly.id}`).first())
        .toHaveAccessibleName(/^NIGHTLY: Runs on a schedule on the latest build: Every day at 02:00/)

    // Cells
    await expect(page.getByTestId(`validation-expectation-scheduled-${latestBuild.id}-${nightly.id}`))
        .toHaveAccessibleName('NIGHTLY: scheduled')
    await expect(page.getByTestId(`validation-expectation-superseded-${supersededBuild.id}-${nightly.id}`))
        .toHaveAccessibleName('NIGHTLY: superseded')
    // Neither in flight nor stuck: no row label
    await expect(page.getByTestId(`build-expectation-label-${latestBuild.id}`)).toHaveCount(0)

    // Hover card of the scheduled cell
    const cell = page.getByTestId(`validation-expectation-scheduled-${latestBuild.id}-${nightly.id}`)
    const card = page.getByTestId(`validation-expectation-card-${latestBuild.id}-${nightly.id}`)
    await expect(async () => {
        await page.mouse.move(0, 0)
        await cell.hover()
        await expect(card).toBeVisible({timeout: 1000})
    }).toPass()
    const state = card.getByTestId('validation-run-cell-card-state')
    await expect(state).toContainText('Scheduled')
    await expect(state).toContainText('Runs on a schedule on the latest build of the branch')
    await expect(card.getByTestId('validation-run-cell-card-state-next-run')).toContainText('Next run starts at')
    await expect(card.getByTestId('validation-manual-trigger')).toContainText('gh workflow run nightly.yml')
    await expect(card.getByTestId('validation-run-cell-card-state-last-run')).toContainText(`on ${ranBuild.name}`)

    // Hover card of the superseded cell
    const supersededCell = page.getByTestId(`validation-expectation-superseded-${supersededBuild.id}-${nightly.id}`)
    const supersededCard = page.getByTestId(`validation-expectation-card-${supersededBuild.id}-${nightly.id}`)
    await expect(async () => {
        await page.mouse.move(0, 0)
        await supersededCell.hover()
        await expect(supersededCard).toBeVisible({timeout: 1000})
    }).toPass()
    await expect(supersededCard.getByTestId('validation-run-cell-card-state-superseded'))
        .toContainText(`Not run: the scheduled run went to a newer build (${ranBuild.name})`)

    // Promotions
    await expect(branchPage.notGrantedMedal(latestBuild, gold)).toHaveAccessibleName('GOLD: scheduled')
    await expect(page.getByTestId(`branch-promotion-level-scheduled-badge-${latestBuild.id}-${gold.id}`)).toBeVisible()
    await expect(branchPage.notGrantedMedal(supersededBuild, gold)).toHaveAccessibleName('GOLD: superseded')
    await page.mouse.move(0, 0)
    await branchPage.hoverNotGrantedMedal(latestBuild, gold)
    await expect(page.getByTestId(`promotion-level-not-granted-state-${gold.id}`)).toHaveText('Scheduled')
    await expect(page.getByTestId('auto-promotion-vs-scheduled-NIGHTLY')).toHaveText('Scheduled')
})
