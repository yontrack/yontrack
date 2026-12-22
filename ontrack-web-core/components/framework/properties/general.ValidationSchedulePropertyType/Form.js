import {Form, Input, Radio} from "antd";
import {prefixedFormName} from "@components/form/formUtils";

export default function PropertyForm({prefix}) {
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
            {/* Which build each scheduled run validates (#2284) */}
            <Form.Item
                label="Runs on"
                name={runsOnName}
                initialValue="SAME_BUILD"
                // A schedule stored before #2284 has no value: the same build
                getValueProps={value => ({value: value ?? 'SAME_BUILD'})}
                extra="The latest build of the branch for a validation which only runs in a scheduled job, such as a nightly one."
            >
                <Radio.Group>
                    <Radio value="SAME_BUILD">Same build, again and again</Radio>
                    <Radio value="LATEST_BUILD">Latest build of the branch</Radio>
                </Radio.Group>
            </Form.Item>
            <Form.Item noStyle dependencies={[runsOnName]}>
                {({getFieldValue}) => getFieldValue(runsOnName) === 'LATEST_BUILD' && <>
                    <Form.Item
                        label="Trigger URL"
                        extra="Link to the job running the validation, to trigger it by hand."
                        name={prefixedFormName(prefix, "triggerUrl")}
                    >
                        <Input placeholder="https://"/>
                    </Form.Item>
                    <Form.Item
                        label="Trigger text"
                        extra="How to trigger the validation by hand, such as a command."
                        name={prefixedFormName(prefix, "triggerText")}
                    >
                        <Input placeholder="gh workflow run nightly.yml"/>
                    </Form.Item>
                </>}
            </Form.Item>
        </>
    )
}
