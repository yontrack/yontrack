import {expect} from "@playwright/test";

/**
 * The findings page of a build, `/extension/findings/build/{id}`, its filter in the query of the
 * URL.
 */
export class BuildFindingsPage {

    constructor(page, build) {
        this.page = page
        this.build = build
    }

    async goTo({query = ''} = {}) {
        const suffix = query ? `?${query}` : ''
        await this.page.goto(
            `${this.build.ontrack.connection.ui}/extension/findings/build/${this.build.id}${suffix}`
        )
        await this.expectOnPage()
    }

    async expectOnPage() {
        await expect(this.page.getByText(`Findings of build ${this.build.name}`, {exact: true}).first()).toBeVisible()
        await expect(this.table()).toBeVisible()
    }

    table() {
        return this.page.getByTestId('build-findings')
    }

    /**
     * Row of a finding, by its external ID.
     */
    row(externalId) {
        return this.table().locator('tbody tr.ant-table-row', {has: this.page.getByRole('link', {name: externalId, exact: true})})
    }

    /**
     * Checks the external IDs listed by the table, in their order.
     */
    async expectFindings(externalIds) {
        const table = this.table()
        await expect(table.locator('tbody tr.ant-table-row')).toHaveCount(externalIds.length)
        await expect(table.locator('tbody tr.ant-table-row a code')).toHaveText(externalIds)
    }

    /**
     * Chooses a value in one of the selects of the filter.
     */
    async filter(field, label) {
        await this.page.getByTestId(`findings-filter-${field}`).click()
        await this.page.locator('.ant-select-dropdown:visible')
            .getByTitle(label, {exact: true})
            .click()
    }

    /**
     * The *New only* box of the filter.
     */
    newOnly() {
        return this.page.getByRole('checkbox', {name: 'New only'})
    }
}
