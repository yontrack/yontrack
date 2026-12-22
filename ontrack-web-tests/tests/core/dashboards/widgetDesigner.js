import {expect} from "@playwright/test";

/**
 * The widget designer page: the editor of the draft of a widget definition, and its preview.
 */
export class WidgetDesignerPage {

    constructor(page, ontrack) {
        this.page = page
        this.ontrack = ontrack
    }

    /**
     * Opens the designer on a draft, or on a published definition whose draft it opens.
     */
    async goTo(id) {
        await this.page.goto(`${this.ontrack.connection.ui}/core/dashboards/widget-designer/${id}`)
        await this.checkLoaded()
    }

    /**
     * The designer shows a draft, and the page has the address of that draft.
     *
     * @return The ID of the draft
     */
    async checkLoaded() {
        await expect(this.page.getByTestId("widget-designer")).toBeVisible()
        await expect(this.page).toHaveURL(/\/core\/dashboards\/widget-designer\/[0-9a-f-]{36}(\?.*)?$/)
        return this.draftId()
    }

    draftId() {
        return new URL(this.page.url()).pathname.split('/').pop()
    }

    name() {
        return this.page.getByTestId("widget-designer-name")
    }

    description() {
        return this.page.getByTestId("widget-designer-description")
    }

    scope() {
        return this.page.getByTestId("widget-designer-scope")
    }

    publishButton() {
        return this.page.getByTestId("widget-designer-publish")
    }

    saveStatus() {
        return this.page.getByTestId("widget-designer-save-status")
    }

    /**
     * Every change was saved to the draft, and checked.
     */
    async checkSaved() {
        await expect(this.saveStatus()).toHaveText("Draft saved")
    }

    /**
     * The tab of the editor: `query`, `variables`, `blocks` or `view`.
     */
    tab(key) {
        return this.page.getByTestId(`widget-designer-tab-${key}`)
    }

    /**
     * The problems shown against an area: `header`, `query`, `variables` or `view`.
     */
    problems(area) {
        return this.page.getByTestId(`widget-designer-problems-${area}`)
    }

    /**
     * The text editor of a tab: `query` or `view`.
     */
    editor(name) {
        return this.page.getByTestId(`widget-designer-${name}-editor`)
    }

    /**
     * Replaces the whole text of an editor, the way a user selecting everything and pasting does.
     */
    async setText(name, text) {
        await this.tab(name).click()
        const editor = this.editor(name)
        await editor.locator('.ace_content').click()
        await this.page.keyboard.press('ControlOrMeta+A')
        await this.page.keyboard.press('Delete')
        await this.page.keyboard.insertText(text)
    }

    async setQuery(query) {
        await this.setText("query", query)
    }

    async setView(view) {
        await this.setText("view", JSON.stringify(view, null, 2))
    }

    /**
     * Declares a text variable.
     */
    async addTextVariable({name, label}) {
        await this.tab("variables").click()
        const index = await this.page.locator('[data-testid^="widget-designer-variable-"][data-testid$="-name"]').count()
        await this.page.getByTestId("widget-designer-variable-add").click()
        await this.page.getByTestId(`widget-designer-variable-${index}-name`).fill(name)
        await this.page.getByTestId(`widget-designer-variable-${index}-label`).fill(label)
    }

    /**
     * A node of the outline of the Blocks tab, by its path in the view, as in `blocks.0` or
     * `datasets.runs`.
     */
    outlineNode(path) {
        return this.page.getByTestId(`widget-designer-outline-node-${path}`)
    }

    /**
     * Adds a dataset in the Blocks tab and renames it.
     */
    async addDataset(name) {
        await this.tab("blocks").click()
        await this.page.getByTestId("widget-designer-outline-add-dataset").click()
        const input = this.page.getByTestId("widget-designer-dataset-name")
        await input.fill(name)
        await input.press("Enter")
        await expect(this.outlineNode(`datasets.${name}`)).toBeVisible()
    }

    /**
     * Adds a block at the end of the view in the Blocks tab, which selects it.
     */
    async addBlock(type) {
        await this.tab("blocks").click()
        await this.page.getByTestId("widget-designer-outline-add-block").click()
        await this.page.getByTestId(`widget-designer-outline-add-block-${type}`).click()
    }

    /**
     * Picks a pointer from the result of the preview, for the binding of a binding editor.
     *
     * @param binding Test ID of the binding editor, as in `widget-designer-dataset-binding`
     * @param pointer The pointer to pick
     */
    async pick(binding, pointer) {
        await this.page.getByTestId(`${binding}-pick`).click()
        await this.page.getByTestId(`${binding}-picker`).getByTestId(`${binding}-picker-node-${pointer}`).click()
        await expect(this.page.getByTestId(`${binding}-pointer`)).toHaveValue(pointer)
    }

    /**
     * The value a binding resolves to in the preview.
     */
    resolved(binding) {
        return this.page.getByTestId(`${binding}-resolved`)
    }

    /**
     * The button expanding and collapsing the preview.
     */
    expandToggle() {
        return this.page.getByTestId("widget-designer-preview-expand")
    }

    /**
     * The preview: the sample values and the widget.
     */
    preview() {
        return this.page.getByTestId("widget-designer-preview")
    }

    /**
     * The widget of the preview.
     */
    previewWidget() {
        return this.page.getByTestId("widget-designer-preview-widget")
    }

    /**
     * The input of the sample value of a variable.
     */
    sampleValue(name) {
        return this.page.getByTestId("widget-designer-preview-values").getByTestId(`widget-variable-${name}`)
    }

    async publish() {
        await this.checkSaved()
        await expect(this.publishButton()).toBeEnabled()
        await this.publishButton().click()
    }
}
