import {useState} from "react";
import {Typography} from "antd";
import {FaChevronDown, FaChevronRight, FaRegCircle} from "react-icons/fa";
import ValidationChip from "@components/primitives/ValidationChip";
import {validationStampUri} from "@components/common/Links";
import ValidationRunRow from "@components/builds/validations/ValidationRunRow";
import ValidationRunStrip from "@components/builds/validations/ValidationRunStrip";
import ValidationStatusGroupRuns from "@components/builds/validations/ValidationStatusGroupRuns";
import {tableStatusFilter} from "@components/builds/validations/validationStatusFilters";
import {historyCount} from "@components/builds/validations/validationStampRows";

/**
 * One validation stamp in the *By stamp* view of the Validations section (#2312): its latest run
 * on the build, the strip of its last runs and, for a stamp with several runs, a toggle opening its
 * other runs inline - restricted to the selected statuses, the latest run and the strip never being
 * filtered. The toggle is there only when the history has runs. A stamp without a run says so.
 *
 * The row starts collapsed, and its history is mounted only while it is open.
 *
 * @param build Build (`id` only)
 * @param validation Item of `Build.validations`, its runs newest first
 * @param selected Selected quick filters, empty for All
 * @param reloadCount Bumped to load the history again
 * @param onStatusChanged Called once the status of a run has changed
 */
export default function ValidationStampRow({build, validation, selected, reloadCount, onStatusChanged}) {

    const [open, setOpen] = useState(false)

    const stamp = validation.validationStamp
    const latest = validation.validationRuns?.[0]
    const testId = `build-validation-stamp-${stamp.id}`
    const historyId = `${testId}-history`

    if (!latest) {
        return (
            <div className="ot-build-vrow ot-build-vstamp-row ot-build-vrow-not-run" role="listitem" data-testid={testId}>
                <span className="ot-build-vstamp-toggle"/>
                <span className="ot-build-vrow-stamp">
                    <ValidationChip validationStamp={stamp} displayStatus={false} href={validationStampUri(stamp)}/>
                </span>
                <span className="ot-build-vrow-status">
                    <FaRegCircle aria-hidden="true"/>
                    <Typography.Text type="secondary">Not run</Typography.Text>
                </span>
            </div>
        )
    }

    const hasHistory = historyCount(validation, selected) > 0

    const toggle = hasHistory ?
        <button
            type="button"
            className="ot-build-vstamp-toggle"
            aria-expanded={open}
            aria-controls={open ? historyId : undefined}
            aria-label={`Show the runs of ${stamp.name}`}
            onClick={() => setOpen(!open)}
            data-testid={`${testId}-toggle`}
        >
            {open ? <FaChevronDown aria-hidden="true"/> : <FaChevronRight aria-hidden="true"/>}
        </button> :
        <span className="ot-build-vstamp-toggle"/>

    return (
        <div role="listitem" className="ot-build-vstamp">
            <div role="list">
                <ValidationRunRow
                    run={latest}
                    onStatusChanged={onStatusChanged}
                    className="ot-build-vstamp-row"
                    testId={testId}
                    toggle={toggle}
                    strip={<ValidationRunStrip validation={validation} testId={`${testId}-strip`}/>}
                />
            </div>
            {
                hasHistory && open &&
                <div id={historyId} className="ot-build-vstamp-history" data-testid={historyId}>
                    <ValidationStatusGroupRuns
                        build={build}
                        statuses={tableStatusFilter(selected)}
                        validationStamp={stamp.name}
                        excludedRunId={latest.id}
                        moreTestId={`build-validations-stamp-${stamp.id}-more`}
                        reloadCount={reloadCount}
                        onStatusChanged={onStatusChanged}
                    />
                </div>
            }
        </div>
    )
}
