import {Form, Select, Space} from "antd";
import {
    componentSelectValue,
    FINDING_KINDS,
    FINDING_SEVERITIES,
    FINDING_STATES,
    findingComponentOptions,
    kindName,
    severityName,
    stateName,
} from "@components/extension/findings/findingsModel";

export function FilterSelect({label, field, value, options, onChange}) {
    return (
        <Form.Item label={label} style={{marginBottom: 0}}>
            <Select
                data-testid={`findings-filter-${field}`}
                aria-label={label}
                value={value}
                onChange={(newValue) => onChange(field, newValue)}
                allowClear={true}
                placeholder="Any"
                options={options}
                style={{minWidth: '10em'}}
                popupMatchSelectWidth={false}
            />
        </Form.Item>
    )
}

/**
 * The *Component* criterion of a filter of findings: the components of the project, and *No
 * component*. Hidden when the project has no tagged scan, unless the filter is on a component.
 *
 * @param filter Filter of the findings, with its `component` and `noComponent`
 * @param components `Project.findingComponents`
 * @param onChange Called with `component` and a name, `NO_COMPONENT` or nothing — see
 * `updateFindingsFilter`
 */
export function ComponentFilterSelect({filter, components = [], onChange}) {
    const options = findingComponentOptions(components, filter)
    if (options.length === 0) return null
    return (
        <FilterSelect
            label="Component"
            field="component"
            value={componentSelectValue(filter)}
            options={options}
            onChange={onChange}
        />
    )
}

/**
 * The filter of the findings of a project: severity, state, branch, scanner, kind and component.
 *
 * The branches, the scanners and the components to choose from are the ones the findings of the
 * project know of.
 */
export default function ProjectFindingsFilter({filter, branches = [], scanners = [], components = [], onChange}) {
    return (
        <Space wrap size={16} data-testid="findings-filter">
            <FilterSelect
                label="Severity"
                field="severity"
                value={filter.severity}
                options={FINDING_SEVERITIES.map(it => ({value: it, label: severityName(it)}))}
                onChange={onChange}
            />
            <FilterSelect
                label="State"
                field="state"
                value={filter.state}
                options={FINDING_STATES.map(it => ({value: it, label: stateName(it)}))}
                onChange={onChange}
            />
            <FilterSelect
                label="Branch"
                field="branch"
                value={filter.branch}
                options={branches.map(it => ({value: it, label: it}))}
                onChange={onChange}
            />
            <FilterSelect
                label="Scanner"
                field="scanner"
                value={filter.scanner}
                options={scanners.map(it => ({value: it, label: it}))}
                onChange={onChange}
            />
            <FilterSelect
                label="Kind"
                field="kind"
                value={filter.kind}
                options={FINDING_KINDS.map(it => ({value: it, label: kindName(it)}))}
                onChange={onChange}
            />
            <ComponentFilterSelect filter={filter} components={components} onChange={onChange}/>
        </Space>
    )
}
