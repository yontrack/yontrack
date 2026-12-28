import {login} from "../login";
import {test} from "../../fixtures/connection";
import {BuildPage} from "../builds/BuildPage";
import {BranchPage} from "../branches/branch";
import {PromotionLevelPage} from "./PromotionLevelPage";
import {expect} from "@playwright/test";
import path from "node:path";

/**
 * SILVER is auto promoted on BUILD, on the stamps matching `.*TESTS`, and on BRONZE.
 *
 * On the build: BUILD passed, UNIT.TESTS failed, INTEGRATION.TESTS never ran, SECURITY.SCAN
 * (not required) passed, BRONZE granted - and SILVER granted by hand, unless `grantSilver` is false.
 *
 * Not granted, SILVER is therefore failed (#2280): UNIT.TESTS, which it requires, failed.
 *
 * GOLD has no auto promotion, and is never granted.
 *
 * The not-granted medals of the branch builds view are enabled on the branch, unless `notGrantedMedals`
 * is false: they are off by default.
 */
const setup = async (ontrack, {grantSilver = true, notGrantedMedals = true} = {}) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    if (notGrantedMedals) await branch.setNotGrantedMedals(true)
    const buildVs = await branch.createValidationStamp('BUILD')
    const unitTests = await branch.createValidationStamp('UNIT.TESTS')
    const integrationTests = await branch.createValidationStamp('INTEGRATION.TESTS')
    const securityScan = await branch.createValidationStamp('SECURITY.SCAN')
    const bronze = await branch.createPromotionLevel('BRONZE')
    const silver = await branch.createPromotionLevel('SILVER')
    const gold = await branch.createPromotionLevel('GOLD', {description: 'Ready for production'})
    await silver.setAutoPromotionProperty({
        validationStamps: [buildVs],
        include: '.*TESTS',
        promotionLevels: [bronze],
    })
    const build = await branch.createBuild()
    const buildRun = await build.validate(buildVs)
    await build.validate(unitTests, {status: 'FAILED'})
    await build.validate(securityScan)
    await build.promote(bronze)
    const silverRun = grantSilver ? await build.promote(silver) : null
    return {branch, build, bronze, silver, gold, silverRun, buildRun, stamps: [buildVs, unitTests, integrationTests]}
}

const checkBuildConditions = async (popover, {buildRun}) => {
    const conditions = popover.getByTestId('auto-promotion-conditions')
    await expect(popover.getByText('Auto promotion conditions')).toBeVisible()
    await expect(conditions.getByTestId('auto-promotion-summary'))
        .toHaveText('1/3 validations passed · 1/1 promotion granted')
    // Ran - linked to its latest run
    await expect(conditions.getByTestId('auto-promotion-vs-link-BUILD'))
        .toHaveAttribute('href', `/validationRun/${buildRun.id}`)
    await expect(conditions.getByTestId('auto-promotion-vs-UNIT.TESTS')).toContainText('Failed')
    await expect(conditions.getByTestId('auto-promotion-vs-failed-UNIT.TESTS')).toHaveText('Failed')
    await expect(conditions.getByTestId('auto-promotion-vs-failed-BUILD')).toHaveCount(0)
    // Never ran, required and on the latest build: waiting (#2283, #2291)
    await expect(conditions.getByTestId('auto-promotion-vs-INTEGRATION.TESTS')).toContainText('Waiting')
    // Not required
    await expect(conditions.getByTestId('auto-promotion-vs-SECURITY.SCAN')).toHaveCount(0)
    // Granted
    await expect(conditions.getByTestId('auto-promotion-pl-link-BRONZE')).toBeVisible()
    await expect(conditions.getByTestId('auto-promotion-patterns')).toContainText('.*TESTS')
}

test('the promotion run popover of the branch builds view shows the auto promotion conditions', async ({page, ontrack}) => {
    const {branch, silver, silverRun, buildRun} = await setup(ontrack)

    await login(page, ontrack)
    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo()

    await branchPage.hoverPromotionRun(silver)
    await checkBuildConditions(page.getByTestId(`promotion-run-popover-${silverRun.id}`), {buildRun})
})

test('the promotion run popover of the build page shows the auto promotion conditions', async ({page, ontrack}) => {
    const {build, silver, silverRun, buildRun} = await setup(ontrack)

    await login(page, ontrack)
    const buildPage = new BuildPage(page, build)
    await buildPage.goTo()

    const promotionsSection = await buildPage.getPromotionInfoSection()
    await promotionsSection.hoverPromotionRun(silver)
    await checkBuildConditions(page.getByTestId(`build-promotion-run-popover-${silverRun.id}`), {buildRun})
})

test('the popover of a promotion not granted on the build page shows the auto promotion conditions', async ({page, ontrack}) => {
    const {build, silver, buildRun} = await setup(ontrack, {grantSilver: false})

    await login(page, ontrack)
    const buildPage = new BuildPage(page, build)
    await buildPage.goTo()

    const promotionsSection = await buildPage.getPromotionInfoSection()
    // The row of the level, listed although not granted, names its state (#2307)
    await expect(promotionsSection.status(silver)).toHaveText('Failed')
    const popover = await promotionsSection.hoverPromotionLevel(silver)
    await expect(popover).toBeVisible()
    await expect(page.locator('.ant-popover-title').filter({hasText: 'SILVER'})).toContainText('Failed')
    await checkBuildConditions(popover, {buildRun})
})

test('the popover of a promotion not granted on the build page opens on keyboard focus', async ({page, ontrack}) => {
    const {build, silver, buildRun} = await setup(ontrack, {grantSilver: false})

    await login(page, ontrack)
    const buildPage = new BuildPage(page, build)
    await buildPage.goTo()

    const promotionsSection = await buildPage.getPromotionInfoSection()
    const medal = promotionsSection.section.getByTestId(`build-promotion-level-trigger-${silver.id}`)
    await expect(medal).toBeVisible()
    await medal.focus()

    const popover = promotionsSection.promotionLevelPopover(silver)
    await expect(popover).toBeVisible()
    await checkBuildConditions(popover, {buildRun})
})

test('the popover of a promotion not granted, without auto promotion, shows its description only', async ({page, ontrack}) => {
    const {build, gold} = await setup(ontrack, {grantSilver: false})

    await login(page, ontrack)
    const buildPage = new BuildPage(page, build)
    await buildPage.goTo()

    const promotionsSection = await buildPage.getPromotionInfoSection()
    await promotionsSection.hoverPromotionLevel(gold)
    const popover = page.getByTestId(`build-promotion-level-popover-${gold.id}`)
    await expect(popover).toContainText('Ready for production')
    await expect(page.locator('.ant-popover-title').filter({hasText: 'GOLD'})).toContainText('Not granted')
    await expect(popover.getByTestId(`build-auto-promotion-conditions-${gold.id}`)).toHaveCount(0)
    await expect(popover.getByText('Auto promotion conditions')).toHaveCount(0)
    await expect(popover.getByText('No auto promotion condition')).toHaveCount(0)
})

test('the not-granted medal of the branch builds view shows the conditions, which are only loaded on hover', async ({page, ontrack}) => {
    const {branch, build, silver, buildRun} = await setup(ontrack, {grantSilver: false})

    const conditionsRequests = []
    page.on('request', request => {
        if (request.postData()?.includes('BuildAutoPromotionConditions')) {
            conditionsRequests.push(request)
        }
    })

    await login(page, ontrack)
    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo()

    const medal = branchPage.notGrantedMedal(build, silver)
    await expect(medal).toBeVisible()
    expect(conditionsRequests).toHaveLength(0)

    const popover = await branchPage.hoverNotGrantedMedal(build, silver)
    await expect(page.getByTestId(`promotion-level-not-granted-title-${silver.id}`)).toContainText('Failed')
    await checkBuildConditions(popover, {buildRun})
    expect(conditionsRequests).toHaveLength(1)
})

test('the not-granted medal of the branch builds view opens its popover on keyboard focus', async ({page, ontrack}) => {
    const {branch, build, bronze, silver, buildRun} = await setup(ontrack, {grantSilver: false})

    await login(page, ontrack)
    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo()

    const medal = branchPage.notGrantedMedal(build, silver)
    await expect(medal).toBeVisible()
    // Tabbing from the medal before it
    await page.locator(`.promotion-run-pl-${bronze.id}`).focus()
    await page.keyboard.press('Tab')
    await expect(medal).toBeFocused()

    await expect(page.getByTestId(`promotion-level-not-granted-title-${silver.id}`)).toContainText('Failed')
    await checkBuildConditions(branchPage.notGrantedPopover(build, silver), {buildRun})
})

test('the not-granted medal of the branch builds view links to the promotion level, and names its state', async ({page, ontrack}) => {
    const {branch, build, silver} = await setup(ontrack, {grantSilver: false})

    await login(page, ontrack)
    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo()

    const medal = branchPage.notGrantedMedal(build, silver)
    await expect(medal).toHaveAttribute('href', `/promotionLevel/${silver.id}`)
    await expect(medal).toHaveRole('link')
    await expect(medal).toHaveAccessibleName('SILVER: failed')
})

test('the not-granted medal of the branch builds view tells a failed promotion from a missing one', async ({page, ontrack}) => {
    const {branch, build: failedBuild, silver, stamps} = await setup(ontrack, {grantSilver: false})
    // Every validation SILVER requires passed on this one, but it is not BRONZE: SILVER is missing. A
    // validation it lacks would make it pending, blocked or - run on a newer build - superseded (#2283, #2294)
    const missingBuild = await branch.createBuild()
    for (const stamp of stamps) {
        await missingBuild.validate(stamp)
    }

    await login(page, ontrack)
    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo()

    const failed = branchPage.notGrantedMedal(failedBuild, silver)
    await expect(failed).toHaveAccessibleName('SILVER: failed')
    await expect(failed).toHaveClass(/ot-promotion-failed/)
    await expect(page.getByTestId(`branch-promotion-level-failed-badge-${failedBuild.id}-${silver.id}`)).toHaveText('✕')

    const missing = branchPage.notGrantedMedal(missingBuild, silver)
    await expect(missing).toHaveAccessibleName('SILVER: missing')
    await expect(missing).not.toHaveClass(/ot-promotion-failed/)
    await expect(missing.locator('.ot-promotion-not-granted-medal')).toHaveCSS('outline-style', 'dashed')
    await expect(page.getByTestId(`branch-promotion-level-failed-badge-${missingBuild.id}-${silver.id}`)).toHaveCount(0)

    await branchPage.hoverNotGrantedMedal(missingBuild, silver)
    await expect(page.getByTestId(`promotion-level-not-granted-state-${silver.id}`)).toHaveText('Missing')
})

test('the not-granted medal of the branch builds view is greyed, and faded only when it is an image', async ({page, ontrack}) => {
    const {branch, build, bronze, silver, gold} = await setup(ontrack, {grantSilver: false})
    await gold.setAutoPromotionProperty({include: '.*TESTS'})

    await login(page, ontrack)
    const goldPage = new PromotionLevelPage(page, gold)
    await goldPage.goTo()
    await goldPage.changeImage(path.join(__dirname, 'gold.png'))

    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo()

    // Without an image: its initials have to stay readable, so greyed but not faded
    const silverMedal = branchPage.notGrantedMedal(build, silver).locator('.ot-promotion-not-granted-medal')
    await expect(silverMedal).toHaveCSS('filter', 'grayscale(1)')
    await expect(silverMedal.getByTestId(`promotion-level-icon-${silver.id}`)).toHaveCSS('opacity', '1')

    // With an image: a greyed image can look like a granted one, so faded too
    const goldMedal = branchPage.notGrantedMedal(build, gold).locator('.ot-promotion-not-granted-medal')
    await expect(goldMedal).toHaveCSS('filter', 'grayscale(1)')
    await expect(goldMedal.getByTestId(`promotion-level-image-${gold.id}`)).toHaveCSS('opacity', '0.4')

    // A granted medal keeps its colours
    await expect(page.locator(`.promotion-run-pl-${bronze.id}`)).toBeVisible()
    await expect(page.locator(`.promotion-run-pl-${bronze.id} [data-testid="promotion-level-icon-${bronze.id}"]`)).toHaveCSS('filter', 'none')
})

test('the medals and the validations of the branch builds view are aligned, granted or not, images or not, run or not', async ({page, ontrack}) => {
    const {branch, build, bronze, silver, gold} = await setup(ontrack, {grantSilver: false})
    await gold.setAutoPromotionProperty({include: '.*TESTS'})
    const iron = await branch.createPromotionLevel('IRON')
    await build.promote(iron)
    // Neither required nor run before: not expected, a plain empty cell (#2283)
    await branch.createValidationStamp('LINT')

    await login(page, ontrack)
    for (const level of [iron, gold]) {
        const levelPage = new PromotionLevelPage(page, level)
        await levelPage.goTo()
        await levelPage.changeImage(path.join(__dirname, 'gold.png'))
        await levelPage.checkImage()
    }

    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo()

    const medals = {
        'granted, generated tile': page.locator(`.promotion-run-pl-${bronze.id} [data-testid="promotion-level-icon-${bronze.id}"]`),
        'granted, image': page.locator(`.promotion-run-pl-${iron.id} [data-testid="promotion-level-image-${iron.id}"]`),
        'not granted, generated tile': branchPage.notGrantedMedal(build, silver).getByTestId(`promotion-level-icon-${silver.id}`),
        'not granted, image': branchPage.notGrantedMedal(build, gold).getByTestId(`promotion-level-image-${gold.id}`),
        'validation passed': page.locator('[data-status="PASSED"]').first(),
        'validation failed': page.locator('[data-status="FAILED"]').first(),
        'validation not run': page.locator('[data-status="NONE"]').first(),
        // INTEGRATION.TESTS, required by SILVER (#2283)
        'validation waiting': page.locator('.ot-validation-expectation').first(),
    }
    const centers = {}
    for (const [name, medal] of Object.entries(medals)) {
        await expect(medal).toBeVisible()
        const {y, height} = await medal.boundingBox()
        centers[name] = y + height / 2
    }

    const expected = centers['granted, generated tile']
    for (const name of Object.keys(medals)) {
        expect.soft(Math.abs(centers[name] - expected), `${name}: ${JSON.stringify(centers)}`).toBeLessThanOrEqual(1)
    }
})

test('the branch builds view has no not-granted medal for a level without auto promotion', async ({page, ontrack}) => {
    const {branch, build, silver, gold} = await setup(ontrack, {grantSilver: false})

    await login(page, ontrack)
    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo()

    await expect(branchPage.notGrantedMedal(build, silver)).toBeVisible()
    await expect(branchPage.notGrantedMedal(build, gold)).toHaveCount(0)
})

test('the branch builds view shows the normal medal of a granted level, with or without auto promotion', async ({page, ontrack}) => {
    const {branch, build, silver, gold} = await setup(ontrack)
    await build.promote(gold)

    await login(page, ontrack)
    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo()

    await expect(page.locator(`.promotion-run-pl-${silver.id}`)).toBeVisible()
    await expect(branchPage.notGrantedMedal(build, silver)).toHaveCount(0)
    await expect(page.locator(`.promotion-run-pl-${gold.id}`)).toBeVisible()
    await expect(branchPage.notGrantedMedal(build, gold)).toHaveCount(0)
})

test("the medals of the branch builds view follow the branch's order", async ({page, ontrack}) => {
    const {branch, build, bronze, silver, gold} = await setup(ontrack, {grantSilver: false})
    await build.promote(gold)

    await login(page, ontrack)
    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo()

    await expect(branchPage.notGrantedMedal(build, silver)).toBeVisible()
    const medals = page.locator(`.promotion-run-pl-${bronze.id}, .promotion-run-pl-${gold.id}`)
        .or(branchPage.notGrantedMedal(build, silver))
    await expect(medals).toHaveCount(3)
    await expect(medals.nth(0)).toHaveClass(`promotion-run-pl-${bronze.id}`)
    await expect(medals.nth(1)).toHaveAccessibleName('SILVER: failed')
    await expect(medals.nth(2)).toHaveClass(`promotion-run-pl-${gold.id}`)
})

test('an auto-promoted level has no not-granted medal by default, and has it once the branch property is set', async ({page, ontrack}) => {
    const {branch, build, bronze, silver} = await setup(ontrack, {grantSilver: false, notGrantedMedals: false})

    await login(page, ontrack)
    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo()

    await expect(page.locator(`.promotion-run-pl-${bronze.id}`)).toBeVisible()
    await expect(branchPage.allNotGrantedMedals()).toHaveCount(0)

    await branch.setNotGrantedMedals(true)
    await branchPage.goTo()

    await expect(branchPage.notGrantedMedal(build, silver)).toBeVisible()
})

test('a branch without auto promotion has no not-granted medal', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    await branch.setNotGrantedMedals(true)
    const bronze = await branch.createPromotionLevel('BRONZE')
    await branch.createPromotionLevel('SILVER')
    const build = await branch.createBuild()
    await build.promote(bronze)

    await login(page, ontrack)
    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo()

    await expect(page.locator(`.promotion-run-pl-${bronze.id}`)).toBeVisible()
    await expect(branchPage.allNotGrantedMedals()).toHaveCount(0)
})

test('the auto promotion decoration of the branch promotion levels shows the conditions', async ({page, ontrack}) => {
    const {branch} = await setup(ontrack)

    await login(page, ontrack)
    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo()
    await branchPage.navigateToPromotions()

    await page.getByTestId('auto-promotion-decoration').hover()
    const conditions = page.getByTestId('auto-promotion-conditions')
    await expect(conditions).toBeVisible()
    // Effective stamps, in branch order
    // (by test id: the text of a row also carries the initials of the stamp's generated icon)
    const stamps = conditions.getByTestId(/^auto-promotion-vs-/)
    await expect(stamps).toHaveCount(3)
    expect(await stamps.evaluateAll(rows => rows.map(row => row.dataset.testid))).toEqual([
        'auto-promotion-vs-BUILD',
        'auto-promotion-vs-UNIT.TESTS',
        'auto-promotion-vs-INTEGRATION.TESTS',
    ])
    await expect(conditions.getByTestId('auto-promotion-pl-BRONZE')).toBeVisible()
    // Plain variant: no state for a build
    await expect(conditions.getByTestId('auto-promotion-summary')).toHaveCount(0)
    await expect(conditions.getByText('Not run')).toHaveCount(0)
})
