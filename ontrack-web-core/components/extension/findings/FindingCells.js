import Link from "next/link";
import {Space, Tag, Typography} from "antd";
import {findingUri, validationRunUri} from "@components/common/Links";
import FindingSeverityTag from "@components/extension/findings/FindingSeverityTag";
import {FindingAcceptanceTag} from "@components/extension/findings/finding/FindingAcceptance";
import {sortedComponents} from "@components/extension/findings/findingsModel";

/**
 * The cells of the tables listing what scans observed of findings: the findings of one scan
 * (`ValidationRunFindings`), the consolidated findings of a build (`BuildFindingsTable`) and, for
 * the components, the findings of a project (`ProjectFindingsTable`).
 */

/**
 * The severity as observed, with the severity the scanner reported in a tooltip.
 */
export function FindingSeverityCell({severity, rawSeverity}) {
    return (
        <span title={rawSeverity ? `Reported as ${rawSeverity}` : undefined}>
            <FindingSeverityTag severity={severity}/>
        </span>
    )
}

/**
 * The external ID of a finding, linking to its page, and its title, with a `new` tag when the
 * finding is new.
 */
export function FindingIdentityCell({finding, isNew = false}) {
    return (
        <Space orientation="vertical" size={0}>
            <Space size={4}>
                <Link href={findingUri(finding)}>
                    <Typography.Text code>{finding.externalId}</Typography.Text>
                </Link>
                {isNew && <Tag color="processing" data-testid={`finding-new-${finding.id}`}>new</Tag>}
            </Space>
            <Typography.Text type="secondary">{finding.title}</Typography.Text>
        </Space>
    )
}

/**
 * Where a finding is: a package, a file, a URL.
 */
export function FindingLocationCell({location}) {
    return location ?
        <Typography.Text code style={{wordBreak: 'break-all'}}>{location}</Typography.Text> :
        <Typography.Text type="secondary">None</Typography.Text>
}

/**
 * The installed version and the version fixing the finding, as observed.
 */
export function FindingVersionsCell({installedVersion, fixedVersion}) {
    return (
        <Space orientation="vertical" size={0}>
            {
                installedVersion ?
                    <Typography.Text code>{installedVersion}</Typography.Text> :
                    <Typography.Text type="secondary">-</Typography.Text>
            }
            {
                fixedVersion ?
                    <Typography.Text code>{fixedVersion}</Typography.Text> :
                    <Typography.Text type="secondary">No fix known</Typography.Text>
            }
        </Space>
    )
}

/**
 * The acceptance of a finding, as observed.
 */
export function FindingAcceptanceCell({acceptance}) {
    return acceptance ?
        <FindingAcceptanceTag acceptance={acceptance}/> :
        <Typography.Text type="secondary">None</Typography.Text>
}

/**
 * The stamps which reported a finding, each linking to its run.
 *
 * @param observations `FindingObservation`s, each with its `validationRun` and its stamp
 */
export function FindingStampsCell({observations = []}) {
    return (
        <Space size={4} wrap>
            {
                observations.map(({validationRun}) =>
                    <Tag key={validationRun.id}>
                        <Link href={validationRunUri(validationRun)}>{validationRun.validationStamp.name}</Link>
                    </Tag>
                )
            }
        </Space>
    )
}

/**
 * The components of the scans which observed a finding, sorted, `—` when none was tagged.
 *
 * @param components `Finding.components` or `BuildFinding.components`
 */
export function FindingComponentsCell({components = []}) {
    const sorted = sortedComponents(components)
    return sorted.length > 0 ?
        <Space size={4} wrap data-testid="finding-components">
            {sorted.map(component => <Tag key={component}>{component}</Tag>)}
        </Space> :
        <Typography.Text type="secondary" data-testid="finding-components">—</Typography.Text>
}
