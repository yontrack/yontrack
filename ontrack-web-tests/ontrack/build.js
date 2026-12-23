import {generate} from "@ontrack/utils";
import {graphQLCallMutation} from "@ontrack/graphql";
import {gql} from "graphql-request";
import {createValidationRun} from "@ontrack/validationRun";
import {createBuildLink} from "@ontrack/links";
import {createPromotionRun, createPromotionRunWithFieldValues, getBuildPromotionRuns} from "@ontrack/promotionRun";
import {setReleaseProperty} from "@ontrack/extensions/general/release";

export const createBuild = async (branch, name) => {
    const actualName = name ?? generate('b_')

    const data = await graphQLCallMutation(
        branch.ontrack.connection,
        'createBuild',
        gql`
            mutation CreateBuild(
                $branchId: Int!,
                $name: String!,
            ) {
                createBuild(input: {
                    branchId: $branchId,
                    name: $name,
                }) {
                    build {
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
        }
    )

    return buildInstance(branch, data.createBuild.build)
}


const buildInstance = (branch, data) => {
    const build = {
        ontrack: branch.ontrack,
        ...data,
        branch,
    }

    build.setRelease = async (release) => setReleaseProperty(build, release)

    build.promote = async (promotionLevel, config) => createPromotionRun(build, promotionLevel, config)
    build.promoteWithFieldValues = async (promotionLevel, fieldValues) => createPromotionRunWithFieldValues(build, promotionLevel, fieldValues)
    build.validate = async (validationStamp, config) => createValidationRun(build, validationStamp, config)
    build.startValidation = async (validationStamp, url) => startValidation(build, validationStamp, url)
    build.updateCreationTime = async (time) => updateBuildCreationTime(build, time)
    build.linkTo = async (other, qualifier = "") => createBuildLink(build, other, qualifier)

    build.autoVersioningCheck = async () => build.ontrack.autoVersioning.autoVersioningCheck(build)

    build.promotionRuns = async (promotionLevel) => getBuildPromotionRuns(build, promotionLevel)

    return build
}
/**
 * Backdates a build: its creation time, a `Date`, sent in UTC.
 */
const updateBuildCreationTime = async (build, time) => {
    await graphQLCallMutation(
        build.ontrack.connection,
        'updateBuild',
        gql`
            mutation UpdateBuildCreationTime($id: Int!, $time: LocalDateTime!) {
                updateBuild(input: {id: $id, creation: $time}) {
                    errors {
                        message
                    }
                }
            }
        `,
        {id: Number(build.id), time: time.toISOString().replace('Z', '')}
    )
    return build
}

/**
 * Reports a validation of a build as started by its pipeline (#2291).
 */
const startValidation = async (build, validationStamp, url) => {
    await graphQLCallMutation(
        build.ontrack.connection,
        'startValidationRunById',
        gql`
            mutation StartValidation($buildId: Int!, $validationStamp: String!, $url: String) {
                startValidationRunById(input: {buildId: $buildId, validationStamp: $validationStamp, url: $url}) {
                    errors {
                        message
                    }
                }
            }
        `,
        {
            buildId: Number(build.id),
            validationStamp: validationStamp.name,
            url,
        }
    )
}
