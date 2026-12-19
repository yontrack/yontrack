import {Typography} from "antd";
import {displayText} from "@components/dashboards/view/bindings";

/**
 * `Text` block: plain text, made of its parts put end to end. Never HTML, never markdown.
 */
export default function TextBlock({options}) {
    const {content} = options
    const parts = Array.isArray(content) ? content : [content]
    return (
        <Typography.Text style={{whiteSpace: 'pre-wrap'}}>
            {parts.map(displayText).join('')}
        </Typography.Text>
    )
}
