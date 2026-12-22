const {expect} = require("@playwright/test");
const {ValidationRunQuickTransition} = require("../validationRuns/ValidationRunQuickTransition");
const {SCMChangeLogPage} = require("../../extensions/scm/scm");
const {PromotionsPage} = require("../promotionLevels/PromotionsPage");
const {confirmBox} = require("../../support/confirm");
const {BranchLinksPage} = require("./BranchLinksPage");
const {BuildFilterDialog} = require("./BuildFilterDialog");
const {AutoVersioningConfigPage} = require("../../extensions/auto-versioning/AutoVersioningConfigPage");

class BranchPage {
    constructor(page, branch) {
        this.page = page;
        this.branch = branch;
        this.changeLogButton = this.page.getByRole('button', {name: 'Change log', exact: true})
    }

    /**
     * @param withBuilds Waits for the builds to have arrived. An opt-in, because a branch may
     *   legitimately have none, and the page offers no signal for "loaded, and empty": the title
     *   comes before the table, and the table shows its "No data" placeholder while it is loading.
     */
    async checkOnPage({withBuilds = false} = {}) {
        // Scoped to the page header on purpose: after a client-side navigation, Next mirrors the
        // document title — which carries the branch name — into its route announcer, so looking for
        // the name anywhere on the page matches twice
        await expect(this.page.getByTestId('branch-title')).toContainText(this.branch.name)
        if (withBuilds) {
            // Only a populated row carries `data-row-key`, the placeholder does not
            await expect(this.page.locator('.ant-table-row[data-row-key]').first()).toBeVisible()
        }
    }

    async goTo({view, withBuilds} = {}) {
        const query = view === undefined ? '' : `?view=${encodeURIComponent(view)}`
        await this.page.goto(`${this.branch.ontrack.connection.ui}/branch/${this.branch.id}${query}`)
        await this.checkOnPage({withBuilds})
    }

    contentViewMenuButton() {
        return this.page.getByRole('button', {name: 'View', exact: true})
    }

    // The menu of the content views is rendered in a portal, and only while the dropdown is open
    contentViewMenu() {
        return this.page.getByTestId('branch-content-views')
    }

    contentViewMenuItem(name) {
        return this.contentViewMenu().getByRole('menuitem', {name, exact: true})
    }

    async openContentViewMenu() {
        const button = this.contentViewMenuButton()
        await expect(button).toBeVisible()
        await button.click()
        await expect(this.contentViewMenu()).toBeVisible()
    }

    async closeContentViewMenu() {
        await this.page.keyboard.press('Escape')
        await expect(this.contentViewMenu()).toBeHidden()
    }

    async checkContentViews(names) {
        await this.openContentViewMenu()
        for (const name of names) {
            await expect(this.contentViewMenuItem(name)).toBeVisible()
        }
        await this.closeContentViewMenu()
    }

    async checkContentViewSelected(name) {
        await this.openContentViewMenu()
        const item = this.contentViewMenuItem(name)
        await expect(item).toBeVisible()
        await expect(item).toHaveClass(/ant-dropdown-menu-item-selected/)
        await this.closeContentViewMenu()
    }

    async selectContentView(name) {
        await this.openContentViewMenu()
        const item = this.contentViewMenuItem(name)
        await expect(item).toBeVisible()
        await item.click()
        await this.checkOnPage()
    }

    async checkChangeLogButtonPresent({disabled}) {
        await expect(this.changeLogButton).toBeVisible()
        if (disabled) {
            await expect(this.changeLogButton).toBeDisabled()
        } else {
            await expect(this.changeLogButton).toBeEnabled()
        }
    }

    async selectBuild({id}) {
        await this.page.locator(`#range-${id}`).click()
    }

    buildRow({id}) {
        return this.page.getByTestId(`branch-build-row-${id}`)
    }

    /**
     * Clicks the empty space of a build row (#2282): the filler cell at its end, which holds nothing
     */
    async clickBuildRow({id}) {
        await this.buildRow({id}).locator('td').last().click()
    }

    async checkBuildSelected({id}, selected = true) {
        const row = this.buildRow({id})
        if (selected) {
            await expect(row).toHaveClass(/ot-branch-build-row-selected/)
            await expect(this.page.locator(`#range-${id}`)).not.toHaveClass(/ot-hover-transparent-10/)
        } else {
            await expect(row).not.toHaveClass(/ot-branch-build-row-selected/)
            await expect(this.page.locator(`#range-${id}`)).toHaveClass(/ot-hover-transparent-10/)
        }
    }

    async goToChangeLog() {
        await this.changeLogButton.click()
        const changeLogPage = new SCMChangeLogPage(this.page)
        await changeLogPage.checkDisplayed()
        return changeLogPage
    }

    validationRunCell(run) {
        const {build, validationStamp} = run
        return this.page.getByTestId(`${build.id}-${validationStamp.id}`)
    }

    /**
     * Clicks the status of the run in the builds grid, which opens its quick-transition popover.
     */
    async validationRunQuickTransition(run) {
        const cell = this.validationRunCell(run)
        await expect(cell).toBeVisible()
        await cell.click()
        const popover = new ValidationRunQuickTransition(this.page, run)
        await popover.waitFor()
        return popover
    }

    /**
     * The element of a validation cell which takes the focus: it opens the quick transition on a
     * click, and the hover card on focus.
     */
    validationRunCellTrigger(run) {
        const name = run.validationStamp.name.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
        return this.page.getByRole('button', {name: new RegExp(`^${name} — `)})
    }

    validationRunCellCard(run) {
        return this.page.getByTestId(`validation-run-cell-card-${run.id}`)
    }

    /**
     * Retrying the hover, as for the not-granted medals: the rows can move under the mouse just
     * after the page is loaded.
     */
    async hoverValidationRunCell(run) {
        const cell = this.validationRunCell(run)
        const card = this.validationRunCellCard(run)
        await expect(async () => {
            await this.page.mouse.move(0, 0)
            await cell.hover()
            await expect(card).toBeVisible({timeout: 1000})
        }).toPass()
        return card
    }

    async validationRunHistory(run) {
        const popover = await this.validationRunQuickTransition(run)
        return await popover.history()
    }

    async newStandardBuildFilter() {
        await this.page.getByRole('button', {name: "Build filter"}).click()
        await this.page.getByText("Standard filter...").click()
        const dialog = new BuildFilterDialog(this.page)
        await dialog.waitFor()
        return dialog
    }

    async checkBuildPresent(buildName) {
        await expect(this.page.getByRole('link', {name: buildName, exact: true})).toBeVisible()
    }

    async checkBuildNotPresent(buildName) {
        await expect(this.page.getByRole('link', {name: buildName, exact: true})).not.toBeVisible()
    }

    async checkBuildLabel(label) {
        await expect(this.page.getByText(label, {exact: true})).toBeVisible()
    }

    async checkNoDisabledBanner() {
        await expect(this.getDisabledBanner()).not.toBeVisible()
    }

    async checkDisabledBanner() {
        await expect(this.getDisabledBanner()).toBeVisible()
    }

    async disableBranch() {
        await this.page.getByRole('button', {name: "Disable branch"}).click()
    }

    async enableBranch() {
        await this.page.getByRole('button', {name: "Enable branch"}).click()
    }

    getDisabledBanner() {
        return this.page.getByTestId("banner-disabled")
    }

    async navigateToPromotions() {
        const promotionsButton = this.page.getByRole('button', {name: "Promotions", exact: true})
        await expect(promotionsButton).toBeVisible()
        await promotionsButton.click()
        const promotionsPage = new PromotionsPage(this.page, this.branch)
        await promotionsPage.checkOnPage()
        return promotionsPage
    }

    async hoverPromotionRun(promotionLevel) {
        const trigger = this.page.locator(`.promotion-run-pl-${promotionLevel.id}`).first()
        await expect(trigger).toBeVisible()
        await trigger.hover()
    }

    notGrantedMedal(build, promotionLevel) {
        return this.page.getByTestId(`branch-promotion-level-trigger-${build.id}-${promotionLevel.id}`)
    }

    allNotGrantedMedals() {
        return this.page.getByTestId(/^branch-promotion-level-trigger-/)
    }

    notGrantedPopover(build, promotionLevel) {
        return this.page.getByTestId(`branch-promotion-level-popover-${build.id}-${promotionLevel.id}`)
    }

    /**
     * Retrying the hover: a banner appearing just after the page is loaded moves the rows, and a medal
     * can move away from under the mouse before its popover opens.
     */
    async hoverNotGrantedMedal(build, promotionLevel) {
        const medal = this.notGrantedMedal(build, promotionLevel)
        const popover = this.notGrantedPopover(build, promotionLevel)
        await expect(async () => {
            await medal.hover()
            await expect(popover).toBeVisible({timeout: 1000})
        }).toPass()
        return popover
    }

    async deleteBranch() {
        const button = this.page.getByRole('button', {name: 'Delete branch'})
        await expect(button).toBeVisible()
        await button.click()
        await confirmBox(this.page, "Delete branch", {okText: "Delete"})
    }

    async displayBranchLinks() {
        const button = this.page.getByRole('button', {name: 'Links', exact: true})
        await expect(button).toBeVisible()
        await button.click()
        const branchLinksPage = new BranchLinksPage(this.page, this.branch.ontrack, this.branch)
        await branchLinksPage.expectOnPage()
        return branchLinksPage
    }

    async navigateToAutoVersioningConfig() {
        const button = this.page.getByTestId('branch-info')
        await expect(button).toBeVisible()
        await button.click()

        const avInfoSection = this.page.getByTestId('av.config.AutoVersioningConfigInformationExtension')
        await expect(avInfoSection.getByText("Auto-versioning")).toBeVisible()
        const avConfigLink = avInfoSection.getByRole('link', {name: 'Configuration'})
        await expect(avConfigLink).toBeVisible()
        await avConfigLink.click()

        const avConfigPage = new AutoVersioningConfigPage(this.page, this.branch.ontrack)
        await avConfigPage.expectOnPage()
        return avConfigPage
    }
}


module.exports = {BranchPage}
