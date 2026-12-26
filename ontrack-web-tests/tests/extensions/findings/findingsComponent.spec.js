import {expect} from "@playwright/test";
import {test} from "../../fixtures/connection";
import {login} from "../../core/login";
import {ProjectFindingsPage} from "./ProjectFindingsPage";
import {BuildFindingsPage} from "./BuildFindingsPage";
import {
    createFindingsValidationStamp,
    finding,
    scanWithFindings,
    validateBuildWithFindings,
} from "@ontrack/extensions/findings/findings";

// #2302 - the component of the scans, to filter the findings

/**
 * A project whose build is scanned by three stamps:
 *
 * - SECURITY.FRONTEND, tagged `frontend`: CVE-F, and CVE-S, shared with the backend;
 * - SECURITY.BACKEND, tagged `backend`: CVE-B and CVE-S;
 * - SECURITY.OTHER, untagged: CVE-U.
 */
const provisionComponents = async (ontrack) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch("main")
    const frontend = await createFindingsValidationStamp(branch, "SECURITY.FRONTEND")
    const backend = await createFindingsValidationStamp(branch, "SECURITY.BACKEND")
    const other = await createFindingsValidationStamp(branch, "SECURITY.OTHER")

    const shared = finding({externalId: "CVE-S", severity: "HIGH", location: "pkg:maven/org.x/shared"})

    const build = await scanWithFindings(branch, frontend, [
        shared,
        finding({externalId: "CVE-F", severity: "CRITICAL", location: "pkg:npm/front"}),
    ], {component: "frontend"})
    await validateBuildWithFindings(build, backend, [
        shared,
        finding({externalId: "CVE-B", severity: "MEDIUM", location: "pkg:maven/org.x/back"}),
    ], {component: "backend"})
    await validateBuildWithFindings(build, other, [
        finding({externalId: "CVE-U", severity: "LOW", location: "pkg:maven/org.x/other"}),
    ])

    return {project, build}
}

/**
 * The components cell of the row of a finding.
 */
const componentsOf = (table, externalId) =>
    table.locator('tbody tr.ant-table-row', {has: table.page().getByRole('link', {name: externalId, exact: true})})
        .getByTestId('finding-components')

test('the Component select is hidden for a project without any tagged scan', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch("main")
    const image = await createFindingsValidationStamp(branch, "SECURITY.IMAGE")
    await scanWithFindings(branch, image, [finding({externalId: "CVE-A"})])
    await login(page, ontrack)

    const findingsPage = new ProjectFindingsPage(page, project)
    await findingsPage.goTo()
    await findingsPage.expectFindings(["CVE-A"])

    await expect(page.getByTestId('findings-filter-severity')).toBeVisible()
    await expect(page.getByTestId('findings-filter-component')).toHaveCount(0)
    await expect(componentsOf(findingsPage.table(), "CVE-A")).toHaveText('—')
})

test('the findings of a project are filtered by component', async ({page, ontrack}) => {
    const {project} = await provisionComponents(ontrack)
    await login(page, ontrack)

    const findingsPage = new ProjectFindingsPage(page, project)
    await findingsPage.goTo()
    await findingsPage.expectFindings(["CVE-F", "CVE-S", "CVE-B", "CVE-U"])

    // The components of each finding, sorted
    const table = findingsPage.table()
    await expect(componentsOf(table, "CVE-S")).toHaveText('backendfrontend')
    await expect(componentsOf(table, "CVE-F")).toHaveText('frontend')
    await expect(componentsOf(table, "CVE-U")).toHaveText('—')

    // One component
    await expect(page.getByTestId('findings-filter-component')).toBeVisible()
    await findingsPage.filter('component', 'frontend')
    await expect(page).toHaveURL(/component=frontend/)
    await findingsPage.expectFindings(["CVE-F", "CVE-S"])

    // No component
    await findingsPage.filter('component', 'No component')
    await expect(page).toHaveURL(/noComponent=true/)
    await expect(page).not.toHaveURL(/component=frontend/)
    await findingsPage.expectFindings(["CVE-U"])

    // From the URL
    await findingsPage.goTo({query: 'component=backend'})
    await findingsPage.expectFindings(["CVE-S", "CVE-B"])
})

test('the findings of a build are filtered by component', async ({page, ontrack}) => {
    const {build} = await provisionComponents(ontrack)
    await login(page, ontrack)

    const findingsPage = new BuildFindingsPage(page, build)
    await findingsPage.goTo()
    await expect(findingsPage.table().locator('tbody tr.ant-table-row')).toHaveCount(4)
    await expect(componentsOf(findingsPage.table(), "CVE-S")).toHaveText('backendfrontend')

    await findingsPage.filter('component', 'backend')
    await expect(page).toHaveURL(/component=backend/)
    await expect(findingsPage.table().locator('tbody tr.ant-table-row')).toHaveCount(2)
    await expect(findingsPage.row("CVE-B")).toBeVisible()
    await expect(findingsPage.row("CVE-S")).toBeVisible()

    await findingsPage.filter('component', 'No component')
    await expect(page).toHaveURL(/noComponent=true/)
    await findingsPage.expectFindings(["CVE-U"])
})
