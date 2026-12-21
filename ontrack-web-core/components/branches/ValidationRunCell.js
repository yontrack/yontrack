import ValidationRunStatus from "@components/validationRuns/ValidationRunStatus";
import React from "react";
import ValidationRunStatusNone from "@components/validationRuns/ValidationRunStatusNone";
import ValidationRunCellCard from "@components/branches/ValidationRunCellCard";
import ValidationRunQuickTransition from "@components/validationRuns/ValidationRunQuickTransition";
import {isAuthorized} from "@components/common/authorizations";
import BuildValidateDialog, {useBuildValidateDialog} from "@components/builds/BuildValidateDialog";

export default function ValidationRunCell({build, validationStamp, onChange}) {

    const validation = build.validations.find(v => v.validationStamp.id === validationStamp.id)
    let run = undefined
    if (validation && validation.validationRuns.length > 0) {
        run = validation.validationRuns[0]
    }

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
                    label={`${validationStamp.name} \u2014 ${run.lastStatus.statusID.name}`}
                    onChange={onChange}
                    // The hover card steps aside while the quick-transition popover is open
                    wrapTrigger={(trigger, {open}) =>
                        <ValidationRunCellCard
                            build={build}
                            validationStamp={validationStamp}
                            run={run}
                            hidden={open}
                        >
                            {trigger}
                        </ValidationRunCellCard>
                    }
                >
                    <ValidationRunStatus
                        id={`${build.id}-${validationStamp.id}`}
                        status={run.lastStatus}
                        displayText={false}
                        tooltip={false}
                    />
                </ValidationRunQuickTransition>
            }
        </>
    )
}