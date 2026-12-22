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

test('a click on a row dismissing a popover does not select its build', async ({page, ontrack}) => {
    // Two builds, the first one with a validation run
    const {from, to} = await provisionChangeLog(ontrack)
    const validationStamp = await from.branch.createValidationStamp()
    const run = await from.validate(validationStamp, {status: "WARNING"})

    await login(page, ontrack)
    const branchPage = new BranchPage(page, from.branch)
    await branchPage.goTo({withBuilds: true})

    // The quick transition of the first build is open
    const popover = await branchPage.validationRunQuickTransition(run)

    // A click on the row of the second build closes it, and does not select the build
    await branchPage.clickBuildRow(to)
    await expect(popover.popover).toBeHidden()
    await branchPage.checkBuildSelected(to, false)

    // The next click selects it
    await branchPage.clickBuildRow(to)
    await branchPage.checkBuildSelected(to)

    // One build selected: its "Changes since" dropdown is open
    // By its role: antd copies the header, hidden, in the body of the table to measure its columns
    const changesSince = page.getByRole('button', {name: 'Changes since', exact: true})
    await changesSince.click()
    await expect(changesSince).toHaveAttribute('aria-expanded', 'true')
    await expect(page.getByRole('menu')).toBeVisible()

    // A click on the row of the first build closes it, and does not select the build
    await branchPage.clickBuildRow(from)
    await expect(changesSince).toHaveAttribute('aria-expanded', 'false')
    await branchPage.checkBuildSelected(from, false)
    await branchPage.checkBuildSelected(to)
})
