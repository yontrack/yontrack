import {expect} from "@playwright/test";
import {test} from "../../fixtures/connection";
import {login} from "../../core/login";
import {BuildPage} from "../../core/builds/BuildPage";
import {BuildFindingsPage} from "./BuildFindingsPage";
import {
    createFindingsValidationStamp,
    finding,
    scanWithFindings,
    validateBuildWithFindings,
} from "@ontrack/extensions/findings/findings";

/**
 * A branch whose two builds are scanned by two `security-findings` stamps sharing one finding:
 *
 * - the first build: CVE-A (HIGH) reported by both stamps;
 * - the second build: CVE-A (HIGH) again by both stamps, and two new findings, CVE-B (CRITICAL) by
 *   SECURITY.IMAGE and CVE-C (LOW) by SECURITY.DEPS.
 *
 * The second build has three findings, CVE-A once with both stamps, two of them new since the
 * first build. A finding is the same across stamps for the same scanner, external ID and location.
 */
const provisionBuilds = async (ontrack) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch("main")
    const image = await createFindingsValidationStamp(branch, "SECURITY.IMAGE")
    const deps = await createFindingsValidationStamp(branch, "SECURITY.DEPS")

    const shared = finding({externalId: "CVE-A", severity: "HIGH", location: "pkg:maven/org.x/shared"})

    const first = await scanWithFindings(branch, image, [shared])
    await validateBuildWithFindings(first, deps, [shared])

    const second = await scanWithFindings(branch, image, [
        shared,
        finding({externalId: "CVE-B", severity: "CRITICAL", location: "pkg:maven/org.x/image"}),
    ])
    await validateBuildWithFindings(second, deps, [
        shared,
        finding({externalId: "CVE-C", severity: "LOW", location: "pkg:maven/org.x/deps"}),
    ])

    return {project, branch, first, second}
}

/**
 * The *Findings* section of the build page, loaded: its title, matched exactly since its counts
 * and links say "findings" too.
 */
const expectFindingsSection = async (page) => {
    await expect(page.getByTestId('findings').getByText('Findings', {exact: true})).toBeVisible()
}

test('build page Findings section gives the counts and the new findings', async ({page, ontrack}) => {
    const {first, second} = await provisionBuilds(ontrack)

    await login(page, ontrack)
    const buildPage = new BuildPage(page, second)
    await buildPage.goTo()
    await expectFindingsSection(page)

    const section = page.getByTestId('findings')
    await expect(section.getByTestId('build-findings-count')).toHaveText('3 findings')
    await expect(section.getByTestId('build-findings-count-CRITICAL')).toHaveText('Critical 1')
    await expect(section.getByTestId('build-findings-count-HIGH')).toHaveText('High 1')
    await expect(section.getByTestId('build-findings-count-LOW')).toHaveText('Low 1')
    await expect(section.getByTestId('build-findings-count-MEDIUM')).toHaveText('Medium 0')

    await expect(section.getByTestId('build-findings-new-count')).toHaveText(`2 new since ${first.name}`)
    const newList = section.getByTestId('build-findings-new')
    await expect(newList.getByRole('listitem')).toHaveCount(2)
    // The most severe first
    await expect(newList.getByRole('listitem').first().getByRole('link', {name: 'CVE-B', exact: true})).toBeVisible()
    await expect(newList.getByRole('listitem').first().getByRole('link', {name: 'SECURITY.IMAGE', exact: true})).toBeVisible()
    await expect(newList.getByRole('listitem').nth(1).getByRole('link', {name: 'CVE-C', exact: true})).toBeVisible()
    await expect(newList.getByRole('link', {name: 'CVE-A', exact: true})).toHaveCount(0)

    await expect(section.getByTestId('build-findings-all')).toHaveText('See all 3 →')
    await expect(section.getByTestId('build-findings-new-link')).toHaveText('See the 2 new findings →')
})

test('build page Findings section says when no finding is new', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch("main")
    const image = await createFindingsValidationStamp(branch, "SECURITY.IMAGE")
    const shared = finding({externalId: "CVE-A", severity: "HIGH"})
    const first = await scanWithFindings(branch, image, [shared])
    const second = await scanWithFindings(branch, image, [shared])

    await login(page, ontrack)
    const buildPage = new BuildPage(page, second)
    await buildPage.goTo()
    await expectFindingsSection(page)

    const section = page.getByTestId('findings')
    await expect(section.getByTestId('build-findings-new-count')).toHaveText(`No new finding since ${first.name}`)
    await expect(section.getByTestId('build-findings-new')).toHaveCount(0)
    await expect(section.getByTestId('build-findings-new-link')).toHaveCount(0)
})

test('build page has no Findings section for a build which was not scanned', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch("main")
    const build = await branch.createBuild()

    await login(page, ontrack)
    const buildPage = new BuildPage(page, build)
    await buildPage.goTo()
    await expect(page.getByTestId('findings')).toHaveCount(0)
})

test('the new findings of a build land on its findings page, filtered, and the filter follows the URL', async ({page, ontrack}) => {
    const {second} = await provisionBuilds(ontrack)

    await login(page, ontrack)
    const buildPage = new BuildPage(page, second)
    await buildPage.goTo()
    await page.getByTestId('build-findings-new-link').click()

    const findingsPage = new BuildFindingsPage(page, second)
    await findingsPage.expectOnPage()
    await expect(page).toHaveURL(/newOnly=true/)
    await expect(findingsPage.newOnly()).toBeChecked()
    await findingsPage.expectFindings(["CVE-B", "CVE-C"])
    await expect(findingsPage.row("CVE-B").getByText('new', {exact: true})).toBeVisible()

    // All the findings: CVE-A once, with both its stamps
    await findingsPage.newOnly().click()
    await expect(page).not.toHaveURL(/newOnly/)
    await findingsPage.expectFindings(["CVE-B", "CVE-A", "CVE-C"])
    const shared = findingsPage.row("CVE-A")
    await expect(shared.getByRole('link', {name: 'SECURITY.IMAGE', exact: true})).toBeVisible()
    await expect(shared.getByRole('link', {name: 'SECURITY.DEPS', exact: true})).toBeVisible()
    await expect(shared.getByText('new', {exact: true})).toHaveCount(0)

    // A filter on the severity, kept in the URL
    await findingsPage.filter('severity', 'Critical')
    await expect(page).toHaveURL(/severity=CRITICAL/)
    await findingsPage.expectFindings(["CVE-B"])

    // The URL alone gives the filtered page
    await findingsPage.goTo({query: 'validationStamp=SECURITY.DEPS'})
    await findingsPage.expectFindings(["CVE-A", "CVE-C"])
})

test('build findings page exports the filtered findings as SARIF', async ({page, ontrack}) => {
    const {second} = await provisionBuilds(ontrack)

    await login(page, ontrack)
    const findingsPage = new BuildFindingsPage(page, second)
    await findingsPage.goTo({query: 'newOnly=true'})
    await findingsPage.expectFindings(['CVE-B', 'CVE-C'])

    const button = page.getByTestId('findings-export')
    await expect(button).toHaveText('Export 2 findings')
    await button.click()
    const sarifLink = page.getByTestId('findings-export-sarif')
    await expect(sarifLink).toBeVisible()
    const href = await sarifLink.getAttribute('href')
    expect(href).toBe(`/api/protected/downloads/findings/builds/${second.id}/export?format=sarif&newOnly=true`)

    // The download goes through the session of the page
    const response = await page.request.get(`${ontrack.connection.ui}${href}`)
    expect(response.status()).toBe(200)
    expect(response.headers()['content-disposition']).toMatch(/^attachment; filename="findings-.*\.sarif"$/)
    const sarif = await response.json()
    expect(sarif.version).toBe('2.1.0')
    const results = sarif.runs.flatMap(run => run.results)
    expect(results.map(result => result.ruleId).sort()).toEqual(['CVE-B', 'CVE-C'])
    expect(results.every(result => result.baselineState === 'new')).toBe(true)
})
