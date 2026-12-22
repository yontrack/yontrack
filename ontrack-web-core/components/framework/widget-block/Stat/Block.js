import {Statistic} from "antd";
import {displayText} from "@components/dashboards/view/bindings";
import ViewLink from "@components/dashboards/view/ViewLink";
import Toned from "@components/dashboards/view/tones";

/**
 * `Stat` block: one value, with a title, a unit, a link and a tone.
 */
export default function StatBlock({options}) {
    const {title, value, unit, link, tone} = options
    const text = displayText(value)
    return (
        <Statistic
            title={displayText(title) || undefined}
            value={text}
            // The value is displayed as it is resolved: its format is the one of its binding
            formatter={() => <Toned tone={tone}><ViewLink href={link}>{text}</ViewLink></Toned>}
            suffix={displayText(unit) || undefined}
        />
    )
}
