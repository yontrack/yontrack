import {Col, Form, Input, Radio, Row, theme, Typography} from "antd";
import {prefixedFormName} from "@components/form/formUtils";
import {
    BuildUnderTestTimeline,
    LatestBuildTimeline
} from "@components/framework/properties/general.ValidationSchedulePropertyType/ValidationScheduleTimelines";

/**
 * Which build each scheduled run validates (#2284), one card per choice, each with its timeline (#2296).
 */
const RUNS_ON = [
    {
        value: 'SAME_BUILD',
        title: 'The build under test',
        description: 'Every run checks the build currently deployed, such as a soak test every 15 minutes on the canary. When the runs move to a newer build, Yontrack follows it.',
        Timeline: BuildUnderTestTimeline,
    },
    {
        value: 'LATEST_BUILD',
        title: 'The latest build of the branch',
        description: 'Each run checks the build which is the latest when it starts, such as a nightly job. Builds in between are superseded.',
        Timeline: LatestBuildTimeline,
    },
]

function RunsOnCard({option, selected}) {
    const {token} = theme.useToken()
    const {value, title, description, Timeline} = option
    return (
        <div
            data-testid={`validation-schedule-runs-on-${value}`}
            style={{
                height: '100%',
                border: `1px solid ${selected ? token.colorPrimary : token.colorBorder}`,
                background: selected ? token.colorPrimaryBg : undefined,
                borderRadius: token.borderRadiusLG,
                transition: 'border-color .2s, background .2s',
            }}
        >
            {/* The whole card is the label of the radio: a click anywhere on it, timeline included, selects it */}
            <Radio
                value={value}
                style={{alignItems: 'flex-start', width: '100%', height: '100%', margin: 0, padding: token.padding}}
                styles={{icon: {alignSelf: 'flex-start', marginTop: 3}, label: {flex: 1, minWidth: 0}}}
            >
                <Typography.Text strong>{title}</Typography.Text>
                <Typography.Paragraph type="secondary" style={{margin: '4px 0 12px'}}>{description}</Typography.Paragraph>
                <Timeline/>
            </Radio>
        </div>
    )
}

export default function PropertyForm({prefix}) {
    const {token} = theme.useToken()
    const runsOnName = prefixedFormName(prefix, "runsOn")
    return (
        <>
            <Form.Item
                label="Cron"
                extra="When runs are expected: 5 fields (minute, hour, day of month, month, day of week) such as */15 * * * *, 6 fields (seconds first), or a macro such as @daily."
                name={prefixedFormName(prefix, "cron")}
                rules={[{required: true, message: 'Cron is required.'}]}
            >
                <Input placeholder="*/15 * * * *"/>
            </Form.Item>
            <Form.Item
                label="Time zone"
                extra="Time zone in which the cron is evaluated, such as Europe/Brussels. UTC when empty."
                name={prefixedFormName(prefix, "timeZone")}
            >
                <Input placeholder="UTC"/>
            </Form.Item>
            <Form.Item noStyle dependencies={[runsOnName]}>
                {({getFieldValue}) => {
                    // A schedule stored before #2284 has no value: the build under test
                    const runsOn = getFieldValue(runsOnName) ?? 'SAME_BUILD'
                    return <>
                        <Form.Item
                            label="Each run validates"
                            name={runsOnName}
                            initialValue="SAME_BUILD"
                            getValueProps={value => ({value: value ?? 'SAME_BUILD'})}
                        >
                            <Radio.Group style={{width: '100%'}}>
                                <Row gutter={[16, 16]}>
                                    {RUNS_ON.map(option =>
                                        <Col key={option.value} xs={24} md={12}>
                                            <RunsOnCard option={option} selected={runsOn === option.value}/>
                                        </Col>
                                    )}
                                </Row>
                            </Radio.Group>
                        </Form.Item>
                        {
                            runsOn === 'LATEST_BUILD' &&
                            <div
                                data-testid="validation-schedule-trigger"
                                style={{
                                    borderLeft: `3px solid ${token.colorPrimary}`,
                                    paddingLeft: token.padding,
                                    marginBottom: token.marginLG,
                                }}
                            >
                                <Typography.Text strong>Run it by hand</Typography.Text>
                                <Typography.Text type="secondary"> — optional</Typography.Text>
                                <Typography.Paragraph type="secondary" style={{margin: '4px 0 16px'}}>
                                    When someone needs the result before the next scheduled run. Shown in the hover
                                    card of the validation on the branch page.
                                </Typography.Paragraph>
                                <Row gutter={16}>
                                    <Col xs={24} md={12}>
                                        <Form.Item
                                            label="Trigger URL"
                                            extra="Link to the CI job, shown as “Open the job”."
                                            name={prefixedFormName(prefix, "triggerUrl")}
                                        >
                                            <Input placeholder="https://"/>
                                        </Form.Item>
                                    </Col>
                                    <Col xs={24} md={12}>
                                        <Form.Item
                                            label="Trigger text"
                                            extra="Command to start a run, shown with a copy button."
                                            name={prefixedFormName(prefix, "triggerText")}
                                        >
                                            <Input placeholder="gh workflow run nightly.yml"/>
                                        </Form.Item>
                                    </Col>
                                </Row>
                            </div>
                        }
                    </>
                }}
            </Form.Item>
        </>
    )
}
