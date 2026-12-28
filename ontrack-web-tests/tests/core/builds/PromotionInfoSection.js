import {expect} from "@playwright/test";
import {PromotionRunDialog} from "../promotionRuns/PromotionRunDialog";
import {confirmBox} from "../../support/confirm";

/**
 * The *Promotions* section of the build page (#2307): one row per promotion level of the branch,
 * granted or not, in the branch's order.
 *
 * A granted row shows the latest run of its level, and carries the `promotion-run-pl-<id>` class;
 * the earlier runs of a level promoted several times are listed in the popover of the row.
 */
export class PromotionInfoSection {

    constructor(page, section, build) {
        this.page = page
        this.section = section
        this.build = build
    }

    /**
     * Every row of the section, in their order.
     */
    rows() {
        return this.section.getByTestId(/^build-promotion-row-/)
    }

    row(promotionLevel) {
        return this.section.getByTestId(`build-promotion-row-${promotionLevel.id}`)
    }

    /**
     * The status tag of a row: `Granted`, a not-granted state (`Failed`, `Missing`...) or `Not granted`.
     */
    status(promotionLevel) {
        return this.section.getByTestId(`build-promotion-status-${promotionLevel.id}`)
    }

    /**
     * The short fact of a row: the date and actor of a granted level, a summary of what a level not
     * granted lacks.
     */
    fact(promotionLevel) {
        return this.section.getByTestId(`build-promotion-fact-${promotionLevel.id}`)
    }

    /**
     * The name of a row, which is the link to the promotion level page.
     */
    name(promotionLevel) {
        return this.section.getByTestId(`build-promotion-name-${promotionLevel.id}`)
    }

    /**
     * Checks the rows of the section, in order, each with its status label.
     *
     * @param expected List of `{promotionLevel, status}`
     */
    async checkRows(expected) {
        const rows = this.rows()
        await expect(rows).toHaveCount(expected.length)
        for (let i = 0; i < expected.length; i++) {
            const {promotionLevel, status} = expected[i]
            await expect(rows.nth(i)).toHaveAttribute('data-testid', `build-promotion-row-${promotionLevel.id}`)
            await expect(this.status(promotionLevel)).toHaveText(status)
        }
    }

    async promote(pl, fieldValues = {}) {
        const promoteButton = this.section.getByTestId(`build-promote-${this.build.id}-${pl.id}`)
        await expect(promoteButton).toBeVisible()
        await promoteButton.click()
        const dialog = new PromotionRunDialog(this.page)
        await dialog.createPromotionRun(fieldValues)
    }

    async repromote(run) {
        const runLink = this.section.getByTestId(`build-promote-${this.build.id}-${run.promotionLevel.id}`)
        await expect(runLink).toBeVisible()
        await runLink.click()
        const dialog = new PromotionRunDialog(this.page)
        await dialog.createPromotionRun()
    }

    /**
     * Checks how many times the build has been promoted to a level.
     *
     * The section shows one row per level (#2307): a level is granted when its row is, and a level
     * promoted several times says so in the fact of its row.
     */
    async checkPromotionRunCount(promotionLevel, expectedCount) {
        const granted = this.section.locator(`.promotion-run-pl-${promotionLevel.id}`)
        if (expectedCount === 0) {
            await expect(granted).toHaveCount(0)
            // The row stays, not granted: no level is ever hidden
            await expect(this.status(promotionLevel)).toBeVisible()
            await expect(this.status(promotionLevel)).not.toHaveText('Granted')
        } else {
            await expect(granted).toHaveCount(1)
            await expect(this.status(promotionLevel)).toHaveText('Granted')
            const runs = this.fact(promotionLevel).locator('.ot-build-promotion-fact-runs')
            if (expectedCount === 1) {
                await expect(runs).toHaveCount(0)
            } else {
                await expect(runs).toContainText(`${expectedCount} promotions`)
            }
        }
    }

    /**
     * Deletes a promotion run: from its row for the latest run of its level, from the popover of
     * the row for an earlier one (`earlier: true`).
     */
    async deletePromotionRun(run, {earlier = false} = {}) {
        let deleteButton
        if (earlier) {
            await this.hoverPromotionRun(run.promotionLevel)
            const item = this.page.getByTestId(`build-promotion-earlier-run-${run.id}`)
            await expect(item).toBeVisible()
            deleteButton = item.getByTestId(`build-promotion-delete-${run.id}`)
        } else {
            deleteButton = this.section.getByTestId(`build-promotion-delete-${run.id}`)
        }
        await expect(deleteButton).toBeVisible()
        await deleteButton.click()
        await confirmBox(this.page, "Deleting a promotion", {okText: "Confirm deletion"})
    }

    /**
     * Hovers the medal of a granted level, which opens the popover of its latest run.
     */
    async hoverPromotionRun(promotionLevel) {
        const trigger = this.section.getByTestId(`build-promotion-run-trigger-${promotionLevel.id}`).first()
        await expect(trigger).toBeVisible()
        await trigger.hover()
    }

    /**
     * The popover of a promotion run, in the page: antd renders it in a portal.
     */
    promotionRunPopover(run) {
        return this.page.getByTestId(`build-promotion-run-popover-${run.id}`)
    }

    /**
     * Hovers the medal of a level not granted, and returns its popover - the one of the branch
     * builds view, with the conditions of the level.
     */
    async hoverPromotionLevel(promotionLevel) {
        const trigger = this.section.getByTestId(`build-promotion-level-trigger-${promotionLevel.id}`)
        await expect(trigger).toBeVisible()
        await trigger.hover()
        return this.promotionLevelPopover(promotionLevel)
    }

    /**
     * The popover of a level not granted, in the page.
     */
    promotionLevelPopover(promotionLevel) {
        return this.page.getByTestId(`build-promotion-level-popover-${promotionLevel.id}`)
    }

}
