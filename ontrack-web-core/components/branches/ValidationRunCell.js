import ValidationRunStatus from "@components/validationRuns/ValidationRunStatus";
import React from "react";
import ValidationRunStatusNone from "@components/validationRuns/ValidationRunStatusNone";
import ValidationRunCellCard from "@components/branches/ValidationRunCellCard";
import ValidationRunQuickTransition from "@components/validationRuns/ValidationRunQuickTransition";
import {isAuthorized} from "@components/common/authorizations";
import BuildValidateDialog, {useBuildValidateDialog} from "@components/builds/BuildValidateDialog";
import ValidationRunHistoryDialog, {
    useValidationRunHistoryDialog
} from "@components/validationRuns/ValidationRunHistoryDialog";
import {earlierCounts, earlierCountsText} from "@components/branches/validationRunHistory";
import {BUCKET_COLORS} from "@components/branches/ValidationRunCellHistory";

/**
 * A count badge on a corner of the status icon (#2278)
 */
function CountBadge({count, color, corner, testId}) {
    return (
        <span
            aria-hidden="true"
            data-testid={testId}
            style={{
                position: 'absolute',
                top: -6,
                [corner]: -8,
                minWidth: 14,
                height: 14,
                padding: '0 3px',
                borderRadius: 7,
                backgroundColor: color,
                color: '#ffffff',
                fontSize: 9,
                fontWeight: 700,
                lineHeight: '14px',
                textAlign: 'center',
                pointerEvents: 'none',
            }}
        >
            {count}
        </span>
    )
}

export default function ValidationRunCell({build, validationStamp, onChange}) {

    const validation = build.validations.find(v => v.validationStamp.id === validationStamp.id)
    let run = undefined
    if (validation && validation.validationRuns.length > 0) {
        run = validation.validationRuns[0]
    }

    // Earlier runs which ended differently (#2278): the latest run is left out, its status being the icon
    const earlier = run && validation.runStatusCounts ?
        earlierCounts(validation.runStatusCounts, run.lastStatus.statusID) :
        {warning: 0, failed: 0}
    const earlierText = earlierCountsText(earlier)

    const historyDialog = useValidationRunHistoryDialog()

    const buildValidateDialog = useBuildValidateDialog({
        onSuccess: onChange,
    })

    const createValidation = () => {
        if (isAuthorized(build, 'build', 'validate')) {
            buildValidateDialog.start({
                build,
                validationStamp,
            })
        }
    }

    return (
        <>
            {/* Not run */}
            {
                !run && <>
                    <ValidationRunStatusNone
                        disabled={!isAuthorized(build, 'build', 'validate')}
                        onClick={createValidation}
                    />
                    <BuildValidateDialog buildValidateDialog={buildValidateDialog}/>
                </>
            }
            {/* Last status */}
            {
                run && <ValidationRunQuickTransition
                    run={run}
                    label={`${validationStamp.name} \u2014 ${run.lastStatus.statusID.name}${earlierText ? `, ${earlierText}` : ''}`}
                    onChange={onChange}
                    // The hover card steps aside while the quick-transition popover is open
                    wrapTrigger={(trigger, {open}) =>
                        <ValidationRunCellCard
                            build={build}
                            validationStamp={validationStamp}
                            run={run}
                            runStatusCounts={validation.runStatusCounts}
                            onAllRuns={() => historyDialog.start({id: run.id})}
                            hidden={open}
                        >
                            {trigger}
                        </ValidationRunCellCard>
                    }
                >
                    <span style={{position: 'relative', display: 'inline-block'}}>
                        <ValidationRunStatus
                            id={`${build.id}-${validationStamp.id}`}
                            status={run.lastStatus}
                            displayText={false}
                            tooltip={false}
                        />
                        {
                            earlier.warning > 0 &&
                            <CountBadge
                                count={earlier.warning}
                                color={BUCKET_COLORS.warning}
                                corner="left"
                                testId={`validation-run-cell-badge-warning-${build.id}-${validationStamp.id}`}
                            />
                        }
                        {
                            earlier.failed > 0 &&
                            <CountBadge
                                count={earlier.failed}
                                color={BUCKET_COLORS.failed}
                                corner="right"
                                testId={`validation-run-cell-badge-failed-${build.id}-${validationStamp.id}`}
                            />
                        }
                    </span>
                </ValidationRunQuickTransition>
            }
            {
                // Mounted only once asked for: one per cell would weigh on a page of builds × stamps
                run && historyDialog.open && <ValidationRunHistoryDialog dialog={historyDialog} onChange={onChange}/>
            }
        </>
    )
}