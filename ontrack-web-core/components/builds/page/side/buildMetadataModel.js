/**
 * Sorting of the properties and the information of a build into the blocks of the side panel of
 * the build page (#2307): what the *Details* drawer shows, made visible.
 */

const extensionPrefix = "net.nemerosa.ontrack.extension."

/**
 * Short name of a property or information type, as used for the paths of their UI components
 * (`components/framework/properties/{shortName}/Display`).
 */
export const shortTypeName = (typeName) =>
    typeName?.startsWith(extensionPrefix) ? typeName.slice(extensionPrefix.length) : typeName

export const MESSAGE_PROPERTY = "general.MessagePropertyType"
export const META_INFO_PROPERTY = "general.MetaInfoPropertyType"
export const RUN_INFO_INFORMATION = "general.RunInfoInformationExtension"

/**
 * Rows of the *Build* block, in their order, each with the property types it shows.
 */
export const buildMetadataRows = [
    {
        id: "commit",
        label: "Commit",
        mono: true,
        types: [
            "git.property.GitCommitPropertyType",
            "scm.mock.MockSCMBuildCommitPropertyType",
        ],
    },
    {
        id: "release",
        label: "Release",
        types: ["general.ReleasePropertyType"],
    },
    {
        id: "ci",
        label: "CI",
        types: [
            "jenkins.JenkinsBuildPropertyType",
            "github.workflow.BuildGitHubWorkflowRunPropertyType",
            "gitlab.property.BuildGitLabPipelineRunPropertyType",
            "bitbucket.cloud.property.BuildBitbucketPipelineRunPropertyType",
        ],
    },
]

const rowTypes = new Set(buildMetadataRows.flatMap(row => row.types))

/**
 * Whether a property has something to show: a value, or an error to fix.
 */
const isSet = (property) => !!(property.value || property.error)

/**
 * Sorts the properties and the information of a build into the blocks of the side panel. Empty
 * properties and information are left out.
 *
 * @param build Build with its `properties` (`gqlPropertiesFragment`) and `information`
 *              (`gqlInformationFragment`)
 * @return `{message, rows, runInfo, metaInfo, otherProperties, otherInformation}` - `rows` are the
 *         rows of `buildMetadataRows` having at least one property, with their `properties`
 */
export const sortBuildMetadata = (build) => {
    const properties = (build?.properties ?? [])
        .filter(isSet)
        .map(property => ({...property, shortName: shortTypeName(property.type?.typeName)}))
        .sort((a, b) => (a.type?.name ?? "").localeCompare(b.type?.name ?? ""))
    const information = (build?.information ?? [])
        .filter(info => info.data)
        .map(info => ({...info, shortName: shortTypeName(info.type)}))

    // The message is a banner when it can be read; a message in error is fixed like any other property
    const message = properties.find(it => it.shortName === MESSAGE_PROPERTY && it.value && !it.error) ?? null
    const metaInfo = properties.find(it => it.shortName === META_INFO_PROPERTY) ?? null

    const rows = buildMetadataRows
        .map(row => ({
            ...row,
            properties: properties.filter(it => row.types.includes(it.shortName)),
        }))
        .filter(row => row.properties.length > 0)

    const otherProperties = properties.filter(it =>
        it !== message && it !== metaInfo && !rowTypes.has(it.shortName)
    )

    const runInfo = information.find(it => it.shortName === RUN_INFO_INFORMATION) ?? null
    const otherInformation = information.filter(it => it !== runInfo)

    return {message, rows, runInfo, metaInfo, otherProperties, otherInformation}
}

/**
 * Type of the antd `Alert` showing a message property.
 */
export const messageAlertType = (messageType) => {
    switch (messageType) {
        case "ERROR":
            return "error"
        case "WARNING":
            return "warning"
        case "SUCCESS":
            return "success"
        default:
            return "info"
    }
}
