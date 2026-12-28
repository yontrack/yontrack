import {checkListContainsItemText} from "../../support/list-support";
import {confirmBox} from "../../support/confirm";

const {expect} = require("@playwright/test");

export class UserProfilePage {

    constructor(page, ontrack) {
        this.page = page
        this.ontrack = ontrack
    }


    async goTo() {
        await this.page.goto(`${this.ontrack.connection.ui}/core/admin/userProfile`)
        await expect(this.page.getByText("API tokens")).toBeVisible()
    }

    async generateToken(tokenName, {readOnly = false} = {}) {
        await this.page.getByPlaceholder("Token name").fill(tokenName)
        if (readOnly) {
            await this.page.getByTestId("token-access").getByRole("radio", {name: "Read-only"}).check()
        }
        await this.page.getByText("Generate token", {exact: true}).click()

        // Reading from the clipboard is not supported in Firefox
        // await this.page.getByTitle("Copies the generated token into the clipboard.").click()
        // const text = await this.page.evaluate(() => navigator.clipboard.readText())

        return this.page.getByTestId("generatedToken").textContent()
    }

    async checkTokenReadOnly(tokenName) {
        await expect(this.page.getByTestId(`token-read-only-${tokenName}`)).toBeVisible()
    }

    /**
     * The row of an authorized MCP client (#2314), by the ID of its grant.
     */
    authorizedClient(grantId) {
        return this.page.getByTestId(`mcp-oauth-grant-name-${grantId}`)
    }

    async checkAuthorizedClient(grantId, clientName) {
        await expect(this.page.getByText("Authorized clients", {exact: true})).toBeVisible()
        await expect(this.authorizedClient(grantId)).toHaveText(clientName)
    }

    async revokeAuthorizedClient(grantId) {
        await this.page.getByTestId(`mcp-oauth-grant-revoke-${grantId}`).click()
        await confirmBox(this.page, "Revoking the client")
        await expect(this.authorizedClient(grantId)).not.toBeVisible()
    }

    async checkGroups({assignedGroups, mappedGroups, idpGroups}) {
        if (assignedGroups) {
            const list = this.page.getByTestId("assigned-groups")
            for (const group of assignedGroups) {
                await checkListContainsItemText(list, group);
            }
        }
        if (mappedGroups) {
            const list = this.page.getByTestId("mapped-groups")
            for (const group of mappedGroups) {
                await checkListContainsItemText(list, group)
            }
        }
        if (idpGroups) {
            const list = this.page.getByTestId("idp-groups")
            for (const group of idpGroups) {
                await checkListContainsItemText(list, group)
            }
        }
    }
}
