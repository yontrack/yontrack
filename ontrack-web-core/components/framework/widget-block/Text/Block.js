import {Typography} from "antd";
import {displayText} from "@components/dashboards/view/bindings";
import Toned from "@components/dashboards/view/tones";

/**
 * `Text` block: plain text, made of its parts put end to end, in an optional tone. Never HTML,
 * never markdown.
 */
export default function TextBlock({options}) {
    const {content, tone} = options
    const parts = Array.isArray(content) ? content : [content]
    return (
        <Typography.Text style={{whiteSpace: 'pre-wrap'}}>
            <Toned tone={tone}>{parts.map(displayText).join('')}</Toned>
        </Typography.Text>
    )
}
