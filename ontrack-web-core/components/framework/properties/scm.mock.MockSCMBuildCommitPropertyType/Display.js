import {Typography} from "antd";

/**
 * Commit of a build in the mock SCM, shown like a git commit (#2307).
 */
export default function Display({property}) {
    return (
        <Typography.Text code copyable>{property.value?.id}</Typography.Text>
    )
}
