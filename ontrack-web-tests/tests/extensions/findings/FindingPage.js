import {expect} from "@playwright/test";
import {BuildFilterDialog} from "../../core/branches/BuildFilterDialog";

/**
 * The page of one security finding, `/extension/findings/finding/{id}`.
 */
export class FindingPage {

    constructor(page, ontrack) {
        this.page = page
        this.ontrack = ontrack
    }

    async goTo(id) {
        await this.page.goto(`${this.ontrack.connection.ui}/extension/findings/finding/${id}`)
    }

    async expectOnPage(externalId) {
        await expect(this.page).toHaveURL(/\/extension\/findings\/finding\/\d+$/)
        await expect(this.summary()).toBeVisible()
        await expect(this.summary().getByText(externalId, {exact: true})).toBeVisible()
    }

    summary() {
        return this.page.getByTestId('finding-summary')
    }

    exposure(branch, validationStamp) {
        return this.page.getByTestId(`finding-exposure-${branch}-${validationStamp}`)
    }

    exposureRows() {
        return this.page.getByTestId('finding-exposure').locator('tbody tr.ant-table-row')
    }

    exposureRow(branch, validationStamp) {
        return this.exposureRows().filter({has: this.exposure(branch, validationStamp)})
    }

    observations() {
        return this.page.getByTestId('finding-observation')
    }

    timeline() {
        return this.page.getByTestId('finding-exposure-timeline')
    }

    timelineLane(branch, validationStamp) {
        return this.page.getByTestId(`finding-exposure-lane-${branch}-${validationStamp}`)
    }

    /**
     * The timeline from top to bottom: `branch/stamp` per lane, and `---` for the line heading the
     * branches outside the branch model.
     */
    async timelineOrder() {
        return this.timeline()
            .locator('[data-testid^="finding-exposure-lane-"]:not([data-testid="finding-exposure-lane-name"]), [data-testid="finding-exposure-timeline-not-counting"]')
            .evaluateAll(elements => elements.map(element => {
                const testId = element.getAttribute('data-testid')
                return testId === 'finding-exposure-timeline-not-counting' ? '---' : testId.substring('finding-exposure-lane-'.length)
            }))
    }

    /**
     * The exposure table from top to bottom: the text of the first cell of each row — the branch,
     * or the heading of the branches outside the branch model.
     */
    async exposureTableOrder() {
        return this.page.getByTestId('finding-exposure').locator('tbody tr.ant-table-row')
            .evaluateAll(rows => rows.map(row => row.querySelector('td').textContent.trim()))
    }

    timelineNotCounting() {
        return this.page.getByTestId('finding-exposure-timeline-not-counting')
    }

    exposureNotCounting() {
        return this.page.getByTestId('finding-exposure-not-counting')
    }

    /**
     * Bounding boxes of the parts of a lane of the timeline: the lane itself, its name, its track
     * and the labels of its periods.
     */
    async timelineLaneBoxes(branch, validationStamp) {
        const lane = this.timelineLane(branch, validationStamp)
        const labels = lane.getByTestId('finding-exposure-label')
        return {
            lane: await lane.boundingBox(),
            name: await lane.getByTestId('finding-exposure-lane-name').boundingBox(),
            track: await lane.getByTestId('finding-exposure-track').boundingBox(),
            labels: await Promise.all((await labels.all()).map(label => label.boundingBox())),
            // Whether the name of the branch is cut, on its one line, rather than wrapped
            nameCut: await lane.getByTestId('finding-exposure-lane-name').locator('div').first()
                .evaluate(element => element.scrollWidth > element.clientWidth),
        }
    }

    boundaryFilter() {
        return this.page.getByTestId('finding-boundary-filter')
    }

    /**
     * Opens the picker of the build filter, and asks for a new filter on a promotion level.
     */
    async chooseBoundaryFilterOnPromotion(promotion) {
        await this.boundaryFilter().click()
        await this.page.getByRole('menuitem', {name: 'New filter'}).click()
        const dialog = new BuildFilterDialog(this.page)
        await dialog.waitFor()
        await dialog.selectTab('Promotion')
        await dialog.selectPromotionLevel(promotion)
        await dialog.ok()
        await expect(this.boundaryFilter()).toContainText(`With promotion ${promotion}`)
    }

    /**
     * Link to the remediation time of the project on its scorecard, in the header of the exposure
     */
    scorecardRemediationLink() {
        return this.page.getByTestId('finding-scorecard-remediation-link')
    }

    historyEntry(type) {
        return this.page.getByTestId(`finding-history-${type}`)
    }

    historyGroups() {
        return this.page.getByTestId('finding-history-group')
    }
}

/**
 * The page of a validation run, `/validationRun/{id}`, and the findings of a security scan on it.
 */
export class ValidationRunFindingsPage {

    constructor(page, ontrack) {
        this.page = page
        this.ontrack = ontrack
    }

    async goTo(id) {
        await this.page.goto(`${this.ontrack.connection.ui}/validationRun/${id}`)
        await expect(this.page.getByTestId('table-run-statuses')).toBeVisible()
    }

    section() {
        return this.page.getByTestId('table-run-findings')
    }

    rows() {
        return this.page.getByTestId('validation-run-findings').locator('tbody tr.ant-table-row')
    }
}
