import {useState} from "react";
import Link from "next/link";
import {useRouter} from "next/router";
import Head from "next/head";
import {gql} from "graphql-request";
import {Alert, Space, Tag, Typography} from "antd";
import {FaShieldAlt} from "react-icons/fa";
import MainPage from "@components/layouts/MainPage";
import {CloseCommand, Command} from "@components/common/Commands";
import {
    buildFindingsExportUri,
    buildFindingsUri,
    buildUri,
    projectFindingsUri,
    validationRunUri,
} from "@components/common/Links";
import {subBuildTitle} from "@components/common/Titles";
import {downToBuildBreadcrumbs} from "@components/common/Breadcrumbs";
import {useQuery} from "@components/services/GraphQL";
import FindingSeverityCountTag from "@components/extension/findings/FindingSeverityCountTag";
import {
    FINDING_SEVERITIES,
    findingsCountText,
    severityCount,
    updateFindingsFilter,
} from "@components/extension/findings/findingsModel";
import {
    buildFindingsFilterFromQuery,
    buildFindingsFilterToQuery,
    buildFindingsScanners,
    buildFindingsStamps,
    findingsBuildName,
} from "@components/extension/findings/build/buildFindingsModel";
import BuildFindingsFilter from "@components/extension/findings/build/BuildFindingsFilter";
import BuildFindingsSince from "@components/extension/findings/build/BuildFindingsSince";
import BuildFindingsTable from "@components/extension/findings/build/BuildFindingsTable";
import FindingsExportButton from "@components/extension/findings/FindingsExportButton";

const DEFAULT_PAGE_SIZE = 20

/**
 * The summary of the findings of a build: their number, by severity, the new ones, and the stamps
 * which scanned the build, each linking to its run.
 */
function BuildFindingsSummary({build, summary}) {
    return (
        <Space orientation="vertical" size={8} data-testid="build-findings-summary">
            <Space size={[12, 8]} wrap>
                <Typography.Text strong data-testid="build-findings-summary-count">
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
                                testId={`build-findings-summary-${severity}`}
                            />
                        )
                    }
                </Space>
                <Typography.Text data-testid="build-findings-summary-new">
                    {
                        summary.newCount > 0 ?
                            <Link href={buildFindingsUri(build, {newOnly: true})}>{summary.newCount} new</Link> :
                            'No new finding'
                    }
                    {' '}
                    <BuildFindingsSince summary={summary}/>
                </Typography.Text>
            </Space>
            <Space size={4} wrap data-testid="build-findings-summary-scans">
                <Typography.Text type="secondary">Scanned by</Typography.Text>
                {
                    (summary.scans ?? []).map(run =>
                        <Tag key={run.id}>
                            <Link href={validationRunUri(run)}>{run.validationStamp.name}</Link>
                        </Tag>
                    )
                }
            </Space>
        </Space>
    )
}

/**
 * The findings page of a build (#2299): the consolidated findings of the latest run of each of its
 * `security-findings` stamps, one row per finding, filtered by severity, kind, scanner, stamp,
 * component and newness.
 *
 * The filter lives in the query of the URL — see `buildFindingsUri` — so that the *Findings*
 * section of the build page can link to its counts and to the new findings, and a filtered list can
 * be shared.
 */
export default function BuildFindingsView({id}) {

    const router = useRouter()
    const filter = buildFindingsFilterFromQuery(router.query)
    const listKey = JSON.stringify(filter)

    // Back to the first page when the filter changes: kept together with the filter it was chosen
    // for, rather than reset by an effect
    const [pagination, setPagination] = useState({listKey, current: 1, pageSize: DEFAULT_PAGE_SIZE})
    const current = pagination.listKey === listKey ? pagination.current : 1
    const pageSize = pagination.pageSize

    const {data: build, loading: buildLoading, finished: buildFinished, error: buildError} = useQuery(
        gql`
            query BuildFindingsBuild($id: Int!) {
                build(id: $id) {
                    id
                    name
                    displayName
                    branch {
                        id
                        name
                        project {
                            id
                            name
                            findingComponents
                            findingsSummary {
                                scanners
                            }
                        }
                    }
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
                        scans {
                            id
                            validationStamp {
                                id
                                name
                            }
                        }
                    }
                }
            }
        `,
        {
            variables: {id},
            deps: [id],
            condition: !!id,
            dataFn: data => data.build,
        }
    )

    const summary = build?.findingsSummary

    const {data: page, loading, error} = useQuery(
        gql`
            query BuildFindings($id: Int!, $filter: BuildFindingFilter, $offset: Int!, $size: Int!) {
                build(id: $id) {
                    findings(filter: $filter, offset: $offset, size: $size) {
                        pageInfo {
                            totalSize
                        }
                        pageItems {
                            severity
                            rawSeverity
                            installedVersion
                            fixedVersion
                            acceptance {
                                effective
                                statement
                                expiresAt
                            }
                            stateOnBranch
                            new
                            components
                            finding {
                                id
                                externalId
                                title
                                location
                                scanner
                                kind
                                state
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
        `,
        {
            variables: {id, filter, offset: (current - 1) * pageSize, size: pageSize},
            deps: [id, listKey, current, pageSize],
            condition: !!id && !!summary,
            dataFn: data => data.build?.findings,
        }
    )

    const onFilterChange = (field, value) => {
        router.replace(
            {pathname: router.pathname, query: {...buildFindingsFilterToQuery(updateFindingsFilter(filter, field, value)), id: router.query.id}},
            undefined,
            {shallow: true},
        )
    }

    const onPageChange = (newCurrent, newPageSize) => {
        setPagination({listKey, current: newPageSize !== pageSize ? 1 : newCurrent, pageSize: newPageSize})
    }

    const scanners = buildFindingsScanners(build?.branch?.project?.findingsSummary?.scanners, filter.scanner)
    const stamps = buildFindingsStamps(summary?.scans, filter.validationStamp)
    const components = build?.branch?.project?.findingComponents ?? []

    const commands = []
    if (build) {
        commands.push(
            <Command
                key="branch-findings"
                icon={<FaShieldAlt/>}
                href={projectFindingsUri(build.branch.project, {branch: build.branch.name})}
                text="Findings of the branch"
                title={`Findings of the branch ${build.branch.name}`}
                testId="build-findings-branch"
            />,
            <CloseCommand key="close" href={buildUri(build)}/>,
        )
    }

    const pageTitle = build ? `Findings of build ${findingsBuildName(build)}` : 'Findings of build'

    return (
        <>
            <Head>
                {build && subBuildTitle(build, "Findings")}
            </Head>
            <MainPage
                title={pageTitle}
                breadcrumbs={downToBuildBreadcrumbs({build})}
                commands={commands}
            >
                <Space orientation="vertical" size={16} className="ot-line">
                    {
                        buildError &&
                        <Alert type="error" showIcon title={buildError}/>
                    }
                    {
                        build && !summary && buildFinished && !buildLoading &&
                        <Alert
                            type="info"
                            showIcon
                            data-testid="build-findings-none"
                            title="No security finding to show: this build was not scanned, or you are not allowed to see the findings of its project."
                        />
                    }
                    {
                        summary &&
                        <>
                            <BuildFindingsSummary build={build} summary={summary}/>
                            <Space wrap size={16} align="end" style={{justifyContent: 'space-between', width: '100%'}}>
                                <BuildFindingsFilter
                                    filter={filter}
                                    scanners={scanners}
                                    stamps={stamps}
                                    components={components}
                                    onChange={onFilterChange}
                                />
                                <FindingsExportButton
                                    count={loading ? 0 : page?.pageInfo?.totalSize ?? 0}
                                    uriOf={format => buildFindingsExportUri(build, format, filter)}
                                />
                            </Space>
                            {
                                error &&
                                <Alert type="error" showIcon title={error}/>
                            }
                            <BuildFindingsTable
                                branch={build.branch}
                                findings={page?.pageItems ?? []}
                                totalSize={page?.pageInfo?.totalSize ?? 0}
                                loading={loading || buildLoading}
                                current={current}
                                pageSize={pageSize}
                                onPageChange={onPageChange}
                            />
                        </>
                    }
                </Space>
            </MainPage>
        </>
    )
}
