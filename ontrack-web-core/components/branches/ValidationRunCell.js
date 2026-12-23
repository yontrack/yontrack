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
import {EXPECTATION_DISPLAY, expectationOf} from "@components/branches/validationExpectations";
import ValidationExpectationIcon, {
    ValidationExpectationRunningBadge,
    ValidationExpectationStuckBadge
} from "@components/branches/ValidationExpectationIcon";
import ValidationExpectationCellCard from "@components/branches/ValidationExpectationCellCard";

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

    // Expected and not reported (#2283) - or, with a run, a continuous stamp which missed its scheduled runs
    const expectation = expectationOf(build, validationStamp.id)
    const expectationLabel = expectation ? EXPECTATION_DISPLAY[expectation.state].label.toLowerCase() : null
    const label = run ?
        `${validationStamp.name} \u2014 ${run.lastStatus.statusID.name}` +
        `${earlierText ? `, ${earlierText}` : ''}` +
        `${expectation?.state === 'STUCK' ? ', stuck' : ''}` +
        `${expectation?.state === 'RUNNING' ? ', re-running' : ''}` :
        undefined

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
            {/* Not run, but expected (#2283) */}
            {
                !run && expectation && <>
                    <ValidationExpectationCellCard
                        build={build}
                        validationStamp={validationStamp}
                        expectation={expectation}
                    >
                        {/* Full opacity, unlike the faded mark of a cell never run: the state has to read */}
                        <span
                            tabIndex={0}
                            onClick={createValidation}
                            style={{
                                display: 'inline-flex',
                                verticalAlign: 'middle',
                                cursor: isAuthorized(build, 'build', 'validate') ? 'pointer' : undefined,
                            }}
                        >
                            <ValidationExpectationIcon
                                state={expectation.state}
                                label={`${validationStamp.name}: ${expectationLabel}`}
                                testId={`validation-expectation-${expectation.state.toLowerCase()}-${build.id}-${validationStamp.id}`}
                                hourglassTestId={`validation-expectation-hourglass-${build.id}-${validationStamp.id}`}
                            />
                        </span>
                    </ValidationExpectationCellCard>
                    <BuildValidateDialog buildValidateDialog={buildValidateDialog}/>
                </>
            }
            {/* Not run */}
            {
                !run && !expectation && <>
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
                    label={label}
                    onChange={onChange}
                    // The hover card steps aside while the quick-transition popover is open
                    wrapTrigger={(trigger, {open}) =>
                        <ValidationRunCellCard
                            build={build}
                            validationStamp={validationStamp}
                            run={run}
                            runStatusCounts={validation.runStatusCounts}
                            expectation={expectation}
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
                        {
                            // A re-run (#2291): the status of the last run, with a running marker
                            expectation?.state === 'RUNNING' &&
                            <ValidationExpectationRunningBadge
                                testId={`validation-expectation-running-badge-${build.id}-${validationStamp.id}`}
                            />
                        }
                        {
                            expectation?.state === 'STUCK' &&
                            <ValidationExpectationStuckBadge
                                testId={`validation-expectation-hourglass-${build.id}-${validationStamp.id}`}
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