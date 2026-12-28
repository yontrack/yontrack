import "@testing-library/jest-dom"
import {render, screen, within} from "@testing-library/react"
import BuildSidePanel from "@components/builds/page/BuildSidePanel"
import {sortBuildMetadata} from "@components/builds/page/side/buildMetadataModel"

// The property and information displays are loaded by their path: the tests check which one is asked for
jest.mock("../../../../components/common/Dynamic", () => ({
    Dynamic: ({path, props}) => (
        <span data-testid={`dynamic-${path}`}>
            {props?.property?.value?.text ?? props?.property?.value?.commit ?? props?.property?.value?.name ?? path}
        </span>
    ),
}))

const property = (shortName, name, value, error = null) => ({
    type: {typeName: `net.nemerosa.ontrack.extension.${shortName}`, name},
    editable: false,
    value,
    error,
})

const baseBuild = {
    id: 42,
    name: "42",
    creation: {user: "alice", time: "2026-12-26T14:15:00Z", actor: null},
    branch: {id: 1, name: "main", project: {id: 1, name: "payments"}, scmBranchInfo: {changeLogs: true}},
    authorizations: [],
    properties: [],
    information: [],
    previousBuild: {id: 41, name: "41", displayName: "1.0.41"},
    nextBuild: {id: 43, name: "43", displayName: "1.0.43"},
}

const auditTrailGranted = [{name: "auditTrail", action: "view", authorized: true}]

describe("BuildSidePanel navigation", () => {

    it("links to the previous and the next builds", () => {
        render(<BuildSidePanel build={baseBuild}/>)
        expect(screen.getByTestId("build-nav-previous")).toHaveAttribute("href", "/build/41")
        expect(screen.getByTestId("build-nav-previous")).toHaveTextContent("1.0.41")
        expect(screen.getByTestId("build-nav-next")).toHaveAttribute("href", "/build/43")
    })

    it("has no previous nor next link at the ends of the branch", () => {
        render(<BuildSidePanel build={{...baseBuild, previousBuild: null, nextBuild: null}}/>)
        expect(screen.queryByTestId("build-nav-previous")).not.toBeInTheDocument()
        expect(screen.queryByTestId("build-nav-next")).not.toBeInTheDocument()
        expect(screen.queryByTestId("build-nav-change-log")).not.toBeInTheDocument()
    })

    it("links to the change log since the previous build, and to the links graph", () => {
        render(<BuildSidePanel build={baseBuild}/>)
        expect(screen.getByTestId("build-nav-change-log")).toHaveAttribute("href", "/extension/scm/changelog?from=41&to=42")
        expect(screen.getByTestId("build-nav-links")).toHaveAttribute("href", "/build/42/links")
    })

    it("has no change log when the branch cannot produce one", () => {
        render(<BuildSidePanel build={{...baseBuild, branch: {...baseBuild.branch, scmBranchInfo: null}}}/>)
        expect(screen.queryByTestId("build-nav-change-log")).not.toBeInTheDocument()
    })

    it("links to the audit trail only when authorized", () => {
        const {unmount} = render(<BuildSidePanel build={baseBuild}/>)
        expect(screen.queryByTestId("build-audit-trail-command")).not.toBeInTheDocument()
        unmount()
        render(<BuildSidePanel build={{...baseBuild, authorizations: auditTrailGranted}}/>)
        expect(screen.getByTestId("build-audit-trail-command")).toHaveAttribute("href", "/build/42/audit-trail")
    })
})

describe("BuildSidePanel metadata", () => {

    it("shows the message as a banner", () => {
        render(<BuildSidePanel build={{
            ...baseBuild,
            properties: [property("general.MessagePropertyType", "Message", {type: "WARNING", text: "Do not deploy"})],
        }}/>)
        const banner = screen.getByTestId("build-metadata-message")
        expect(banner).toHaveTextContent("Do not deploy")
        expect(banner).toHaveAttribute("role", "note")
    })

    it("shows a property through its own display", () => {
        render(<BuildSidePanel build={{
            ...baseBuild,
            properties: [property("git.property.GitCommitPropertyType", "Git commit", {commit: "9f3c2ab"})],
        }}/>)
        const row = screen.getByTestId("build-metadata-commit")
        expect(within(row).getByText("Commit")).toBeInTheDocument()
        expect(within(row).getByTestId("dynamic-framework/properties/git.property.GitCommitPropertyType/Display"))
            .toHaveTextContent("9f3c2ab")
    })

    it("folds the other properties and information under More", () => {
        render(<BuildSidePanel build={{
            ...baseBuild,
            properties: [property("general.ReleaseValidationPropertyType", "Release validation", {validation: "e2e"})],
            information: [{type: "net.nemerosa.ontrack.extension.av.config.AutoVersioningConfigInformationExtension", title: "AV", data: {}}],
        }}/>)
        const more = screen.getByTestId("build-metadata-more")
        expect(more).toHaveTextContent("More (2)")
        expect(within(more).getByText("Release validation")).toBeInTheDocument()
        expect(within(more).getByTestId("dynamic-framework/information/av.config.AutoVersioningConfigInformationExtension/Display"))
            .toBeInTheDocument()
    })

    it("hides the empty properties and information", () => {
        render(<BuildSidePanel build={{
            ...baseBuild,
            properties: [
                property("general.MessagePropertyType", "Message", null),
                property("git.property.GitCommitPropertyType", "Git commit", null),
                property("general.ReleaseValidationPropertyType", "Release validation", null),
            ],
            information: [{type: "net.nemerosa.ontrack.extension.general.RunInfoInformationExtension", title: "Run info", data: null}],
        }}/>)
        expect(screen.queryByTestId("build-metadata-message")).not.toBeInTheDocument()
        expect(screen.queryByTestId("build-metadata-commit")).not.toBeInTheDocument()
        expect(screen.queryByTestId("build-metadata-run-info")).not.toBeInTheDocument()
        expect(screen.queryByTestId("build-metadata-more")).not.toBeInTheDocument()
    })

    it("shows who created the build", () => {
        render(<BuildSidePanel build={baseBuild}/>)
        expect(screen.getByTestId("build-metadata-creation")).toHaveTextContent("alice")
    })

    it("renders nothing for a build not loaded yet", () => {
        const {container} = render(<BuildSidePanel build={{branch: {project: {}}}}/>)
        expect(container).toBeEmptyDOMElement()
    })
})

describe("sortBuildMetadata", () => {

    it("sorts the properties into the blocks of the panel", () => {
        const result = sortBuildMetadata({
            properties: [
                property("general.ReleasePropertyType", "Release", {name: "4.12.3"}),
                property("general.MetaInfoPropertyType", "Meta information", {items: []}),
                property("jenkins.JenkinsBuildPropertyType", "Jenkins build", {url: "x"}),
                property("git.property.GitCommitPropertyType", "Git commit", {commit: "abc"}),
                property("general.MessagePropertyType", "Message", null, "Cannot read"),
            ],
            information: [{type: "net.nemerosa.ontrack.extension.general.RunInfoInformationExtension", title: "Run", data: {}}],
        })
        expect(result.rows.map(it => it.id)).toEqual(["commit", "release", "ci"])
        expect(result.metaInfo.shortName).toBe("general.MetaInfoPropertyType")
        expect(result.runInfo.shortName).toBe("general.RunInfoInformationExtension")
        // A message in error is not a banner, it is fixed like the other properties
        expect(result.message).toBeNull()
        expect(result.otherProperties.map(it => it.shortName)).toEqual(["general.MessagePropertyType"])
        expect(result.otherInformation).toEqual([])
    })
})
