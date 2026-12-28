import {FaRegCircle} from "react-icons/fa";
import ValidationRunStatusIcon from "@components/validationRuns/ValidationRunStatusIcon";
import {NOT_RUN, statusChips, toggleStatusFilter} from "@components/builds/validations/validationStatusFilters";

/**
 * The status quick filters of the Validations section of the build page (#2307): one toggle chip
 * per status present on the build, with its count, plus *Not run* for the stamps without a run.
 * Several chips can be on at once; *All* turns them all off.
 *
 * @param summary `Build.validationStatusSummary`
 * @param selected Selected keys (status IDs, `NOT_RUN`), empty for All
 * @param onChange Called with the new selection
 */
export default function ValidationStatusChips({summary, selected, onChange}) {

    const chips = statusChips(summary)

    return (
        <div className="ot-build-vchips" role="group" aria-label="Filter by status" data-testid="build-validations-filters">
            <button
                type="button"
                className="ot-build-vchip"
                aria-pressed={selected.length === 0}
                onClick={() => onChange([])}
                data-testid="build-validations-filter-all"
            >
                All
            </button>
            {
                chips.map(chip => (
                    <button
                        key={chip.key}
                        type="button"
                        className={`ot-build-vchip ot-build-vchip-${chip.key === NOT_RUN ? 'not-run' : 'status'}`}
                        aria-pressed={selected.includes(chip.key)}
                        onClick={() => onChange(toggleStatusFilter(selected, chip.key))}
                        data-testid={`build-validations-filter-${chip.key}`}
                    >
                        {
                            chip.statusID ?
                                <ValidationRunStatusIcon statusID={chip.statusID} variant="inline" decorative/> :
                                <FaRegCircle aria-hidden="true"/>
                        }
                        <span>{chip.name}</span>
                        <b className="ot-build-vchip-count">{chip.count}</b>
                    </button>
                ))
            }
        </div>
    )
}
