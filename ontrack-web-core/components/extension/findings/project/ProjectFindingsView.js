import {useState} from "react";
import {useRouter} from "next/router";
import Head from "next/head";
import {gql} from "graphql-request";
import {Alert, Space, Typography} from "antd";
import MainPage from "@components/layouts/MainPage";
import {CloseCommand} from "@components/common/Commands";
import {projectFindingsExportUri, projectUri} from "@components/common/Links";
import {projectTitle} from "@components/common/Titles";
import {downToProjectBreadcrumbs} from "@components/common/Breadcrumbs";
import {useQuery} from "@components/services/GraphQL";
import {isAuthorized} from "@components/common/authorizations";
import {gqlProjectContentFragment} from "@components/projects/ProjectGraphQLFragments";
import {
    findingsFilterFromQuery,
    findingsFilterToQuery,
    findingsSortFromQuery,
    findingsSortToQuery,
    updateFindingsFilter,
} from "@components/extension/findings/findingsModel";
import ProjectFindingsFilter from "@components/extension/findings/project/ProjectFindingsFilter";
import ProjectFindingsTable from "@components/extension/findings/project/ProjectFindingsTable";
import FindingsExportButton from "@components/extension/findings/FindingsExportButton";

const DEFAULT_PAGE_SIZE = 20

/**
 * The findings page of a project: its findings in a table, filtered by severity, state, branch,
 * scanner, kind and component, and sorted by default or by exposure.
 *
 * The filter and the sort live in the query of the URL — see `projectFindingsUri` — so that the
 * Security section of the project page can link to any of its counts, and a filtered list can be
 * shared.
 */
export default function ProjectFindingsView({id}) {

    const router = useRouter()
    const filter = findingsFilterFromQuery(router.query)
    const sort = findingsSortFromQuery(router.query)
    const listKey = JSON.stringify({filter, sort})

    // The page goes back to the first one when the filter or the sort changes: kept together with
    // the filter and the sort it was chosen for, rather than reset by an effect
    const [pagination, setPagination] = useState({listKey, current: 1, pageSize: DEFAULT_PAGE_SIZE})
    const current = pagination.listKey === listKey ? pagination.current : 1
    const pageSize = pagination.pageSize

    const {data: project, loading: projectLoading, finished: projectFinished} = useQuery(
        gql`
            query ProjectFindingsProject($id: Int!) {
                project(id: $id) {
                    ...ProjectContent
                    authorizations {
                        name
                        action
                        authorized
                    }
                    findingComponents
                    findingsSummary {
                        scanners
                        branches {
                            branch {
                                id
                                name
                            }
                        }
                    }
                }
            }
            ${gqlProjectContentFragment}
        `,
        {
            variables: {id},
            deps: [id],
            condition: !!id,
            dataFn: data => data.project,
        }
    )

    const {data: page, loading, error} = useQuery(
        gql`
            query ProjectFindings($id: Int!, $filter: FindingFilter, $sort: FindingSort, $branch: String, $offset: Int!, $size: Int!) {
                project(id: $id) {
                    findings(filter: $filter, sort: $sort, offset: $offset, size: $size) {
                        pageInfo {
                            totalSize
                        }
                        pageItems {
                            id
                            scanner
                            externalId
                            location
                            kind
                            title
                            lastSeen
                            maxSeverity
                            state
                            components
                            exposures {
                                branch {
                                    id
                                    name
                                }
                                state
                            }
                            exposedFor(branch: $branch) {
                                ongoing
                                ongoingSeconds
                                since
                                branch {
                                    id
                                    name
                                }
                                validationStamp {
                                    id
                                    name
                                }
                                accepted
                                reopened
                                lastEpisodeSeconds
                            }
                        }
                    }
                }
            }
        `,
        {
            variables: {id, filter, sort, branch: filter.branch ?? null, offset: (current - 1) * pageSize, size: pageSize},
            deps: [id, listKey, current, pageSize],
            condition: !!id,
            dataFn: data => data.project?.findings,
        }
    )

    const replaceQuery = (newFilter, newSort) => {
        const query = {...findingsFilterToQuery(newFilter), ...findingsSortToQuery(newSort)}
        router.replace(
            {pathname: router.pathname, query: {...query, id: router.query.id}},
            undefined,
            {shallow: true},
        )
    }

    const onFilterChange = (field, value) => replaceQuery(updateFindingsFilter(filter, field, value), sort)

    const onSortChange = (newSort) => replaceQuery(filter, newSort)

    const onPageChange = (newCurrent, newPageSize) => {
        setPagination({listKey, current: newPageSize !== pageSize ? 1 : newCurrent, pageSize: newPageSize})
    }

    const branches = (project?.findingsSummary?.branches ?? [])
        .map(it => it.branch.name)
        .sort((a, b) => a.localeCompare(b))
    const scanners = project?.findingsSummary?.scanners ?? []
    const components = project?.findingComponents ?? []
    const allowed = !project || isAuthorized(project, 'findings', 'view')

    return (
        <>
            <Head>
                {project && projectTitle(project, "Security findings")}
            </Head>
            <MainPage
                title="Security findings"
                breadcrumbs={project ? downToProjectBreadcrumbs({project}) : []}
                commands={[
                    <CloseCommand key="close" href={projectUri({id})}/>,
                ]}
            >
                <Space orientation="vertical" size={16} className="ot-line">
                    {
                        !allowed && projectFinished &&
                        <Alert
                            type="warning"
                            showIcon
                            title="You are not allowed to see the security findings of this project."
                        />
                    }
                    {
                        allowed &&
                        <>
                            <Space wrap size={16} align="end" style={{justifyContent: 'space-between', width: '100%'}}>
                                <ProjectFindingsFilter
                                    filter={filter}
                                    branches={branches}
                                    scanners={scanners}
                                    components={components}
                                    onChange={onFilterChange}
                                />
                                <FindingsExportButton
                                    count={loading ? 0 : page?.pageInfo?.totalSize ?? 0}
                                    uriOf={format => projectFindingsExportUri({id}, format, filter, sort)}
                                />
                            </Space>
                            {
                                filter.branch && filter.state &&
                                <Typography.Text type="secondary">
                                    The state is the one on the branch {filter.branch}; the State column gives the one in the project.
                                </Typography.Text>
                            }
                            {
                                error &&
                                <Alert type="error" showIcon title={error}/>
                            }
                            <ProjectFindingsTable
                                findings={page?.pageItems ?? []}
                                totalSize={page?.pageInfo?.totalSize ?? 0}
                                loading={loading || projectLoading}
                                current={current}
                                pageSize={pageSize}
                                onPageChange={onPageChange}
                                sort={sort}
                                onSortChange={onSortChange}
                            />
                        </>
                    }
                </Space>
            </MainPage>
        </>
    )
}
