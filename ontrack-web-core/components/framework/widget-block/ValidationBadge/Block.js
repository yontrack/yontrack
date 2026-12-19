import ValidationChip from "@components/primitives/ValidationChip";
import {validationRunUri} from "@components/common/Links";
import {entityWithId} from "@components/dashboards/view/entities";

const isObject = (value) => value !== null && typeof value === 'object' && !Array.isArray(value)

/**
 * The `statusID` to show: the object the `status` option leads to or, when the option leads to the
 * status holding it (`lastStatus`), its `statusID`. Anything else is no status.
 */
const statusIDOf = (status) => {
    if (!isObject(status)) return undefined
    const statusID = isObject(status.statusID) ? status.statusID : status
    return typeof statusID.id === 'string' ? statusID : undefined
}

/**
 * `ValidationBadge` block: a validation stamp and the status of one of its runs, both read in the
 * result of the query, linked to the validation run when one is given.
 *
 * It draws nothing of its own: it is the `ValidationChip` of the rest of the UI. The query must
 * select the `id`, the `name` and the `image` of the stamp, the `id` and the `name` of the
 * `statusID`, and the `id` of the run.
 */
export default function ValidationBadgeBlock({options}) {
    const validationStamp = entityWithId(options.validationStamp)
    // No stamp to show: it is not in the result, or was queried without its id
    if (!validationStamp) {
        return null
    }
    const validationRun = entityWithId(options.validationRun)
    return <ValidationChip
        validationStamp={validationStamp}
        statusID={statusIDOf(options.status)}
        href={validationRun ? validationRunUri(validationRun) : undefined}
    />
}
