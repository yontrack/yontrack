import {BuildLinksPage} from "./buildLinks";
import {PromotionInfoSection} from "./PromotionInfoSection";
import {confirmBox} from "../../support/confirm";
import {BuildLinksSection} from "./BuildLinksSection";
import {PropertiesSection} from "../properties/PropertiesSection";
import {ValidationRunQuickTransition} from "../validationRuns/ValidationRunQuickTransition";

const {expect} = require("@playwright/test");

export class BuildPage {

    constructor(page, build) {
        this.page = page
        this.build = build
    }

    async goTo() {
        await this.page.goto(`${this.build.ontrack.connection.ui}/build/${this.build.id}`)
        await this.checkOnBuildPage()
    }

    /**
     * The gate almost every build-page spec goes through.
     *
     * Each section is asserted through its own `data-testid`, not by a bare `getByText`: an
     * unscoped string locator matches by SUBSTRING over the whole page, so it asserts "this word is
     * somewhere in the DOM" rather than "this section is on screen". A branch page carries both a
     * "Promotions" command link and, in the pipeline view, an `inspector-promotions` panel, which
     * made the old locator resolve to two elements and fail in strict mode (issue #1692).
     *
     * The failure was not the transient overlap it looked like. `expect` RETRIES past a strict-mode
     * violation, so a branch page still in the tree while the build page loads heals itself - that
     * was reproduced here by holding back the build page's chunk, and the assertion still passed.
     * Both matches surviving the full 30s means the browser never left the branch page at all, and
     * the unscoped locator reported that as an ambiguity instead of as "the build page is not
     * here". Scoping does not paper over the navigation; it makes the failure say the true thing.
     *
     * Asserting the title INSIDE the section also waits out that section's own "Loading..." head,
     * so a pass means the section is there and loaded.
     */
    async checkOnBuildPage() {
        await this.checkSection('promotions', "Promotions")
        await this.checkSection('build-links', "Build links")
        await this.checkSubBlock('links-using', "Dependencies")
        await this.checkSubBlock('links-usedby', "Consumers")
        await this.checkSection('validations', "Validations")
        await this.assertName(this.build.name)
    }

    /**
     * One of the build page's sections (#2307), addressed by the `id` its `BuildSection` publishes
     * as a `data-testid`, and carrying `title` in its head.
     *
     * Exact: the count and the content of a section can say its title again, in other words.
     */
    async checkSection(id, title) {
        await expect(this.page.getByTestId(id).getByText(title, {exact: true})).toBeVisible()
    }

    /**
     * A block inside a section - *Dependencies*, *Consumers* - whose heading also holds its count and
     * a short description: matched by its heading rather than by an exact text.
     */
    async checkSubBlock(id, title) {
        await expect(this.page.getByTestId(id).getByRole('heading', {name: title})).toBeVisible()
    }

    /**
     * The command bar of the page header. Since #2307 it only holds *Details*, *Tools*, *Edit*,
     * *Delete* and *Close*: the navigation moved to the side panel.
     */
    commandBar() {
        return this.page.getByTestId('main-page-bar')
    }

    /**
     * The navigation of the side panel (#2307): previous / next builds, change log, links graph,
     * audit trail.
     */
    sideNavigation() {
        return this.page.getByTestId('build-nav')
    }

    /**
     * The metadata of the build, in the side panel (#2307).
     */
    sideMetadata() {
        return this.page.getByTestId('build-metadata')
    }

    /**
     * The "Links graph" link of the side panel navigation.
     */
    linksGraphLink() {
        return this.page.getByTestId('build-nav-links')
    }

    /**
     * The "Audit trail" link of the side panel navigation, only there when the user may see it.
     */
    auditTrailLink() {
        return this.page.getByTestId('build-audit-trail-command')
    }

    async goToLinks() {
        const link = this.linksGraphLink()
        await expect(link).toBeVisible()
        await link.click()
        return new BuildLinksPage(this.page)
    }

    /**
     * The "Details" command of the header, opening the properties & information drawer.
     */
    detailsCommand() {
        return this.page.getByTestId('build-info')
    }

    /**
     * The dot on the "Details" command, telling that the build carries properties or information.
     */
    detailsDot() {
        return this.page.getByTestId('build-info-dot')
    }

    /**
     * Opens the details drawer and returns its properties section.
     */
    async openDetails() {
        const button = this.detailsCommand()
        await expect(button).toBeVisible()
        await button.click()
        await expect(this.page.getByText('Build details')).toBeVisible()
        return new PropertiesSection(this.page)
    }

    /**
     * The Validations section.
     */
    validationsSection() {
        return this.page.getByTestId('validations')
    }

    /**
     * The status of the run in the Validations section, in either view - grouped (default) or table.
     *
     * In the grouped view, the run must be in an open group: the PASSED group starts collapsed, see
     * `toggleValidationGroup`.
     */
    validationRunStatus(run) {
        return this.validationsSection().getByTestId(`validation-run-table-status-${run.id}`)
    }

    /**
     * Clicks the status of the run in the Validations section, which opens its quick-transition popover.
     */
    async validationRunQuickTransition(run) {
        const status = this.validationRunStatus(run)
        await expect(status).toBeVisible()
        await status.click()
        const popover = new ValidationRunQuickTransition(this.page, run)
        await popover.waitFor()
        return popover
    }

    /**
     * Switches the Validations section to one of its views: `By status`, `By stamp` or `Table`.
     */
    async switchValidationsView(label) {
        const view = this.page.getByTestId('build-validations-view')
        await expect(view).toBeVisible()
        await view.getByText(label, {exact: true}).click()
        if (label === 'Table') {
            await expect(this.validationsSection().getByTestId('build-validations-table')).toBeVisible()
        } else {
            await expect(this.validationsSection().getByTestId('build-validations-table')).toHaveCount(0)
        }
    }

    /**
     * A status quick filter of the Validations section: a status ID (`FAILED`, `PASSED`...),
     * `NOT_RUN`, or `all`.
     */
    validationStatusFilter(key) {
        return this.validationsSection().getByTestId(`build-validations-filter-${key}`)
    }

    /**
     * The group of a status in the grouped view of the Validations section: a status ID or `NOT_RUN`.
     */
    validationGroup(key) {
        return this.validationsSection().getByTestId(`build-validations-group-${key}`)
    }

    /**
     * The row of a validation stamp in the by stamp view of the Validations section.
     */
    validationStampRow(validationStamp) {
        return this.validationsSection().getByTestId(`build-validation-stamp-${validationStamp.id}`)
    }

    /**
     * The strip of the last runs of a validation stamp in the by stamp view.
     */
    validationStampStrip(validationStamp) {
        return this.validationsSection().getByTestId(`build-validation-stamp-${validationStamp.id}-strip`)
    }

    /**
     * Opens or closes the history of a validation stamp in the by stamp view.
     */
    async toggleValidationStamp(validationStamp) {
        const toggle = this.validationsSection().getByTestId(`build-validation-stamp-${validationStamp.id}-toggle`)
        await expect(toggle).toBeVisible()
        await toggle.click()
        await expect(toggle).toHaveAttribute('aria-expanded', 'true')
    }

    /**
     * Opens or closes the group of a status in the grouped view.
     */
    async toggleValidationGroup(key) {
        const toggle = this.validationsSection().getByTestId(`build-validations-group-${key}-toggle`)
        await expect(toggle).toBeVisible()
        await toggle.click()
    }

    /**
     * Hovers the link decoration of the build, in the page header, and returns the popover
     * listing its links, once loaded.
     */
    async hoverLinkDecoration() {
        const tag = this.page.getByTestId(`build-link-decoration-${this.build.id}`).first()
        await expect(tag).toBeVisible()
        await tag.hover()
        const popover = this.page.getByTestId(`build-link-decoration-popover-${this.build.id}`)
        await expect(popover).toBeVisible()
        await expect(popover).toHaveAttribute('data-loaded', 'true')
        return popover
    }

    async getPromotionInfoSection() {
        const section = this.page.getByTestId('promotions')
        await expect(section).toBeVisible()
        return new PromotionInfoSection(this.page, section, this.build)
    }

    async deleteBuild() {
        const button = this.page.getByRole('button', {name: 'Delete build'})
        await expect(button).toBeVisible()
        await button.click()
        await confirmBox(this.page, "Delete build", {okText: "Delete"})
    }

    async update({name, description}) {
        const button = this.page.getByRole('button', {name: 'Edit'})
        await expect(button).toBeVisible()
        await button.click()

        const buildNameField = this.page.getByPlaceholder('Build name');
        await expect(buildNameField).toBeVisible()
        await buildNameField.fill(name)
        if (description) await this.page.getByPlaceholder('Build description').fill(description)
        await this.page.getByRole('button', {name: 'OK'}).click()
    }

    async assertName(name) {
        await expect(this.page.getByText(name).nth(0)).toBeVisible()
    }

    async assertDescription(description) {
        await expect(this.page.getByText(description)).toBeVisible()
    }

    /**
     * The link to the previous build, in the side panel navigation (#2307).
     */
    previousBuildLink() {
        return this.page.getByTestId('build-nav-previous')
    }

    /**
     * The link to the next build, in the side panel navigation (#2307).
     */
    nextBuildLink() {
        return this.page.getByTestId('build-nav-next')
    }

    async expectPreviousBuild({visible = true}) {
        await expect(this.previousBuildLink()).toBeVisible({visible})
    }

    async expectNextBuild({visible = true}) {
        await expect(this.nextBuildLink()).toBeVisible({visible})
    }

    /**
     * The "Change log" link of the side panel navigation, to the change log since the previous build
     * of the branch (#2106).
     */
    changeLogCommand() {
        return this.page.getByTestId('build-nav-change-log')
    }

    async nextBuild() {
        await this.nextBuildLink().click()
    }

    async previousBuild() {
        await this.previousBuildLink().click()
    }

    async getDependencyLinks() {
        const dependencyLinks =  this.page.getByTestId('links-using')
        await expect(dependencyLinks).toBeVisible()
        return new BuildLinksSection(this.page, this.build, dependencyLinks)
    }

    async getConsumerLinks() {
        const consumerLinks =  this.page.getByTestId('links-usedby')
        await expect(consumerLinks).toBeVisible()
        return new BuildLinksSection(this.page, this.build, consumerLinks)
    }

}