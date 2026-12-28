import {gql} from "graphql-request";
import {Skeleton, Typography} from "antd";
import {useQuery} from "@components/services/GraphQL";
import {gqlValidationChipStamp} from "@components/primitives/ValidationChipFragments";
import ValidationChip from "@components/primitives/ValidationChip";
import {validationStampUri} from "@components/common/Links";
import {matchesStampFilter} from "@components/builds/validations/validationStatusFilters";

/**
 * Upper bound of the validation stamps of a branch read to find the ones without a run.
 */
const MAX_STAMPS = 1000

const QUERY = gql`
    ${gqlValidationChipStamp}
    query BuildValidationNotRunStamps($buildId: Int!, $size: Int!) {
        build(id: $buildId) {
            validations(size: $size) {
                validationStamp {
                    ...ValidationChipStamp
                }
                runStatusCounts {
                    count
                }
            }
        }
    }
`

/**
 * The validation stamps of the branch without any run on the build, as the *Not run* group of the
 * Validations section (#2307) lists them.
 *
 * @param build Build (`id` only)
 * @param stampFilter Text filtering the stamps by name, case-insensitive (blank for none), applied
 * here as the API applies it to the runs
 * @param reloadCount Bumped to load the stamps again
 */
export default function ValidationNotRunStamps({build, stampFilter, reloadCount}) {

    const {data: stamps, finished} = useQuery(QUERY, {
        variables: {buildId: Number(build.id), size: MAX_STAMPS},
        deps: [build.id, reloadCount],
        dataFn: data => data.build.validations
            .filter(it => it.validationStamp && it.runStatusCounts.length === 0)
            .map(it => it.validationStamp),
    })

    if (!finished && !stamps) {
        return <Skeleton active paragraph={{rows: 1}} title={false}/>
    }

    const shown = (stamps ?? []).filter(stamp => matchesStampFilter(stamp.name, stampFilter))

    return (
        <div role="list">
            {
                shown.map(stamp => (
                    <div key={stamp.id} className="ot-build-vrow ot-build-vrow-not-run" role="listitem"
                         data-testid={`build-validation-not-run-${stamp.id}`}>
                        <span className="ot-build-vrow-stamp">
                            <ValidationChip
                                validationStamp={stamp}
                                displayStatus={false}
                                href={validationStampUri(stamp)}
                            />
                        </span>
                        <span className="ot-build-vrow-status">
                            <Typography.Text type="secondary">Not run</Typography.Text>
                        </span>
                    </div>
                ))
            }
        </div>
    )
}
