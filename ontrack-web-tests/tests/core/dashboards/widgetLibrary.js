import {expect} from "@playwright/test";
import {selectUserMenuItem} from "../userMenu";

/**
 * The widget library page: the published widget definitions the user sees, and their own drafts.
 */
export class WidgetLibraryPage {

    constructor(page, ontrack) {
        this.page = page
        this.ontrack = ontrack
    }

    async goTo() {
        await this.page.goto(`${this.ontrack.connection.ui}/core/dashboards/widget-library`)
        await this.checkLoaded()
    }

    async goToThroughUserMenu() {
        await selectUserMenuItem(this.page, "User information", "Widget library")
        await this.checkLoaded()
    }

    async checkLoaded() {
        await expect(this.page.getByRole("heading", {name: "Widget definitions", exact: true})).toBeVisible()
        await expect(this.page.getByRole("heading", {name: "My drafts", exact: true})).toBeVisible()
    }

    /**
     * The table of the published definitions.
     */
    definitions() {
        return this.page.getByTestId("widget-library-definitions")
    }

    /**
     * The table of the drafts of the user.
     */
    drafts() {
        return this.page.getByTestId("widget-library-drafts")
    }

    /**
     * The row of a published definition, by its ID.
     */
    definitionRow(id) {
        return this.definitions().locator(`tr[data-row-key="${id}"]`)
    }

    /**
     * The row of a draft, by its ID.
     */
    draftRow(id) {
        return this.drafts().locator(`tr[data-row-key="${id}"]`)
    }

    shareButton(id) {
        return this.page.getByTestId(`widget-definition-share-${id}`)
    }

    deleteButton(id) {
        return this.page.getByTestId(`widget-definition-delete-${id}`)
    }

    /**
     * The confirmation or the refusal which is on top of the page.
     */
    dialog() {
        return this.page.getByRole("dialog")
    }

    /**
     * Asks to delete a definition or a draft and confirms it.
     */
    async delete(id) {
        await this.deleteButton(id).click()
        await this.dialog().getByRole("button", {name: "Delete", exact: true}).click()
    }
}
