import {useState} from "react";
import {Card, Space, Switch, Typography} from "antd";
import LoadingContainer from "@components/common/LoadingContainer";
import JsonDisplay from "@components/common/JsonDisplay";
import ViewRenderer from "@components/dashboards/view/ViewRenderer";
import WidgetVariableInput from "@components/dashboards/configurable/WidgetVariableInput";
import ConfigurableWidgetNotice from "@components/dashboards/configurable/ConfigurableWidgetNotice";
import useWidgetDefinitionResult from "@components/dashboards/configurable/useWidgetDefinitionResult";
import {entityParts, storedValue} from "@components/dashboards/configurable/configurableWidget";
import {previewVariables, sampleValues} from "@components/dashboards/designer/widgetDesignerModel";

/**
 * The preview of the designer: the widget as it will appear on a dashboard, for sample values of
 * its variables.
 *
 * The query runs as the current user, the way it does in a dashboard cell
 * (`useWidgetDefinitionResult`), and its result goes to the same renderer. The raw result can be
 * shown under the widget.
 *
 * @param name Name of the definition, the title of the widget
 * @param query GraphQL query
 * @param variables Variables of the definition
 * @param view View, as an object
 * @param idPrefix Prefix of the IDs and test IDs of the preview: another one for each preview of a
 * page, a proposal of the assistant having its own beside the one of the designer
 */
export default function WidgetDesignerPreview({name, query, variables, view, idPrefix = "widget-designer-preview"}) {

    // What the author entered, by name of variable: a value which no longer fits is dropped
    const [entered, setEntered] = useState({})
    const [raw, setRaw] = useState(false)

    const declared = previewVariables(variables)
    const values = sampleValues(declared, entered)

    const result = useWidgetDefinitionResult({query, variables: declared}, values)

    return (
        <Space orientation="vertical" style={{width: '100%'}} data-testid={idPrefix}>
            {
                declared.length > 0 &&
                <Card size="small" title="Sample values" data-testid={`${idPrefix}-values`}>
                    <Space orientation="vertical" style={{width: '100%'}}>
                        {
                            declared.map(variable => {
                                const id = `${idPrefix}-sample-${variable.name}`
                                return (
                                    <Space key={variable.name} orientation="vertical" size={2} style={{width: '100%'}}>
                                        <Typography.Text type="secondary">
                                            <label htmlFor={id}>{variable.label}</label>
                                            {variable.required && " (required)"}
                                        </Typography.Text>
                                        <WidgetVariableInput
                                            id={id}
                                            variable={variable}
                                            // An entity being selected is not a value yet: what was entered is shown
                                            value={(entityParts(variable.type) ? entered[variable.name] : undefined) ?? values[variable.name] ?? undefined}
                                            onChange={value => setEntered(previous => ({
                                                ...previous,
                                                [variable.name]: entityParts(variable.type) ? value : storedValue(variable, value),
                                            }))}
                                        />
                                    </Space>
                                )
                            })
                        }
                    </Space>
                </Card>
            }
            <Card
                size="small"
                title={name || "Widget"}
                data-testid={`${idPrefix}-widget`}
                // As the cell of a dashboard, the card pads nothing: the view and the notices do
                styles={{body: {padding: 0}}}
                extra={
                    <Space size={8}>
                        <label htmlFor={`${idPrefix}-raw`}>Raw result</label>
                        <Switch
                            id={`${idPrefix}-raw`}
                            data-testid={`${idPrefix}-raw`}
                            size="small"
                            checked={raw}
                            onChange={setRaw}
                        />
                    </Space>
                }
            >
                {
                    result.status === 'configuration' &&
                    <ConfigurableWidgetNotice
                        id={`${idPrefix}-values-notice`}
                        type="info"
                        title="The preview needs sample values."
                        problems={result.problems}
                    />
                }
                {
                    result.status === 'refused' &&
                    <ConfigurableWidgetNotice
                        id={`${idPrefix}-refused`}
                        type="error"
                        title="The query was not run."
                        description={result.message}
                    />
                }
                {
                    result.status === 'error' &&
                    <ConfigurableWidgetNotice
                        id={`${idPrefix}-error`}
                        type="error"
                        title="The query failed."
                        description={result.message}
                    />
                }
                {
                    (result.status === 'ok' || result.status === 'loading') &&
                    <LoadingContainer loading={result.status === 'loading'}>
                        <ViewRenderer view={view} data={result.data}/>
                    </LoadingContainer>
                }
            </Card>
            {
                raw &&
                <Card size="small" title="Raw result" data-testid={`${idPrefix}-raw-result`}>
                    {
                        result.data
                            ? <JsonDisplay value={JSON.stringify(result.data, null, 2)} height="20em"/>
                            : <Typography.Text type="secondary">The query has no result.</Typography.Text>
                    }
                </Card>
            }
        </Space>
    )
}
