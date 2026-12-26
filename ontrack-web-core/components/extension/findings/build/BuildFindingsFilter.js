import {Checkbox, Form, Space} from "antd";
import {
    FINDING_KINDS,
    FINDING_SEVERITIES,
    kindName,
    severityName,
} from "@components/extension/findings/findingsModel";
import {
    ComponentFilterSelect,
    FilterSelect,
} from "@components/extension/findings/project/ProjectFindingsFilter";

/**
 * The filter of the findings of a build: severity, kind, scanner, stamp, component and *New only*.
 *
 * The scanners and the components to choose from are the ones the findings of the project know
 * of, the stamps the `security-findings` stamps which scanned the build.
 *
 * @param filter `BuildFindingFilter`
 * @param scanners Names of the scanners
 * @param stamps Names of the stamps
 * @param components `Project.findingComponents`, the select being hidden when there are none
 * @param onChange Called with the field and its new value
 */
export default function BuildFindingsFilter({filter, scanners = [], stamps = [], components = [], onChange}) {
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
                label="Kind"
                field="kind"
                value={filter.kind}
                options={FINDING_KINDS.map(it => ({value: it, label: kindName(it)}))}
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
                label="Stamp"
                field="validationStamp"
                value={filter.validationStamp}
                options={stamps.map(it => ({value: it, label: it}))}
                onChange={onChange}
            />
            <ComponentFilterSelect filter={filter} components={components} onChange={onChange}/>
            <Form.Item style={{marginBottom: 0}}>
                <Checkbox
                    data-testid="findings-filter-newOnly"
                    checked={!!filter.newOnly}
                    onChange={(e) => onChange('newOnly', e.target.checked || undefined)}
                >
                    New only
                </Checkbox>
            </Form.Item>
        </Space>
    )
}
