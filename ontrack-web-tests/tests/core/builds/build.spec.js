const {login} = require("../login");
const {BuildPage} = require("../builds/BuildPage");
const {BranchPage} = require("../branches/branch");
const {test} = require("../../fixtures/connection");
const {generate} = require("@ontrack/utils");
const {expect} = require("@playwright/test");

test('build page', async ({page, ontrack}) => {
    // Provisioning
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const build = await branch.createBuild()
    // Login
    await login(page, ontrack)
    // Navigating to the build
    const buildPage = new BuildPage(page, build)
    await buildPage.goTo()
})

test('the build page has a main column of sections and a side panel', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const build = await branch.createBuild()

    await login(page, ontrack)
    const buildPage = new BuildPage(page, build)
    await buildPage.goTo()

    // The sections of the main column, in their order (#2307)
    const main = page.getByTestId('build-page').locator('.ot-build-page-main')
    const sections = main.locator(':scope > section')
    await expect(sections).toHaveCount(5)
    const ids = await sections.evaluateAll(elements => elements.map(it => it.dataset.testid))
    expect(ids).toEqual(['promotions', 'environments', 'build-links', 'validations', 'activity'])

    // Promotions cannot be collapsed; the others can
    await expect(page.getByTestId('promotions-toggle')).toHaveCount(0)
    const validationsToggle = page.getByTestId('validations-toggle')
    await expect(validationsToggle).toHaveAttribute('aria-expanded', 'true')
    await validationsToggle.click()
    await expect(validationsToggle).toHaveAttribute('aria-expanded', 'false')
    await expect(page.getByTestId('build-validations-filters')).toHaveCount(0)
    await validationsToggle.click()
    await expect(page.getByTestId('build-validations-filters')).toBeVisible()

    // The side panel: the navigation, then the metadata of the build
    await expect(buildPage.sideNavigation()).toBeVisible()
    await expect(buildPage.sideMetadata().getByTestId('build-metadata-creation')).toBeVisible()
})

test('the command bar of the build page no longer holds the navigation, which is in the side panel', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    await branch.createBuild()
    const build = await branch.createBuild()
    await branch.createBuild()

    await login(page, ontrack)
    const buildPage = new BuildPage(page, build)
    await buildPage.goTo()

    // Kept: Details, Edit, Delete, Close
    const bar = buildPage.commandBar()
    await expect(buildPage.detailsCommand()).toBeVisible()
    await expect(bar.getByRole('button', {name: 'Edit'})).toBeVisible()
    await expect(bar.getByRole('button', {name: 'Delete build'})).toBeVisible()
    await expect(bar.getByRole('link', {name: 'Close'})).toBeVisible()

    // Removed (#2307): moved to the side panel, or gone with the grid
    for (const name of ['Previous build', 'Next build', 'Links', 'Change log', 'Audit trail', 'Reset layout']) {
        await expect(bar.getByRole('button', {name, exact: true}), name).toHaveCount(0)
        await expect(bar.getByRole('link', {name, exact: true}), name).toHaveCount(0)
        await expect(bar.getByText(name, {exact: true}), name).toHaveCount(0)
    }
    await expect(page.getByTestId('build-change-log-command')).toHaveCount(0)
    await expect(bar.getByTestId('build-audit-trail-command')).toHaveCount(0)

    // ... and the navigation is in the side panel
    await expect(buildPage.sideNavigation().getByTestId('build-nav-previous')).toBeVisible()
    await expect(buildPage.sideNavigation().getByTestId('build-nav-next')).toBeVisible()
    await expect(buildPage.sideNavigation().getByTestId('build-nav-links')).toBeVisible()
})

test('the side panel navigation links to the previous and next builds and to the links graph', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const build1 = await branch.createBuild('1.0.1')
    const build2 = await branch.createBuild('1.0.2')
    const build3 = await branch.createBuild('1.0.3')

    await login(page, ontrack)
    const buildPage = new BuildPage(page, build2)
    await buildPage.goTo()

    const nav = buildPage.sideNavigation()
    const previous = nav.getByTestId('build-nav-previous')
    await expect(previous).toHaveAttribute('href', `/build/${build1.id}`)
    await expect(previous).toHaveAccessibleName(`Previous build: ${build1.name}`)
    await expect(previous).toContainText(build1.name)
    const next = nav.getByTestId('build-nav-next')
    await expect(next).toHaveAttribute('href', `/build/${build3.id}`)
    await expect(next).toHaveAccessibleName(`Next build: ${build3.name}`)
    await expect(next).toContainText(build3.name)
    await expect(nav.getByTestId('build-nav-links')).toHaveAttribute('href', `/build/${build2.id}/links`)

    // A branch without SCM has no change log
    await expect(buildPage.changeLogCommand()).toHaveCount(0)

    // Navigating
    await previous.click()
    await new BuildPage(page, build1).checkOnBuildPage()
    await expect(page).toHaveURL(new RegExp(`/build/${build1.id}$`))
})

test('the Promotions section lists every promotion level of the branch, granted or not', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const tests = await branch.createValidationStamp('TESTS')
    const bronze = await branch.createPromotionLevel('BRONZE')
    const silver = await branch.createPromotionLevel('SILVER')
    const gold = await branch.createPromotionLevel('GOLD')
    // SILVER is auto promoted on TESTS, which failed: not granted, failed
    await silver.setAutoPromotionProperty({validationStamps: [tests]})
    const build = await branch.createBuild()
    await build.validate(tests, {status: 'FAILED'})
    await build.promote(bronze)

    // The not-granted medals of the branch builds view are off: the build page lists every level anyway
    await login(page, ontrack)
    const buildPage = new BuildPage(page, build)
    await buildPage.goTo()

    const section = await buildPage.getPromotionInfoSection()
    await section.checkRows([
        {promotionLevel: bronze, status: 'Granted'},
        {promotionLevel: silver, status: 'Failed'},
        // No auto promotion
        {promotionLevel: gold, status: 'Not granted'},
    ])
    await expect(page.getByTestId('promotions-count')).toHaveText('1 / 3 granted')

    // The name of a level links to its page
    await expect(section.name(gold)).toHaveAttribute('href', `/promotionLevel/${gold.id}`)
    // The fact of a level not granted says what it lacks
    await expect(section.fact(silver)).toHaveText('1 failed')
    // The medal names the state, never by its colour alone
    await expect(section.section.getByTestId(`build-promotion-level-trigger-${silver.id}`))
        .toHaveAccessibleName('SILVER: failed, show the conditions')
    await expect(section.section.getByTestId(`build-promotion-run-trigger-${bronze.id}`))
        .toHaveAccessibleName('BRONZE: granted, show the promotion')
})

test('a level promoted several times shows its latest run, and its earlier ones in its popover', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const pl = await branch.createPromotionLevel()
    const build = await branch.createBuild()
    const first = await build.promote(pl)
    const latest = await build.promote(pl)

    await login(page, ontrack)
    const buildPage = new BuildPage(page, build)
    await buildPage.goTo()

    // One row for the level
    const section = await buildPage.getPromotionInfoSection()
    await expect(section.rows()).toHaveCount(1)
    await section.checkPromotionRunCount(pl, 2)

    // The popover of the row is the one of the latest run, listing the earlier one
    await section.hoverPromotionRun(pl)
    const popover = section.promotionRunPopover(latest)
    await expect(popover).toBeVisible()
    await expect(popover.getByTestId('build-promotion-earlier-runs')).toBeVisible()
    await expect(popover.getByTestId(`build-promotion-earlier-run-${first.id}`)).toBeVisible()
    await expect(popover.getByTestId(/^build-promotion-earlier-run-\d+$/)).toHaveCount(1)

    // Deleting the earlier run, from the popover
    await section.deletePromotionRun(first, {earlier: true})
    await section.checkPromotionRunCount(pl, 1)
})

test('build display URL', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const build = await branch.createBuild()

    await login(page, ontrack)

    await page.goto(`${ontrack.connection.ui}/display/build/${project.name}/${branch.name}/${build.name}`)

    const buildPage = new BuildPage(page, build)
    await buildPage.checkOnBuildPage()
})

test('build display URL using release', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const build = await branch.createBuild()
    const release = generate("release-")
    await build.setRelease(release)

    await login(page, ontrack)

    await page.goto(`${ontrack.connection.ui}/display/build/${project.name}/${branch.name}/${release}`)

    const buildPage = new BuildPage(page, build)
    await buildPage.checkOnBuildPage()
})

test('build page with links', async ({page, ontrack}) => {
    // Provisioning
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const build = await branch.createBuild()

    // Link
    const targetProject = await ontrack.createProject()
    const targetBranch = await targetProject.createBranch()
    const target = await targetBranch.createBuild()
    await build.linkTo(target)

    // Login
    await login(page, ontrack)
    // Navigating to the build
    const buildPage = new BuildPage(page, build)
    await buildPage.goTo()
})

test('build page with validations without a type', async ({page, ontrack}) => {
    // Provisioning
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const validationStamp = await branch.createValidationStamp()
    const build = await branch.createBuild()
    await build.validate(validationStamp, {status: "FAILED"})

    // Login
    await login(page, ontrack)
    // Navigating to the build
    const buildPage = new BuildPage(page, build)
    await buildPage.goTo()
})

test('graph of links between builds', async ({page, ontrack}) => {
    // Provisioning
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const build = await branch.createBuild()

    // Link
    const targetProject = await ontrack.createProject()
    const targetBranch = await targetProject.createBranch()
    const target = await targetBranch.createBuild()
    await build.linkTo(target)

    // Login
    await login(page, ontrack)

    // Navigating to the build
    const buildPage = new BuildPage(page, build)
    await buildPage.goTo()

    // Navigating to the links
    const buildLinks = await buildPage.goToLinks()

    // We expect the graph view
    await buildLinks.expectOnGraphView()
    await buildLinks.expectBuildGraphNodeVisible(build)
    await buildLinks.expectBuildGraphNodeVisible(target)

    // Switching to the tree view
    await buildLinks.switchView()
    await buildLinks.expectOnTreeView()
    await buildLinks.expectBuildTreeNodeVisible(build)
    await buildLinks.expectBuildTreeNodeVisible(target)

    // Switching to the graph view again
    await buildLinks.switchView()
    await buildLinks.expectOnGraphView()
    await buildLinks.expectBuildGraphNodeVisible(build)
    await buildLinks.expectBuildGraphNodeVisible(target)
})

test('closed tree view alert stays closed after a reload', async ({page, ontrack}) => {
    // Provisioning
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const build = await branch.createBuild()

    // Link, so that the links page has something to display
    const targetProject = await ontrack.createProject()
    const targetBranch = await targetProject.createBranch()
    const target = await targetBranch.createBuild()
    await build.linkTo(target)

    // Login
    await login(page, ontrack)

    // Navigating to the links, in tree view
    const buildPage = new BuildPage(page, build)
    await buildPage.goTo()
    const buildLinks = await buildPage.goToLinks()
    await buildLinks.switchView()
    await buildLinks.expectOnTreeView()

    // The alert is displayed
    await buildLinks.expectTreeViewAlert({visible: true})

    // A reload on its own does not hide it
    await page.reload()
    await buildLinks.expectOnTreeView()
    await buildLinks.expectTreeViewAlert({visible: true})

    // Closing it hides it
    await buildLinks.closeTreeViewAlert()
    await buildLinks.expectTreeViewAlert({visible: false})

    // After a reload, the tree view is restored (also from the local storage)...
    await page.reload()
    await buildLinks.expectOnTreeView()
    await buildLinks.expectBuildTreeNodeVisible(build)

    // ... and the alert stays closed
    await buildLinks.expectTreeViewAlert({visible: false})
})

test('deleting a build', async ({page, ontrack}) => {
    // Provisioning
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const build = await branch.createBuild()
    // Login
    await login(page, ontrack)
    // Navigating to the build
    const buildPage = new BuildPage(page, build)
    await buildPage.goTo()

    // Deleting the build
    await buildPage.deleteBuild()

    // Checking we are on the branch page
    const branchPage = new BranchPage(page, branch)
    await branchPage.checkOnPage()
})

test('updating a build', async ({page, ontrack}) => {
    // Provisioning
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const build = await branch.createBuild('initial-name')

    // Login
    await login(page, ontrack)
    // Navigating to the build
    const buildPage = new BuildPage(page, build)
    await buildPage.goTo()

    // Editing the build
    await buildPage.update({
        name: 'new-name',
        description: 'Some new description',
    })

    // Checking that the page has been updated
    await buildPage.assertName('new-name')
    await buildPage.assertDescription('Some new description')
})

test('previous and next builds', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const build1 = await branch.createBuild('1.0.1')
    const build2 = await branch.createBuild('1.0.2')
    const build3 = await branch.createBuild('1.0.3')

    // Going to build 1
    await login(page, ontrack)
    const buildPage1 = new BuildPage(page, build1)
    await buildPage1.goTo()
    await buildPage1.expectPreviousBuild({visible: false})
    await buildPage1.expectNextBuild({visible: true})

    // Navigating to build 2
    await buildPage1.nextBuild()
    const buildPage2 = new BuildPage(page, build2)
    await buildPage2.checkOnBuildPage()
    await buildPage2.expectPreviousBuild({visible: true})
    await buildPage2.expectNextBuild({visible: true})

    // Navigating to build 3
    await buildPage2.nextBuild()
    const buildPage3 = new BuildPage(page, build3)
    await buildPage3.checkOnBuildPage()
    await buildPage3.expectPreviousBuild({visible: true})
    await buildPage3.expectNextBuild({visible: false})

    // Navigating again to build 2
    await buildPage3.previousBuild()
    await buildPage2.checkOnBuildPage()
    await buildPage2.expectPreviousBuild({visible: true})
    await buildPage2.expectNextBuild({visible: true})
})

test('filtering the dependency links', async ({page, ontrack}) => {
    // Source build
    const sourceProject = await ontrack.createProject()
    const sourceBranch = await sourceProject.createBranch()
    const sourceBuild = await sourceBranch.createBuild()
    // Target builds (==> dependencies)
    const targetBuilds = []
    for (const i of [1, 2, 3]) {
        const targetProject = await ontrack.createProject()
        const targetBranch = await targetProject.createBranch()
        const targetBuild = await targetBranch.createBuild()
        await sourceBuild.linkTo(targetBuild)
        targetBuilds.push(targetBuild)
    }

    // Going to the source build page
    await login(page, ontrack)
    const buildPage = new BuildPage(page, sourceBuild)
    await buildPage.goTo()

    // Getting access to the dependency links
    const links = await buildPage.getDependencyLinks()

    // Checks all builds are visible
    await links.isProjectLinkVisible({project: targetBuilds[0].branch.project.name, visible: true})
    await links.isProjectLinkVisible({project: targetBuilds[1].branch.project.name, visible: true})
    await links.isProjectLinkVisible({project: targetBuilds[2].branch.project.name, visible: true})

    // Filtering on the project name
    await links.filterByProjectName({project: targetBuilds[1].branch.project.name})
    await links.isProjectLinkVisible({project: targetBuilds[0].branch.project.name, visible: false})
    await links.isProjectLinkVisible({project: targetBuilds[1].branch.project.name, visible: true})
    await links.isProjectLinkVisible({project: targetBuilds[2].branch.project.name, visible: false})

    // Clearing the filter
    await links.clearFilterByProjectName()
    await links.isProjectLinkVisible({project: targetBuilds[0].branch.project.name, visible: true})
    await links.isProjectLinkVisible({project: targetBuilds[1].branch.project.name, visible: true})
    await links.isProjectLinkVisible({project: targetBuilds[2].branch.project.name, visible: true})
})

test('filtering the consumer links', async ({page, ontrack}) => {
    // Target build
    const targetProject = await ontrack.createProject()
    const targetBranch = await targetProject.createBranch()
    const targetBuild = await targetBranch.createBuild()
    // Source builds (==> consumers)
    const sourceBuilds = []
    for (const i of [1, 2, 3]) {
        const sourceProject = await ontrack.createProject()
        const sourceBranch = await sourceProject.createBranch()
        const sourceBuild = await sourceBranch.createBuild()
        await sourceBuild.linkTo(targetBuild)
        sourceBuilds.push(sourceBuild)
    }

    // Going to the target build page
    await login(page, ontrack)
    const buildPage = new BuildPage(page, targetBuild)
    await buildPage.goTo()

    // Getting access to the consumer links
    const links = await buildPage.getConsumerLinks()

    // Checks all builds are visible
    await links.isProjectLinkVisible({project: sourceBuilds[0].branch.project.name, visible: true})
    await links.isProjectLinkVisible({project: sourceBuilds[1].branch.project.name, visible: true})
    await links.isProjectLinkVisible({project: sourceBuilds[2].branch.project.name, visible: true})

    // Filtering on the project name
    await links.filterByProjectName({project: sourceBuilds[1].branch.project.name})
    await links.isProjectLinkVisible({project: sourceBuilds[0].branch.project.name, visible: false})
    await links.isProjectLinkVisible({project: sourceBuilds[1].branch.project.name, visible: true})
    await links.isProjectLinkVisible({project: sourceBuilds[2].branch.project.name, visible: false})

    // Clearing the filter
    await links.clearFilterByProjectName()
    await links.isProjectLinkVisible({project: sourceBuilds[0].branch.project.name, visible: true})
    await links.isProjectLinkVisible({project: sourceBuilds[1].branch.project.name, visible: true})
    await links.isProjectLinkVisible({project: sourceBuilds[2].branch.project.name, visible: true})
})

test('hovering the link decoration lists the dependency and consumer links', async ({page, ontrack}) => {
    // The build in the middle
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const build = await branch.createBuild()
    // Four dependency links: one more than the cap of the test stack (3)
    const targets = []
    for (const i of [1, 2, 3, 4]) {
        const targetProject = await ontrack.createProject()
        const targetBranch = await targetProject.createBranch()
        const target = await targetBranch.createBuild()
        await build.linkTo(target, i === 4 ? "extra" : "")
        targets.push(target)
    }
    // The most recent target is promoted
    const promotionLevel = await targets[3].branch.createPromotionLevel(generate("pl_"))
    const promotionRun = await targets[3].promote(promotionLevel)
    // One consumer link
    const sourceProject = await ontrack.createProject()
    const sourceBranch = await sourceProject.createBranch()
    const source = await sourceBranch.createBuild()
    await source.linkTo(build)

    await login(page, ontrack)
    const buildPage = new BuildPage(page, build)
    await buildPage.goTo()

    const popover = await buildPage.hoverLinkDecoration()

    // Depends on: the three most recent links, then one more
    const dependencies = popover.getByTestId('build-link-decoration-dependency')
    await expect(dependencies.getByText('Depends on')).toBeVisible()
    await expect(dependencies.getByText('4', {exact: true})).toBeVisible()
    for (const target of targets.slice(1)) {
        await expect(dependencies.getByRole('link', {name: target.name, exact: true})).toBeVisible()
    }
    await expect(dependencies.getByRole('link', {name: targets[0].name, exact: true})).toHaveCount(0)
    await expect(dependencies.getByText('extra', {exact: true})).toBeVisible()
    await expect(dependencies.getByTestId(`promotion-run-link-${promotionRun.id}`)).toBeVisible()
    const more = dependencies.getByTestId('build-link-decoration-dependency-more')
    await expect(more).toContainText('1 more')
    await expect(more.getByRole('link', {name: 'All links →'})).toHaveAttribute('href', `/build/${build.id}/links`)

    // Used by: the one link, and no "more" line
    const consumers = popover.getByTestId('build-link-decoration-consumer')
    await expect(consumers.getByText('Used by')).toBeVisible()
    await expect(consumers.getByText(source.branch.project.name, {exact: true})).toBeVisible()
    await expect(consumers.getByTestId('build-link-decoration-consumer-more')).toHaveCount(0)

    // Esc closes the popover
    await page.keyboard.press('Escape')
    await expect(popover).toBeHidden()

    // Focusing the tag opens it too
    await page.mouse.move(0, 0)
    await page.getByTestId(`build-link-decoration-${build.id}`).first().getByRole('link').focus()
    await expect(popover).toBeVisible()
    await page.keyboard.press('Escape')
    await expect(popover).toBeHidden()

    // Clicking a build opens its page
    const reopened = await buildPage.hoverLinkDecoration()
    await reopened.getByTestId('build-link-decoration-consumer')
        .getByRole('link', {name: source.name, exact: true})
        .click()
    await new BuildPage(page, source).checkOnBuildPage()
})
