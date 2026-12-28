import {useState} from "react";
import {gql} from "graphql-request";
import {Button, Skeleton, Typography} from "antd";
import {useQuery} from "@components/services/GraphQL";
import {gqlValidationRunTableContent} from "@components/validationRuns/ValidationRunGraphQLFragments";
import ValidationRunRow from "@components/builds/validations/ValidationRunRow";
import {stampFilterVariable} from "@components/builds/validations/validationStatusFilters";

/**
 * Number of runs loaded at once in a status group, or in the history of a stamp.
 */
export const GROUP_PAGE_SIZE = 10

const QUERY = gql`
    ${gqlValidationRunTableContent}
    query BuildValidationStatusGroup(
        $buildId: Int!,
        $size: Int!,
        $statuses: [String],
        $validationStamp: String,
        $validationStampFilter: String,
    ) {
        build(id: $buildId) {
            validationRunsPaginated(
                sortingMode: ID,
                offset: 0,
                size: $size,
                statuses: $statuses,
                validationStamp: $validationStamp,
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
 * The runs of a build in one status - or of one stamp, in some statuses (#2312) - newest first,
 * `GROUP_PAGE_SIZE` at a time, with *Load more*.
 *
 * Loading more asks for the first `n` runs again rather than for the next page, so that a reload
 * (a status changed, a new run) gives a consistent list.
 *
 * @param build Build (`id` only)
 * @param statusId Status of the runs, for a status group
 * @param statuses Statuses of the runs when there is no `statusId` - `null` for any status
 * @param validationStamp Name of the stamp of the runs, for the history of a stamp
 * @param excludedRunId Run to leave out - the history of a stamp leaves out its latest run, already
 * shown on its row. One more run is asked for, and the total counts it only when it was returned:
 * the runs being newest first, the latest one comes first when it is in the statuses at all.
 * @param moreTestId Test ID of *Load more*, `build-validations-group-<statusId>-more` by default
 * @param stampFilter Text filtering the stamps by name, case-insensitive (blank for none)
 * @param reloadCount Bumped to load the runs again
 * @param onStatusChanged Called once the status of a run has changed
 */
export default function ValidationStatusGroupRuns({
                                                      build,
                                                      statusId,
                                                      statuses = null,
                                                      validationStamp,
                                                      excludedRunId,
                                                      moreTestId,
                                                      stampFilter,
                                                      reloadCount,
                                                      onStatusChanged,
                                                  }) {

    const [size, setSize] = useState(GROUP_PAGE_SIZE)
    const validationStampFilter = stampFilterVariable(stampFilter)
    const runStatuses = statusId ? [statusId] : statuses

    const {data, loading, finished} = useQuery(QUERY, {
        variables: {
            buildId: Number(build.id),
            size: excludedRunId ? size + 1 : size,
            statuses: runStatuses,
            validationStamp,
            validationStampFilter,
        },
        deps: [build.id, JSON.stringify(runStatuses), validationStamp, excludedRunId, size, validationStampFilter, reloadCount],
        dataFn: data => ({
            runs: data.build.validationRunsPaginated.pageItems,
            total: data.build.validationRunsPaginated.pageInfo.totalSize,
        }),
    })

    if (!finished && !data) {
        return <Skeleton active paragraph={{rows: 1}} title={false}/>
    }

    const loaded = data?.runs ?? []
    const runs = loaded.filter(run => run.id !== excludedRunId)
    const total = (data?.total ?? 0) - (loaded.length - runs.length)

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
                        data-testid={moreTestId ?? `build-validations-group-${statusId}-more`}
                    >
                        Load more ({total - runs.length} left)
                    </Button>
                </div>
            }
        </>
    )
}
