import {Typography} from "antd";
import {minutesText} from "@components/branches/validationExpectations";

/**
 * Explicit timeout of a validation stamp (#2292).
 */
export default function Display({property}) {
    const minutes = property.value?.minutes
    if (!minutes) return null
    return (
        <Typography.Text data-testid="validation-timeout-display">
            Stuck after {minutesText(minutes)} without a result
        </Typography.Text>
    )
}
