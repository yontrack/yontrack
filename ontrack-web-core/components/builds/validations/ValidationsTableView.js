import {useState} from "react";
import {gql} from "graphql-request";
import {Typography} from "antd";
import {useQuery} from "@components/services/GraphQL";
import {gqlValidationRunTableContent} from "@components/validationRuns/ValidationRunGraphQLFragments";
import ValidationRunTable from "@components/validationRuns/ValidationRunTable";
import {stampFilterVariable, tableStatusFilter} from "@components/builds/validations/validationStatusFilters";

const PAGE_SIZE = 10

const initialPage = {
    validationRuns: [],
    pagination: {
        current: 1,
        pageSize: PAGE_SIZE,
        total: 0,
    },
}

const sortingByText = (a, b) => a.text.localeCompare(b.text)

const STAMPS_QUERY = gql`
    query BuildValidationStamps($branchId: Int!) {
        branches(id: $branchId) {
            validationStamps {
                value: name
                text: name
            }
        }
    }
`

const RUNS_QUERY = gql`
    ${gqlValidationRunTableContent}
    query BuildValidations(
        $buildId: Int!,
        $offset: Int!,
        $size: Int!,
        $sortingMode: ValidationRunSortingMode!,
        $statuses: [String],
        $validationStamp: String,
        $validationStampFilter: String,
    ) {
        build(id: $buildId) {
            validationRunsPaginated(
                sortingMode: $sortingMode,
                offset: $offset,
                size: $size,
                statuses: $statuses,
                validationStamp: $validationStamp,
                validationStampFilter: $validationStampFilter,
            ) {
                pageInfo {
                    pageIndex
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
 * The table view of the Validations section (#2307): the `ValidationRunTable` of the runs of the
 * build, paginated, with its stamp filter, sorted as chosen in the head of the section. The statuses are filtered by the quick
 * filters of the section, which replace the status filter of the column.
 *
 * The page is kept by the parent (`page`, `onPageChange`), so that it goes back to the first one
 * whenever the quick filters change.
 *
 * @param build Build (`id` and `branch.id`)
 * @param selected Selected quick filters, empty for All
 * @param stampFilter Text filtering the stamps by name, case-insensitive (blank for none), combined
 * with the stamp filter of the column
 * @param sortingMode Sorting of the runs (`ValidationRunSortingMode`)
 * @param page Current page, 1-based
 * @param onPageChange Called with the new page
 * @param reloadCount Bumped to load the runs again
 * @param onStatusChanged Called once the status of a run has changed
 */
export default function ValidationsTableView({build, selected, stampFilter, sortingMode = "ID", page, onPageChange, reloadCount, onStatusChanged}) {

    const [filteredInfo, setFilteredInfo] = useState({})

    const statuses = tableStatusFilter(selected)
    // Only "Not run" selected: no run to list
    const nothingToList = statuses !== null && statuses.length === 0

    const {data: validationStamps} = useQuery(STAMPS_QUERY, {
        variables: {branchId: Number(build.branch.id)},
        deps: [build.branch.id],
        initialData: [],
        dataFn: data => data.branches[0].validationStamps.sort(sortingByText),
    })

    const validationStamp = filteredInfo.validation ? filteredInfo.validation[0] : null
    const validationStampFilter = stampFilterVariable(stampFilter)

    const {data, loading, finished} = useQuery(RUNS_QUERY, {
        condition: !nothingToList,
        variables: {
            buildId: Number(build.id),
            offset: (page - 1) * PAGE_SIZE,
            size: PAGE_SIZE,
            statuses,
            validationStamp,
            validationStampFilter,
            sortingMode,
        },
        deps: [build.id, page, JSON.stringify(statuses), validationStamp, validationStampFilter, sortingMode, reloadCount],
        initialData: initialPage,
        dataFn: data => {
            const pageInfo = data.build.validationRunsPaginated.pageInfo
            return {
                validationRuns: data.build.validationRunsPaginated.pageItems,
                pagination: {
                    current: pageInfo.pageIndex + 1,
                    pageSize: PAGE_SIZE,
                    total: pageInfo.totalSize,
                },
            }
        },
    })
    const {validationRuns, pagination} = (nothingToList ? initialPage : data) ?? initialPage

    const onTableChange = (pagination, filters, sorter, extra) => {
        if (extra.action === 'paginate') {
            onPageChange(pagination.current)
        } else if (extra.action === 'filter') {
            onPageChange(1)
            setFilteredInfo(filters)
        }
    }

    return (
        <div className="ot-build-vtable" data-testid="build-validations-table" aria-busy={loading}>
            {
                nothingToList &&
                <Typography.Paragraph type="secondary" data-testid="build-validations-table-not-run">
                    The stamps without a run are listed in the grouped view.
                </Typography.Paragraph>
            }
            {
                validationStampFilter && !nothingToList && finished && !loading && pagination.total === 0 &&
                <Typography.Paragraph type="secondary" data-testid="build-validations-table-no-match">
                    No validation matches “{validationStampFilter}”
                </Typography.Paragraph>
            }
            <ValidationRunTable
                validationRuns={validationRuns}
                pagination={pagination}
                onChange={onTableChange}
                onStatusChanged={onStatusChanged}
                filtering={{
                    validationStamps,
                    filteredInfo,
                }}
            />
        </div>
    )
}
