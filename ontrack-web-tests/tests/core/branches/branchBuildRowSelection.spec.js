// @ts-check
const {expect} = require("@playwright/test");
const {login} = require("../login");
const {BranchPage} = require("./branch");
const {BuildPage} = require("../builds/BuildPage");
const {provisionChangeLog} = require("../../extensions/scm/scm");
const {test} = require("../../fixtures/connection");

test('selecting builds by clicking their rows', async ({page, ontrack}) => {
    // Two builds with a change log between them
    const {from, to} = await provisionChangeLog(ontrack)

    await login(page, ontrack)
    const branchPage = new BranchPage(page, from.branch)
    await branchPage.goTo({withBuilds: true})
    await branchPage.checkChangeLogButtonPresent({disabled: true})

    // A click on the empty space of a row selects its build, as its checkbox does
    await branchPage.clickBuildRow(from)
    await branchPage.checkBuildSelected(from)

    // ... and a second click unselects it
    await branchPage.clickBuildRow(from)
    await branchPage.checkBuildSelected(from, false)

    // Two builds selected by their rows: the change log is available
    await branchPage.clickBuildRow(from)
    await branchPage.clickBuildRow(to)
    await branchPage.checkBuildSelected(from)
    await branchPage.checkBuildSelected(to)
    await branchPage.checkChangeLogButtonPresent({disabled: false})

    // The checkbox still works, and is not toggled twice by the row
    await page.locator(`#range-${to.id}`).click()
    await branchPage.checkBuildSelected(to, false)

    // ... and is the control for the keyboard
    const checkbox = page.getByTestId(`range-checkbox-${to.id}`)
    await expect(checkbox).toHaveAttribute('role', 'checkbox')
    await checkbox.focus()
    await page.keyboard.press('Space')
    await branchPage.checkBuildSelected(to)
    await expect(checkbox).toHaveAttribute('aria-checked', 'true')

    // A click on the build link navigates and does not select
    await branchPage.buildRow(to).locator(`a[href$="/build/${to.id}"]`).first().click()
    await new BuildPage(page, to).checkOnBuildPage()
})
