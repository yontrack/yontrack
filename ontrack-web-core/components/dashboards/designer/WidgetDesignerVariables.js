import {Button, Card, Checkbox, Col, Input, Row, Select, Space, Typography} from "antd";
import {FaPlus, FaTrashAlt} from "react-icons/fa";
import WidgetVariableInput from "@components/dashboards/configurable/WidgetVariableInput";
import {entityParts, storedValue} from "@components/dashboards/configurable/configurableWidget";
import {newVariable, VARIABLE_TYPES, withVariableType} from "@components/dashboards/designer/widgetDesignerModel";

const TARGET_LABELS = {
    project: "Query variable for the project",
    branch: "Query variable for the branch",
    name: "Query variable for the name",
}

function Field({label, id, span = 12, children}) {
    return (
        <Col span={span}>
            <Space orientation="vertical" size={2} style={{width: '100%'}}>
                <Typography.Text type="secondary">
                    <label htmlFor={id}>{label}</label>
                </Typography.Text>
                {children}
            </Space>
        </Col>
    )
}

/**
 * The variables of a definition, as the author declares them: name, label, type, required,
 * default and - for a choice - the choices. An entity also says which variables of the query
 * receive each part of its value.
 *
 * @param variables Variables of the content
 * @param onChange Called with the new list
 */
export default function WidgetDesignerVariables({variables, onChange}) {

    const change = (index, changed) =>
        onChange(variables.map((variable, i) => i === index ? changed : variable))

    return (
        <Space orientation="vertical" style={{width: '100%'}}>
            {
                variables.length === 0 &&
                <Typography.Text type="secondary">
                    This definition has no variable: its query runs as it is on every dashboard.
                </Typography.Text>
            }
            {
                variables.map((variable, index) => {
                    const id = `widget-designer-variable-${index}`
                    const parts = entityParts(variable.type)
                    return (
                        <Card
                            key={index}
                            size="small"
                            data-testid={id}
                            title={variable.label || variable.name || `Variable ${index + 1}`}
                            extra={
                                <Button
                                    type="text"
                                    danger={true}
                                    icon={<FaTrashAlt aria-hidden={true}/>}
                                    title={`Remove the variable ${variable.name}`}
                                    aria-label={`Remove the variable ${variable.name}`}
                                    data-testid={`${id}-remove`}
                                    onClick={() => onChange(variables.filter((_, i) => i !== index))}
                                />
                            }
                        >
                            <Row gutter={[12, 12]}>
                                <Field label="Name" id={`${id}-name`}>
                                    <Input
                                        id={`${id}-name`}
                                        data-testid={`${id}-name`}
                                        value={variable.name}
                                        onChange={e => change(index, {...variable, name: e.target.value})}
                                    />
                                </Field>
                                <Field label="Label" id={`${id}-label`}>
                                    <Input
                                        id={`${id}-label`}
                                        data-testid={`${id}-label`}
                                        value={variable.label}
                                        onChange={e => change(index, {...variable, label: e.target.value})}
                                    />
                                </Field>
                                <Field label="Type" id={`${id}-type`}>
                                    <Select
                                        id={`${id}-type`}
                                        data-testid={`${id}-type`}
                                        value={variable.type}
                                        options={VARIABLE_TYPES}
                                        onChange={type => change(index, withVariableType(variable, type))}
                                        style={{width: '100%'}}
                                    />
                                </Field>
                                <Field label="Value" id={`${id}-required`}>
                                    <Checkbox
                                        id={`${id}-required`}
                                        data-testid={`${id}-required`}
                                        checked={variable.required === true}
                                        onChange={e => change(index, {...variable, required: e.target.checked})}
                                    >
                                        Required
                                    </Checkbox>
                                </Field>
                                {
                                    variable.type === 'CHOICE' &&
                                    <Field label="Choices" id={`${id}-choices`} span={24}>
                                        <Select
                                            id={`${id}-choices`}
                                            data-testid={`${id}-choices`}
                                            mode="tags"
                                            value={variable.choices ?? []}
                                            onChange={choices => change(index, {
                                                ...variable,
                                                choices,
                                                // The default is one of the choices
                                                default: choices.includes(variable.default) ? variable.default : null,
                                            })}
                                            placeholder="Type a choice and press Enter"
                                            open={false}
                                            style={{width: '100%'}}
                                        />
                                    </Field>
                                }
                                {
                                    parts && parts.map(part =>
                                        <Field key={part} label={TARGET_LABELS[part]} id={`${id}-target-${part}`} span={8}>
                                            <Input
                                                id={`${id}-target-${part}`}
                                                data-testid={`${id}-target-${part}`}
                                                value={variable.targets?.[part] ?? ""}
                                                onChange={e => change(index, {
                                                    ...variable,
                                                    targets: {
                                                        project: null,
                                                        branch: null,
                                                        name: null,
                                                        ...variable.targets,
                                                        [part]: e.target.value || null,
                                                    },
                                                })}
                                            />
                                        </Field>
                                    )
                                }
                                <Field label="Default value" id={`${id}-default`} span={24}>
                                    <div data-testid={`${id}-default`}>
                                        <WidgetVariableInput
                                            id={`${id}-default`}
                                            // A choice can always go back to no default
                                            variable={{...variable, required: false}}
                                            value={variable.default ?? undefined}
                                            onChange={value => change(index, {
                                                ...variable,
                                                // An entity being selected is kept as it is: the
                                                // validation tells when it is not complete
                                                default: parts ? (value ?? null) : storedValue(variable, value),
                                            })}
                                        />
                                    </div>
                                </Field>
                            </Row>
                        </Card>
                    )
                })
            }
            <Button
                icon={<FaPlus aria-hidden={true}/>}
                data-testid="widget-designer-variable-add"
                onClick={() => onChange([...variables, newVariable(variables)])}
            >
                Add a variable
            </Button>
        </Space>
    )
}
