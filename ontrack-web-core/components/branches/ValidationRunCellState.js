import {Space, Tag, Typography} from "antd";
import TimestampText from "@components/common/TimestampText";
import {
    EXPECTATION_DISPLAY,
    expectationReasonText,
    LIMIT_MIN_BUILDS,
    minutesText,
} from "@components/branches/validationExpectations";

/**
 * State section of the hover card of a validation cell (#2283): why the build is expected to get the
 * validation, how long it has been waiting and the limit after which it is stuck.
 *
 * @param expectation Expectation of the validation for the build (`Build.validationExpectations`), if any
 */
export function StateSection({expectation}) {
    if (!expectation) return null
    const display = EXPECTATION_DISPLAY[expectation.state]
    return (
        <Space orientation="vertical" size={2} style={{width: '100%'}} data-testid="validation-run-cell-card-state">
            <Space size={8}>
                <Tag color={display.color}>{display.label}</Tag>
                <Typography.Text type="secondary">{expectationReasonText(expectation)}</Typography.Text>
            </Space>
            {
                expectation.missedScheduledRuns !== null && expectation.missedScheduledRuns !== undefined ?
                    <>
                        <Typography.Text>
                            {expectation.missedScheduledRuns} missed scheduled run{expectation.missedScheduledRuns === 1 ? '' : 's'} since the last one
                        </Typography.Text>
                        {
                            expectation.nextExpectedRun &&
                            <Typography.Text type="secondary">
                                <TimestampText prefix="Next expected run" value={expectation.nextExpectedRun}/>
                            </Typography.Text>
                        }
                    </> :
                    <>
                        <Typography.Text>Waiting for {minutesText(expectation.elapsedMinutes)}, since the creation of the build</Typography.Text>
                        <Typography.Text type="secondary">
                            {
                                expectation.limitMinutes !== null && expectation.limitMinutes !== undefined ?
                                    `Limit ${minutesText(expectation.limitMinutes)}, learned from ${expectation.limitBuilds} builds` :
                                    `No limit yet (fewer than ${LIMIT_MIN_BUILDS} builds)`
                            }
                        </Typography.Text>
                    </>
            }
        </Space>
    )
}
