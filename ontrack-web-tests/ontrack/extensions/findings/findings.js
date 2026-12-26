import {graphQLCallMutation} from "@ontrack/graphql";
import {gql} from "graphql-request";
import {generate} from "@ontrack/utils";

export const FINDINGS_VALIDATION_DATA_TYPE = "net.nemerosa.ontrack.extension.findings.validation.FindingsValidationDataType"

/**
 * Creates a validation stamp of the `security-findings` data type on a branch.
 */
export const createFindingsValidationStamp = async (branch, name) => {
    const actualName = name ?? generate('vs_security_')
    const data = await graphQLCallMutation(
        branch.ontrack.connection,
        'createValidationStampById',
        gql`
            mutation CreateFindingsValidationStamp(
                $branchId: Int!,
                $name: String!,
                $dataType: String!,
                $dataTypeConfig: JSON!,
            ) {
                createValidationStampById(input: {
                    branchId: $branchId,
                    name: $name,
                    description: "",
                    dataType: $dataType,
                    dataTypeConfig: $dataTypeConfig,
                }) {
                    validationStamp {
                        id
                        name
                    }
                    errors {
                        message
                    }
                }
            }
        `,
        {
            branchId: Number(branch.id),
            name: actualName,
            dataType: FINDINGS_VALIDATION_DATA_TYPE,
            dataTypeConfig: {
                warningLevel: "HIGH",
                warningValue: 1,
                failedLevel: "CRITICAL",
                failedValue: 1,
            },
        }
    )
    return {
        ...data.createValidationStampById.validationStamp,
        branch,
    }
}

/**
 * One finding of a report in the neutral format.
 */
export const finding = ({
                            externalId,
                            severity = "HIGH",
                            location = "pkg:maven/org.x/y",
                            title,
                            acceptedUntil,
                            url,
                            installedVersion,
                            fixedVersion,
                        }) => ({
    externalId,
    location,
    severity,
    title: title ?? `Title of ${externalId}`,
    ...(url ? {url} : {}),
    ...(installedVersion ? {installedVersion} : {}),
    ...(fixedVersion ? {fixedVersion} : {}),
    ...(acceptedUntil ? {
        acceptance: {
            statement: "Not reachable",
            expiresAt: acceptedUntil,
            source: ".trivyignore.yaml",
        }
    } : {}),
})

/**
 * Validates a build with a report of security scan in the neutral format, creating the build.
 *
 * @param branch Branch to create the build in
 * @param validationStamp `security-findings` validation stamp
 * @param findings Findings of the report, see `finding`
 * @param scanner Name of the scanner
 * @param kind Kind of scan
 * @param component Component of the project which was scanned, none (an untagged scan) when not given
 * @param buildName Name of the created build, generated when not given
 * @return The created build
 */
export const scanWithFindings = async (branch, validationStamp, findings, {scanner = "trivy", kind = "IMAGE", component, buildName} = {}) => {
    const {build} = await scanWithFindingsRun(branch, validationStamp, findings, {scanner, kind, component, buildName})
    return build
}

/**
 * Validates a build with a report of security scan in the neutral format, creating the build.
 *
 * Same as `scanWithFindings`, returning the validation run of the scan too.
 *
 * @return `{build, validationRun}`, the run with its `id`
 */
export const scanWithFindingsRun = async (branch, validationStamp, findings, {scanner = "trivy", kind = "IMAGE", component, buildName} = {}) => {
    const build = await branch.createBuild(buildName)
    const validationRun = await validateBuildWithFindings(build, validationStamp, findings, {scanner, kind, component})
    return {build, validationRun}
}

/**
 * Validates an existing build with a report of security scan in the neutral format — to scan one
 * build with several stamps, or to scan it again.
 *
 * @param build Build to validate, with its `branch`
 * @param validationStamp `security-findings` validation stamp of the branch of the build
 * @param findings Findings of the report, see `finding`
 * @param scanner Name of the scanner
 * @param kind Kind of scan
 * @param component Component of the project which was scanned (#2302), none (an untagged scan) when not given
 * @return The validation run of the scan, with its `id`
 */
export const validateBuildWithFindings = async (build, validationStamp, findings, {scanner = "trivy", kind = "IMAGE", component} = {}) => {
    const branch = build.branch
    const data = await graphQLCallMutation(
        branch.ontrack.connection,
        'validateBuildWithFindings',
        gql`
            mutation ValidateBuildWithFindings(
                $project: String!,
                $branch: String!,
                $build: String!,
                $validation: String!,
                $report: JSON!,
                $component: String,
            ) {
                validateBuildWithFindings(input: {
                    project: $project,
                    branch: $branch,
                    build: $build,
                    validation: $validation,
                    format: "findings",
                    report: $report,
                    component: $component,
                }) {
                    validationRun {
                        id
                    }
                    errors {
                        message
                    }
                }
            }
        `,
        {
            project: branch.project.name,
            branch: branch.name,
            build: build.name,
            validation: validationStamp.name,
            report: {scanner, kind, findings},
            component: component ?? null,
        }
    )
    return data.validateBuildWithFindings.validationRun
}
