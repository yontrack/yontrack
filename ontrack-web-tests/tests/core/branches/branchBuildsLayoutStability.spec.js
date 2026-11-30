import {expect} from "@playwright/test";
import {test} from "../../fixtures/connection";
import {login} from "../login";
import {BranchPage} from "./branch";
import {setPreferences} from "@ontrack/preferences";

/**
 * The builds matrix of the branch page must not move sideways while it loads: once the first row
 * of builds is there, its validation runs stay where they are while the rest of the row - medals,
 * decorations, badges - arrives.
 */

// A 1x1 PNG: the icon is drawn at its box size whatever the image's own size
const PNG = 'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=='

const putImage = async (ontrack, path) => {
    const response = await fetch(`${ontrack.connection.backend}/rest/structure/${path}/image`, {
        method: 'PUT',
        headers: {'X-Ontrack-Token': ontrack.connection.token, 'Content-Type': 'text/plain'},
        body: PNG,
    })
    if (!response.ok) throw new Error(`PUT ${path} image: ${response.status}`)
}

/**
 * Runs in the page from its very start: on every frame, where the first validation run of the
 * first row of builds sits, horizontally.
 */
const sampleFirstRunPosition = () => {
    window.__otPositions = []
    const sample = () => {
        const cell = document.querySelector('[data-testid="branch-builds"] tbody tr[data-row-key] td.ot-validation-stamp')
        if (cell) {
            window.__otPositions.push(Math.round(cell.getBoundingClientRect().left))
        }
        requestAnimationFrame(next)
    }
    // After the frame: rAF callbacks run before layout and before the resize observers, which may
    // still correct what is measured there before anything is painted
    const next = () => setTimeout(sample, 0)
    requestAnimationFrame(next)
}

test('the validation runs of the builds matrix do not move sideways while the page loads', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const promotionLevels = []
    for (const name of ['BRONZE', 'SILVER', 'GOLD']) {
        const promotionLevel = await branch.createPromotionLevel(name)
        await putImage(ontrack, `promotionLevels/${promotionLevel.id}`)
        promotionLevels.push(promotionLevel)
    }
    const validationStamps = []
    for (let i = 0; i < 8; i++) {
        const validationStamp = await branch.createValidationStamp(`vs-${i}`)
        await putImage(ontrack, `validationStamps/${validationStamp.id}`)
        validationStamps.push(validationStamp)
    }
    for (let b = 0; b < 8; b++) {
        const build = await branch.createBuild()
        for (const validationStamp of validationStamps) {
            await build.validate(validationStamp, {status: 'PASSED'})
        }
        // Builds with more or fewer medals, as on a real branch
        for (const promotionLevel of promotionLevels.slice(0, b % 4)) {
            await build.promote(promotionLevel)
        }
    }

    await setPreferences(ontrack, {branchViewVsGroups: false})
    await page.setViewportSize({width: 1600, height: 900})
    await login(page, ontrack)

    // The images arrive one by one, as they do on a busy instance
    let imageCount = 0
    await page.route('**/api/protected/images/**', async (route) => {
        const delay = 100 + 60 * (imageCount++ % 20)
        await new Promise(resolve => setTimeout(resolve, delay))
        return route.continue()
    })
    await page.addInitScript(sampleFirstRunPosition)

    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo({withBuilds: true})
    // Every image has arrived, and then some
    await page.waitForLoadState('networkidle')
    await page.waitForTimeout(500)

    const positions = await page.evaluate(() => window.__otPositions)
    const distinct = [...new Set(positions)]
    expect(distinct, `The first validation run moved between ${distinct.join(', ')}`).toHaveLength(1)
})

/**
 * Runs in the page: on every frame, where the open popover sits, and how tall it is. Read from the
 * layout (inline position, offset height), not from the bounding box, which the opening animation
 * scales.
 */
const samplePopover = () => {
    window.__otPopover = []
    const sample = () => {
        const popover = document.querySelector('.ant-popover:not(.ant-popover-hidden)')
        // A popover kept invisible while its content loads is not seen moving
        if (popover && getComputedStyle(popover).visibility !== 'hidden') {
            const {left, top, bottom} = popover.style
            window.__otPopover.push(`${left}/${top}/${bottom}/${popover.offsetHeight}`)
        }
        requestAnimationFrame(next)
    }
    const next = () => setTimeout(sample, 0)
    requestAnimationFrame(next)
}

test('the popover of a promotion medal does not move or grow once it is open', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const validationStamps = []
    for (let i = 0; i < 8; i++) {
        const validationStamp = await branch.createValidationStamp(`vs-${i}`)
        await putImage(ontrack, `validationStamps/${validationStamp.id}`)
        validationStamps.push(validationStamp)
    }
    const gold = await branch.createPromotionLevel('GOLD')
    await putImage(ontrack, `promotionLevels/${gold.id}`)
    await gold.setAutoPromotionProperty({validationStamps})
    // The medal hovered is low enough on the page for the popover to open above it
    for (let b = 0; b < 8; b++) {
        const build = await branch.createBuild()
        for (const validationStamp of validationStamps) {
            await build.validate(validationStamp, {status: 'PASSED'})
        }
        await build.promote(gold)
    }

    await setPreferences(ontrack, {branchViewVsGroups: false})
    await page.setViewportSize({width: 1600, height: 900})
    await login(page, ontrack)

    // The conditions take their time, as on a busy instance
    await page.route('**/api/protected/graphql', async (route) => {
        if (route.request().postDataJSON()?.query?.includes('AutoPromotionConditions(')) {
            await new Promise(resolve => setTimeout(resolve, 400))
        }
        return route.continue()
    })

    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo({withBuilds: true})
    await page.waitForLoadState('networkidle')

    // The first build created is the lowest row
    const medal = page.locator(`.ant-table-row[data-row-key]`).last().locator(`.promotion-run-pl-${gold.id}`)
    await expect(medal).toBeVisible()
    await page.evaluate(samplePopover)
    await medal.hover()
    await expect(page.getByTestId(/^promotion-run-auto-promotion-conditions-/)).toBeVisible()
    await page.waitForLoadState('networkidle')
    await page.waitForTimeout(500)

    const samples = await page.evaluate(() => window.__otPopover)
    const distinct = [...new Set(samples)]
    expect(distinct, `The popover moved or grew: ${distinct.join(' then ')}`).toHaveLength(1)
})

test('the popover of a promotion medal left before its content arrives does not open', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const validationStamp = await branch.createValidationStamp()
    const gold = await branch.createPromotionLevel('GOLD')
    await gold.setAutoPromotionProperty({validationStamps: [validationStamp]})
    const build = await branch.createBuild()
    await build.validate(validationStamp, {status: 'PASSED'})
    await build.promote(gold)

    await login(page, ontrack)
    let answered
    const conditionsAnswered = new Promise(resolve => answered = resolve)
    await page.route('**/api/protected/graphql', async (route) => {
        if (route.request().postDataJSON()?.query?.includes('AutoPromotionConditions(')) {
            await new Promise(resolve => setTimeout(resolve, 1000))
            await route.continue()
            answered()
            return
        }
        return route.continue()
    })

    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo({withBuilds: true})
    const medal = page.locator(`.promotion-run-pl-${gold.id}`)
    await medal.hover()
    // Left while the conditions are on their way
    await page.waitForTimeout(300)
    await page.mouse.move(0, 0)
    await conditionsAnswered
    await page.waitForTimeout(500)

    await expect(page.getByTestId(/^promotion-run-popover-/)).not.toBeVisible()
})
