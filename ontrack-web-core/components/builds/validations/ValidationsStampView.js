import {gql} from "graphql-request";
import {Skeleton, Typography} from "antd";
import {useQuery} from "@components/services/GraphQL";
import {gqlValidationRunTableContent} from "@components/validationRuns/ValidationRunGraphQLFragments";
import ValidationStampRow from "@components/builds/validations/ValidationStampRow";
import {stampRows, STRIP_SIZE} from "@components/builds/validations/validationStampRows";
import {stampFilterVariable} from "@components/builds/validations/validationStatusFilters";

const QUERY = gql`
    ${gqlValidationRunTableContent}
    query BuildValidationsPerStamp($buildId: Int!, $size: Int!, $validationStampFilter: String) {
        build(id: $buildId) {
            validations(size: $size, validationStampFilter: $validationStampFilter) {
                validationStamp {
                    # Declared by ValidationRunTableContent: a fragment declared twice fails the query
                    ...ValidationChipStamp
                }
                runStatusCounts {
                    statusID {
                        id
                        name
                        passed
                    }
                    count
                }
                validationRuns(count: $size) {
                    ...ValidationRunTableContent
                }
            }
        }
    }
`

/**
 * Message of the view when the filters keep no stamp - the same as in the grouped view, both filters
 * named when both are set.
 */
const emptyMessage = (validationStampFilter, selected) => {
    if (validationStampFilter) {
        return selected.length === 0 ?
            `No validation matches “${validationStampFilter}”` :
            `No validation matches “${validationStampFilter}” with the selected statuses.`
    } else {
        return selected.length === 0 ? 'No validation.' : 'No validation with the selected statuses.'
    }
}

/**
 * The *By stamp* view of the Validations section (#2312): one row per validation stamp of the
 * branch, with its latest run and the strip of its last runs, so that a stamp running again and
 * again - a soak test - takes one line and hides none of the others.
 *
 * The stamps whose latest run has not passed come first, then the other stamps with runs, then
 * the stamps without a run. The quick filters keep the stamps with a run in a selected status.
 *
 * @param build Build (`id` only)
 * @param selected Selected quick filters, empty for All
 * @param stampFilter Text filtering the stamps by name, case-insensitive (blank for none)
 * @param reloadCount Bumped to load the stamps again
 * @param onStatusChanged Called once the status of a run has changed
 */
export default function ValidationsStampView({build, selected, stampFilter, reloadCount, onStatusChanged}) {

    const validationStampFilter = stampFilterVariable(stampFilter)

    const {data: validations, loading, finished} = useQuery(QUERY, {
        variables: {buildId: Number(build.id), size: STRIP_SIZE, validationStampFilter},
        deps: [build.id, validationStampFilter, reloadCount],
        dataFn: data => data.build.validations.filter(it => it.validationStamp),
    })

    // Only the first load: a reload must not unmount the rows, nor close their history or popovers
    if (!finished && !validations) {
        return <Skeleton active paragraph={{rows: 2}} title={false}/>
    }

    const rows = stampRows(validations, selected)

    if (rows.length === 0) {
        return <Typography.Text type="secondary" data-testid="build-validations-empty">
            {emptyMessage(validationStampFilter, selected)}
        </Typography.Text>
    }

    return (
        <div className="ot-build-vstamps" role="list" aria-busy={loading} data-testid="build-validations-stamps">
            {
                rows.map(validation => (
                    <ValidationStampRow
                        key={validation.validationStamp.id}
                        build={build}
                        validation={validation}
                        selected={selected}
                        reloadCount={reloadCount}
                        onStatusChanged={onStatusChanged}
                    />
                ))
            }
        </div>
    )
}
