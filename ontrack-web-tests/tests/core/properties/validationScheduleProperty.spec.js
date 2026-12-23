import {expect} from "@playwright/test";
import {test} from "../../fixtures/connection";
import {login} from "../login";
import {gql} from "graphql-request";
import {graphQLCall, graphQLCallMutation} from "@ontrack/graphql";
import {ValidationStampPage} from "../validationRuns/validationStamp";

/**
 * The validation schedule form (#2296): which build each run validates, as two cards carrying a
 * timeline, and the optional "Run it by hand" fields for a schedule on the latest build.
 */

const VALIDATION_SCHEDULE = 'general.ValidationSchedulePropertyType'

const setSchedule = async (ontrack, validationStamp, {runsOn, triggerText} = {}) => {
    await graphQLCallMutation(
        ontrack.connection,
        'setValidationStampValidationSchedulePropertyById',
        gql`
            mutation ValidationSchedule($id: Int!, $runsOn: String, $triggerText: String) {
                setValidationStampValidationSchedulePropertyById(input: {
                    id: $id,
                    cron: "0 2 * * *",
                    runsOn: $runsOn,
                    triggerText: $triggerText,
                }) {
                    errors {
                        message
                    }
                }
            }
        `,
        {id: Number(validationStamp.id), runsOn, triggerText}
    )
}

const getSchedule = async (ontrack, validationStamp) => {
    const data = await graphQLCall(
        ontrack.connection,
        gql`
            query ValidationSchedule($id: Int!) {
                validationStamp(id: $id) {
                    validationSchedule {
                        runsOn
                        triggerUrl
                        triggerText
                    }
                }
            }
        `,
        {id: Number(validationStamp.id)}
    )
    return data.validationStamp.validationSchedule
}

const openForm = async (page, ontrack, validationStamp) => {
    await login(page, ontrack)
    const validationStampPage = new ValidationStampPage(page, validationStamp)
    await validationStampPage.goTo()
    const properties = await validationStampPage.openProperties()
    return properties.editProperty(VALIDATION_SCHEDULE)
}

test('the validation schedule form explains each choice with a timeline', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const nightly = await branch.createValidationStamp('NIGHTLY')
    await setSchedule(ontrack, nightly, {runsOn: 'LATEST_BUILD', triggerText: 'gh workflow run nightly.yml'})

    const dialog = await openForm(page, ontrack, nightly)

    await expect(dialog.dialog.getByText('Each run validates')).toBeVisible()

    const underTest = dialog.field('validation-schedule-runs-on-SAME_BUILD')
    await expect(underTest).toContainText('The build under test')
    await expect(underTest).toContainText('When the runs move to a newer build, Yontrack follows it.')
    await expect(underTest.getByRole('img')).toHaveAccessibleName(/runs move to 124/)

    const latest = dialog.field('validation-schedule-runs-on-LATEST_BUILD')
    await expect(latest).toContainText('The latest build of the branch')
    await expect(latest).toContainText('Builds in between are superseded.')
    await expect(latest.getByRole('img')).toHaveAccessibleName(/nightly run at 02:00 validates build 122/)

    // The stored choice is the selected card
    await expect(latest.getByRole('radio')).toBeChecked()
    await expect(underTest.getByRole('radio')).not.toBeChecked()

    // The trigger fields, under their own heading, with the stored value
    const trigger = dialog.field('validation-schedule-trigger')
    await expect(trigger).toContainText('Run it by hand')
    await expect(trigger).toContainText('Shown in the hover card of the validation on the branch page.')
    await expect(trigger.getByLabel('Trigger text')).toHaveValue('gh workflow run nightly.yml')

    // Only for a schedule on the latest build
    await underTest.click()
    await expect(underTest.getByRole('radio')).toBeChecked()
    await expect(trigger).toBeHidden()

    await dialog.cancel()
})

test('a schedule on the build under test can be moved to the latest build, with a trigger URL', async ({page, ontrack}) => {
    const project = await ontrack.createProject()
    const branch = await project.createBranch()
    const soak = await branch.createValidationStamp('SOAK')
    // Stored without runsOn: the build under test
    await setSchedule(ontrack, soak)

    const dialog = await openForm(page, ontrack, soak)

    const underTest = dialog.field('validation-schedule-runs-on-SAME_BUILD')
    await expect(underTest.getByRole('radio')).toBeChecked()
    await expect(dialog.field('validation-schedule-trigger')).toBeHidden()

    await dialog.field('validation-schedule-runs-on-LATEST_BUILD').click()
    const trigger = dialog.field('validation-schedule-trigger')
    await expect(trigger).toBeVisible()
    await trigger.getByLabel('Trigger URL').fill('https://ci.example.com/job/nightly')
    await dialog.submit()

    await expect.poll(() => getSchedule(ontrack, soak)).toEqual({
        runsOn: 'LATEST_BUILD',
        triggerUrl: 'https://ci.example.com/job/nightly',
        triggerText: null,
    })
})
