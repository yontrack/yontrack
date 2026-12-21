import {Dynamic} from "@components/common/Dynamic";
import {RUN_DATA_INLINE} from "@components/framework/validation-run-data/runDataModel";

/**
 * The data of a validation run, displayed by the component of its type (#2279).
 *
 * @param data Data of the run: `{descriptor: {id}, data}`
 * @param size `inline` (default), one line for a table cell, or `card`, a section of the hover card
 *   of a validation cell
 * @param dataType Data type of the stamp, `{descriptor: {id}, config}`, when the caller has it: its
 *   config draws the thresholds, provided the run data is of the same type
 */
export default function ValidationRunData({data, size = RUN_DATA_INLINE, dataType}) {
    const shortTypeName = data ? data.descriptor.id.slice("net.nemerosa.ontrack.extension.".length) : ''

    if (shortTypeName) {
        const actualData = data.data
        let props = {}
        if (typeof actualData === 'object') {
            props = {...actualData}
        } else {
            props = {value: actualData}
        }
        props.size = size
        props.config = dataType?.descriptor?.id === data.descriptor.id ? dataType.config : undefined

        return <Dynamic
            path={`framework/validation-run-data/${shortTypeName}`}
            props={props}
        />
    } else {
        return ''
    }
}
