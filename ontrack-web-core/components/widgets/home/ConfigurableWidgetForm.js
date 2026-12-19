import {useContext} from "react";
import {Form, Typography} from "antd";
import {DashboardWidgetCellContext} from "@components/dashboards/DashboardWidgetCellContextProvider";
import LoadingContainer from "@components/common/LoadingContainer";
import useWidgetDefinition from "@components/dashboards/configurable/useWidgetDefinition";
import WidgetVariableInput from "@components/dashboards/configurable/WidgetVariableInput";
import {formValue, storedValue, validateVariableValue} from "@components/dashboards/configurable/configurableWidget";
import {
    WidgetDefinitionError,
    WidgetDefinitionUnavailable,
} from "@components/dashboards/configurable/ConfigurableWidgetNotice";

/**
 * Edition of the configuration of the configurable widget: one input per variable of its
 * definition, by type. The definition itself is not changed here.
 *
 * @param definition ID of the widget definition
 * @param variables Values of the variables of the definition, by name
 */
export default function ConfigurableWidgetForm({definition, variables}) {

    const {widgetEditionForm, onReceivingValuesHandler} = useContext(DashboardWidgetCellContext)

    const {definition: loadedDefinition, loading, error} = useWidgetDefinition(definition)

    // The configuration is the definition and one value per variable it declares now: the value
    // of a variable which was removed is dropped. Without the definition, nothing changes.
    onReceivingValuesHandler((values) => {
        if (!loadedDefinition) return {definition, variables}
        const stored = {}
        loadedDefinition.variables.forEach(variable => {
            stored[variable.name] = storedValue(variable, values.variables?.[variable.name])
        })
        return {definition, variables: stored}
    })

    if (error) return <WidgetDefinitionError error={error}/>
    if (loading) return <LoadingContainer loading={true}/>
    if (!loadedDefinition) return <WidgetDefinitionUnavailable/>

    return (
        <Form
            layout="vertical"
            form={widgetEditionForm}
        >
            {
                loadedDefinition.description &&
                <Typography.Paragraph type="secondary">{loadedDefinition.description}</Typography.Paragraph>
            }
            {
                loadedDefinition.variables.length === 0 &&
                <Typography.Text type="secondary">
                    This widget has no variable: no configuration is needed.
                </Typography.Text>
            }
            {
                loadedDefinition.variables.map(variable =>
                    <Form.Item
                        key={variable.name}
                        name={["variables", variable.name]}
                        label={variable.label || variable.name}
                        initialValue={formValue(variable, variables)}
                        required={variable.required}
                        rules={[
                            {
                                validator: (_, value) => {
                                    const message = validateVariableValue(variable, value)
                                    return message ? Promise.reject(new Error(message)) : Promise.resolve()
                                },
                            },
                        ]}
                    >
                        <WidgetVariableInput variable={variable}/>
                    </Form.Item>
                )
            }
        </Form>
    )
}
