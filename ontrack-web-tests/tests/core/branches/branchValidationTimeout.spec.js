import {expect} from "@playwright/test";
import {test} from "../../fixtures/connection";
import {login} from "../login";
import {gql} from "graphql-request";
import {graphQLCall, graphQLCallMutation} from "@ontrack/graphql";
import {BranchPage} from "./branch";
import {ValidationStampPage} from "../validationRuns/validationStamp";

/**
 * An explicit timeout on a validation stamp (#2292): it replaces the limit learned from the history, and the
 * hover card says so.
 */

const VALIDATION_TIMEOUT = 'general.ValidationTimeoutPropertyType'

const setTimeout = async (ontrack, validationStamp, minutes) => {
    await graphQLCallMutation(
        ontrack.connection,
        'setValidationStampValidationTimeoutPropertyById',
        gql`
            mutation ValidationTimeout($id: Int!, $minutes: Int!) {
                setValidationStampValidationTimeoutPropertyById(input: {id: $id, minutes: $minutes}) {
                    errors {
                        message
                    }
                }
            }
        `,
        {id: Number(validationStamp.id), minutes}
    )
}

const getTimeout = async (ontrack, validationStamp) => {
    const data = await graphQLCall(
        ontrack.connection,
        gql`
            query ValidationTimeout($id: Int!) {
                validationStamp(id: $id) {
                    properties(type: "net.nemerosa.ontrack.extension.general.ValidationTimeoutPropertyType") {
                        value
                    }
                }
            }
        `,
        {id: Number(validationStamp.id)}
    )
    return data.validationStamp.properties[0]?.value
}

test('a validation without any history is stuck after the timeout of its stamp', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const tests = await branch.createValidationStamp('TESTS')
    const silver = await branch.createPromotionLevel('SILVER')
    await silver.setAutoPromotionProperty({validationStamps: [tests]})
    await setTimeout(ontrack, tests, 10)
    // No earlier build: no limit to learn, only the timeout
    const build = await branch.createBuild()
    await build.updateCreationTime(new Date(Date.now() - 30 * 60 * 1000))

    await login(page, ontrack)
    const branchPage = new BranchPage(page, branch)
    await branchPage.goTo()

    const cell = page.getByTestId(`validation-expectation-stuck-${build.id}-${tests.id}`)
    await expect(cell).toBeVisible()
    await expect(page.getByTestId(`build-expectation-label-${build.id}`)).toHaveText(/^Stuck · \d+ min$/)

    const card = page.getByTestId(`validation-expectation-card-${build.id}-${tests.id}`)
    await expect(async () => {
        await page.mouse.move(0, 0)
        await cell.hover()
        await expect(card).toBeVisible({timeout: 1000})
    }).toPass()
    await expect(card.getByTestId('validation-run-cell-card-state-limit'))
        .toHaveText('Limit 10 min, the timeout set on the validation stamp')
})

test('the timeout of a validation stamp is set in minutes', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const tests = await branch.createValidationStamp('TESTS')
    await setTimeout(ontrack, tests, 30)

    await login(page, ontrack)
    const validationStampPage = new ValidationStampPage(page, tests)
    await validationStampPage.goTo()
    const properties = await validationStampPage.openProperties()
    const dialog = await properties.editProperty(VALIDATION_TIMEOUT)

    const minutes = dialog.dialog.getByLabel('Timeout (minutes)')
    await expect(minutes).toHaveValue('30')
    await minutes.fill('90')
    await dialog.submit()

    await expect.poll(() => getTimeout(ontrack, tests)).toEqual({minutes: 90})
})
