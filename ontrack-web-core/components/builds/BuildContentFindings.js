import Link from "next/link";
import {gql} from "graphql-request";
import {Space, Typography} from "antd";
import BuildSection from "@components/builds/page/BuildSection";
import ItemList from "@components/common/ItemList";
import {useQuery} from "@components/services/GraphQL";
import {buildFindingsUri, findingUri} from "@components/common/Links";
import FindingSeverityTag from "@components/extension/findings/FindingSeverityTag";
import FindingSeverityCountTag from "@components/extension/findings/FindingSeverityCountTag";
import {FindingStampsCell} from "@components/extension/findings/FindingCells";
import {
    FINDING_SEVERITIES,
    findingsCountText,
    severityCount,
} from "@components/extension/findings/findingsModel";
import {BUILD_FINDINGS_CARD_NEW_SIZE} from "@components/extension/findings/build/buildFindingsModel";
import BuildFindingsSince from "@components/extension/findings/build/BuildFindingsSince";

const gqlBuildFindingsCard = gql`
    query BuildFindingsCard($id: Int!, $size: Int!) {
        build(id: $id) {
            id
            findingsSummary {
                count
                bySeverity {
                    severity
                    count
                }
                newCount
                hasPreviousScans
                previousBuild {
                    id
                    name
                    displayName
                }
            }
            newFindings: findings(filter: {newOnly: true}, offset: 0, size: $size) {
                pageItems {
                    severity
                    finding {
                        id
                        externalId
                        location
                    }
                    observations {
                        validationRun {
                            id
                            validationStamp {
                                id
                                name
                            }
                        }
                    }
                }
            }
        }
    }
`

/**
 * The *Findings* section of the build page (#2299): the findings of the build by severity, and its
 * new findings, the most severe first, with links to the findings page of the build.
 *
 * The page shows it only for a build having a summary of its findings: one which was scanned, for
 * a user granted the view of the findings of its project.
 */
export default function BuildContentFindings({build}) {

    const {data, loading, finished} = useQuery(
        gqlBuildFindingsCard,
        {
            variables: {id: Number(build.id), size: BUILD_FINDINGS_CARD_NEW_SIZE},
            deps: [build.id],
            condition: !!build.id,
            dataFn: data => data.build,
        }
    )

    const summary = data?.findingsSummary
    const newFindings = data?.newFindings?.pageItems ?? []

    return (
        <BuildSection
            id="findings"
            title="Findings"
            count={summary?.count}
            loading={loading || !finished}
        >
            {
                summary &&
                <Space orientation="vertical" size={8} className="ot-line">
                    <Space size={[12, 8]} wrap data-testid="build-findings-counts">
                        <Typography.Text strong data-testid="build-findings-count">
                            {findingsCountText(summary.count)}
                        </Typography.Text>
                        <Space size={4} wrap>
                            {
                                FINDING_SEVERITIES.map(severity =>
                                    <FindingSeverityCountTag
                                        key={severity}
                                        severity={severity}
                                        count={severityCount(summary.bySeverity, severity)}
                                        href={buildFindingsUri(build, {severity})}
                                        testId={`build-findings-count-${severity}`}
                                    />
                                )
                            }
                        </Space>
                    </Space>
                    <Typography.Text data-testid="build-findings-new-count">
                        {
                            summary.newCount > 0 ?
                                <Typography.Text strong>{summary.newCount} new</Typography.Text> :
                                'No new finding'
                        }
                        {' '}
                        <BuildFindingsSince summary={summary}/>
                    </Typography.Text>
                    {
                        newFindings.length > 0 &&
                        <ItemList size="small" data-testid="build-findings-new">
                            {
                                newFindings.map(row =>
                                    <ItemList.Item
                                        key={row.finding.id}
                                        data-testid={`build-findings-new-${row.finding.id}`}
                                    >
                                        <Space size={8} wrap>
                                            <FindingSeverityTag severity={row.severity}/>
                                            <Link href={findingUri(row.finding)}>
                                                <Typography.Text code>{row.finding.externalId}</Typography.Text>
                                            </Link>
                                            {
                                                row.finding.location &&
                                                <Typography.Text type="secondary" style={{wordBreak: 'break-all'}}>
                                                    {row.finding.location}
                                                </Typography.Text>
                                            }
                                            <FindingStampsCell observations={row.observations}/>
                                        </Space>
                                    </ItemList.Item>
                                )
                            }
                        </ItemList>
                    }
                    <Space size={16} wrap>
                        <Link href={buildFindingsUri(build)} data-testid="build-findings-all">
                            See all {summary.count} →
                        </Link>
                        {
                            summary.newCount > 0 &&
                            <Link href={buildFindingsUri(build, {newOnly: true})} data-testid="build-findings-new-link">
                                See the {summary.newCount} new {summary.newCount === 1 ? 'finding' : 'findings'} →
                            </Link>
                        }
                    </Space>
                </Space>
            }
        </BuildSection>
    )
}
