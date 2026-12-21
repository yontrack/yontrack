import {Form, Input} from "antd";
import {prefixedFormName} from "@components/form/formUtils";

export default function PropertyForm({prefix}) {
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
        </>
    )
}
