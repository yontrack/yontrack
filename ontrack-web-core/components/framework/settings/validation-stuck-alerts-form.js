import SettingsForm from "@components/core/admin/settings/SettingsForm";
import {Form, InputNumber, Switch} from "antd";

export default function ValidationStuckAlertsForm({id, ...values}) {
    return (
        <>
            <SettingsForm id={id} values={values}>
                <Form.Item
                    name="enabled"
                    label="Enabled"
                    extra="Posts a validation_stuck event, which notifications can subscribe to, when an expected validation is stuck - by the same rules as the branch page."
                >
                    <Switch/>
                </Form.Item>
                <Form.Item
                    name="activityDays"
                    label="Activity (days)"
                    extra="Only the branches having a build created, a validation run reported or a validation started within this number of days are scanned for stuck validations."
                >
                    <InputNumber min={1} max={365}/>
                </Form.Item>
            </SettingsForm>
        </>
    )
}
