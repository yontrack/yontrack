import {Alert} from "antd";
import {displayText} from "@components/dashboards/view/bindings";

/**
 * Placeholder of a block whose type this instance does not know: the definition was imported, or
 * the extension which brought the block was removed. The rest of the view is displayed.
 */
export default function UnknownBlock({type}) {
    return (
        <Alert
            data-testid="view-block-unknown"
            type="warning"
            showIcon
            title={`Unknown block: ${displayText(type) || "no type"}`}
        />
    )
}
