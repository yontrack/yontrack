import {useState} from "react";
import {gql} from "graphql-request";
import {Button, Skeleton, Typography} from "antd";
import {useQuery} from "@components/services/GraphQL";
import {gqlValidationRunTableContent} from "@components/validationRuns/ValidationRunGraphQLFragments";
import ValidationRunRow from "@components/builds/validations/ValidationRunRow";
import {stampFilterVariable} from "@components/builds/validations/validationStatusFilters";

/**
 * Number of runs loaded at once in a status group.
 */
export const GROUP_PAGE_SIZE = 10

const QUERY = gql`
    ${gqlValidationRunTableContent}
    query BuildValidationStatusGroup(
        $buildId: Int!,
        $size: Int!,
        $statuses: [String],
        $validationStampFilter: String,
    ) {
        build(id: $buildId) {
            validationRunsPaginated(
                sortingMode: ID,
                offset: 0,
                size: $size,
                statuses: $statuses,
                validationStampFilter: $validationStampFilter,
            ) {
                pageInfo {
                    totalSize
                }
                pageItems {
                    ...ValidationRunTableContent
                }
            }
        }
    }
`

/**
 * The runs of a build in one status, `GROUP_PAGE_SIZE` at a time, with *Load more*.
 *
 * Loading more asks for the first `n` runs again rather than for the next page, so that a reload
 * (a status changed, a new run) gives a consistent list.
 *
 * @param build Build (`id` only)
 * @param statusId Status of the runs
 * @param stampFilter Text filtering the stamps by name, case-insensitive (blank for none)
 * @param reloadCount Bumped to load the runs again
 * @param onStatusChanged Called once the status of a run has changed
 */
export default function ValidationStatusGroupRuns({build, statusId, stampFilter, reloadCount, onStatusChanged}) {

    const [size, setSize] = useState(GROUP_PAGE_SIZE)
    const validationStampFilter = stampFilterVariable(stampFilter)

    const {data, loading, finished} = useQuery(QUERY, {
        variables: {
            buildId: Number(build.id),
            size,
            statuses: [statusId],
            validationStampFilter,
        },
        deps: [build.id, statusId, size, validationStampFilter, reloadCount],
        dataFn: data => ({
            runs: data.build.validationRunsPaginated.pageItems,
            total: data.build.validationRunsPaginated.pageInfo.totalSize,
        }),
    })

    if (!finished && !data) {
        return <Skeleton active paragraph={{rows: 1}} title={false}/>
    }

    const runs = data?.runs ?? []
    const total = data?.total ?? 0

    return (
        <>
            <div role="list" aria-busy={loading}>
                {runs.map(run => <ValidationRunRow key={run.id} run={run} onStatusChanged={onStatusChanged}/>)}
            </div>
            {
                runs.length === 0 &&
                <Typography.Text type="secondary" className="ot-build-vgroup-empty">No run.</Typography.Text>
            }
            {
                runs.length < total &&
                <div className="ot-build-vgroup-more">
                    <Button
                        size="small"
                        loading={loading}
                        onClick={() => setSize(size + GROUP_PAGE_SIZE)}
                        data-testid={`build-validations-group-${statusId}-more`}
                    >
                        Load more ({total - runs.length} left)
                    </Button>
                </div>
            }
        </>
    )
}
