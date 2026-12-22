import {Typography} from "antd";
import {shortValue} from "@components/dashboards/designer/blocks/viewEdit";

/**
 * The value a binding or a dataset resolves to against the result of the preview, shortened.
 *
 * @param id Test ID
 * @param value The value, `undefined` for none
 */
export default function ResolvedValue({id, value}) {
    const text = shortValue(value)
    return (
        <div data-testid={id} style={{fontSize: 12, marginTop: 6}} aria-live="polite">
            <Typography.Text type="secondary">→ </Typography.Text>
            {
                text === null
                    ? <Typography.Text type="secondary" italic>No value</Typography.Text>
                    : <Typography.Text code style={{wordBreak: 'break-all'}}>{text}</Typography.Text>
            }
        </div>
    )
}
