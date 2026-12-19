import {Alert} from "antd";

/**
 * What is displayed in place of a block which failed: the other blocks of the view are not
 * affected.
 */
export default function BlockError({type}) {
    return (
        <Alert
            data-testid="view-block-error"
            type="error"
            showIcon
            title={`The block ${type} cannot be displayed.`}
        />
    )
}
