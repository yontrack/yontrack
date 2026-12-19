import {Statistic} from "antd";
import {displayText} from "@components/dashboards/view/bindings";
import ViewLink from "@components/dashboards/view/ViewLink";

/**
 * `Stat` block: one value, with a title, a unit and a link.
 */
export default function StatBlock({options}) {
    const {title, value, unit, link} = options
    const text = displayText(value)
    return (
        <Statistic
            title={displayText(title) || undefined}
            value={text}
            // The value is displayed as it is resolved: its format is the one of its binding
            formatter={() => <ViewLink href={link}>{text}</ViewLink>}
            suffix={displayText(unit) || undefined}
        />
    )
}
