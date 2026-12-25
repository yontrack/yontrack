import {Form, InputNumber} from "antd";
import {prefixedFormName} from "@components/form/formUtils";

/**
 * Explicit timeout of a validation stamp (#2292), in minutes.
 */
export default function PropertyForm({prefix}) {
    return (
        <Form.Item
            label="Timeout (minutes)"
            extra="A validation which has not reported after this time is stuck, whatever its history. Timed from its start when its pipeline reports one, from the creation of the build otherwise, and from the scheduled run for a validation scheduled on the latest build."
            name={prefixedFormName(prefix, "minutes")}
            rules={[{required: true, message: 'Timeout is required.'}]}
        >
            <InputNumber min={1} precision={0} suffix="min" style={{width: 200}}/>
        </Form.Item>
    )
}
