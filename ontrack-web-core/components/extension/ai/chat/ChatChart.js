import {useState} from "react";
import {useRouter} from "next/router";
import {Alert, Button, Spin, theme, Typography} from "antd";
import {FaCircle, FaSave} from "react-icons/fa";
import ViewRenderer from "@components/dashboards/view/ViewRenderer";
import useWidgetDefinitionResult from "@components/dashboards/configurable/useWidgetDefinitionResult";
import {createDraft} from "@components/dashboards/designer/WidgetDesignerService";
import {chartValues, chartWidgetContent} from "@components/extension/ai/chat/chatModel";

/**
 * A chart of a reply of the chat (#2310): its definition, from the step of its call, run as the
 * viewing user each time the conversation is shown - live data, never what the model saw.
 *
 * The frame has its own loading and error states: a chart which no longer runs - a field gone, an
 * entity deleted, a project the viewer cannot see - shows its error here, the conversation going on.
 *
 * "Save as widget" creates a new draft of the user from the chart and opens the designer on it:
 * the user saves from there, the chat never does.
 *
 * @param item `{id, title, definition}` from `chatItems`
 */
export default function ChatChart({item}) {
    const {token} = theme.useToken()
    const router = useRouter()
    const [saving, setSaving] = useState(false)
    const [refusal, setRefusal] = useState(null)

    const definition = item.definition
    // The query is sent again only when its variables change: `useWidgetDefinitionResult` compares them by value
    const values = chartValues(definition.variables)
    const result = useWidgetDefinitionResult(definition, values)

    const saveAsWidget = async () => {
        setSaving(true)
        setRefusal(null)
        const {definition: draft, refusal} = await createDraft(chartWidgetContent(item))
        if (draft) {
            await router.push(`/core/dashboards/widget-designer/${draft.id}`)
        } else {
            setRefusal(refusal)
            setSaving(false)
        }
    }

    const failure =
        result.status === 'configuration' ? result.problems.join(" ") :
            result.status === 'refused' || result.status === 'error' ? String(result.message) :
                null

    return (
        <div
            data-testid="ai-chat-chart"
            role="figure"
            aria-label={`Chart: ${item.title}`}
            style={{
                border: `1px solid ${token.colorBorderSecondary}`,
                borderRadius: 8,
                padding: 8,
            }}
        >
            <div style={{display: 'flex', alignItems: 'center', gap: 8, marginBottom: 4}}>
                <Typography.Text strong style={{flex: 1}} data-testid="ai-chat-chart-title">{item.title}</Typography.Text>
                <Typography.Text
                    type="secondary"
                    style={{fontSize: '0.8em'}}
                    title="The chart runs its query as you, each time the conversation is shown"
                    data-testid="ai-chat-chart-live"
                >
                    <FaCircle aria-hidden={true} style={{fontSize: '0.6em', color: token.colorSuccess, marginRight: 4}}/>
                    live data
                </Typography.Text>
                <Button
                    type="link"
                    size="small"
                    icon={<FaSave aria-hidden={true}/>}
                    loading={saving}
                    onClick={saveAsWidget}
                    data-testid="ai-chat-chart-save"
                    title="Open the widget designer on a new draft made of this chart"
                >
                    Save as widget
                </Button>
            </div>
            {
                refusal &&
                <Alert type="error" showIcon title={refusal} data-testid="ai-chat-chart-save-refusal" style={{marginBottom: 4}}/>
            }
            {
                failure &&
                <Alert
                    type="warning"
                    showIcon
                    title="This chart cannot be shown"
                    description={failure}
                    data-testid="ai-chat-chart-error"
                />
            }
            {
                result.status === 'loading' && !result.data &&
                <div style={{textAlign: 'center', padding: 16}} data-testid="ai-chat-chart-loading">
                    <Spin size="small"/>
                </div>
            }
            {
                (result.status === 'ok' || (result.status === 'loading' && result.data)) &&
                <ViewRenderer view={{...definition.view, padding: false}} data={result.data} variables={values}/>
            }
        </div>
    )
}
