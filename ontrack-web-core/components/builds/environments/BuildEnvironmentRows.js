import {Alert, Tooltip, Typography} from "antd";
import Link from "next/link";
import {FaBan, FaCheckCircle, FaHistory, FaRegCircle, FaSpinner} from "react-icons/fa";
import EnvironmentImage from "@components/extension/environments/shared/EnvironmentImage";
import SlotAdmissionRuleSummary from "@components/extension/environments/SlotAdmissionRuleSummary";
import {slotDisplayNameWithoutProject} from "@components/extension/environments/shared/slotCellModel";
import {slotPipelineUri} from "@components/extension/environments/EnvironmentsLinksUtils";
import WhatsMissing from "@components/readiness/WhatsMissing";
import {environmentRowState, hasPipelineLink, otherDeployedBuild} from "@components/builds/environments/environmentRowsModel";
import BuildLink from "@components/builds/BuildLink";

/**
 * The journey states in which the build has not reached the slot yet, and for which "What's
 * missing" (#2023) has something to say.
 */
const notReachedStates = ['ELIGIBLE', 'NOT_ELIGIBLE', 'IN_PROGRESS']

const stateIcons = {
    DEPLOYED: <FaCheckCircle aria-hidden="true"/>,
    IN_PROGRESS: <FaSpinner aria-hidden="true"/>,
    SUPERSEDED: <FaHistory aria-hidden="true"/>,
    ELIGIBLE: <FaRegCircle aria-hidden="true"/>,
    NOT_ELIGIBLE: <FaBan aria-hidden="true"/>,
}

/**
 * The rules refusing the build in a slot, as the journey chip's tooltip draws them.
 */
function NotEligibleRules({entry}) {
    const rules = entry.nonEligibleRules ?? []
    if (rules.length === 0) return null
    return (
        <>
            {
                rules.map(rule => (
                    <div key={rule.id}>
                        <SlotAdmissionRuleSummary ruleId={rule.ruleId} ruleConfig={rule.ruleConfig}/>
                    </div>
                ))
            }
        </>
    )
}

function EnvironmentRow({entry, onSlotClick, build}) {
    const {slot, state, pipeline} = entry
    const display = environmentRowState(state)
    const name = slotDisplayNameWithoutProject(slot)
    const rules = entry.nonEligibleRules ?? []
    // Which build the slot holds now, when it is not this one
    const current = otherDeployedBuild(entry, build)
    return (
        <li
            className={`ot-build-environment-row${display.deployed ? ' ot-build-environment-row-deployed' : ''}`}
            data-testid={`build-environment-row-${slot.id}`}
            data-state={state}
        >
            <button
                type="button"
                className="ot-build-environment-name"
                onClick={onSlotClick ? () => onSlotClick(slot) : undefined}
                disabled={!onSlotClick}
                // Same test ID as the chip it replaces: it is what opens the slot drawer
                data-testid={`journey-chip-${slot.id}`}
                data-state={state}
                aria-label={`${name}: ${display.label.toLowerCase()}, open the slot`}
            >
                {
                    slot.environment &&
                    <EnvironmentImage environment={slot.environment} size={18} tooltipText=""/>
                }
                <span>{name}</span>
            </button>
            <span
                className={`ot-build-environment-state ot-build-environment-state-${(state ?? 'unknown').toLowerCase()}`}
                data-testid={`build-environment-state-${slot.id}`}
            >
                {stateIcons[state]}
                {display.label}
            </span>
            <Typography.Text type="secondary" className="ot-build-environment-detail"
                             data-testid={`build-environment-detail-${slot.id}`}>
                {
                    state === 'NOT_ELIGIBLE' && rules.length > 0 ?
                        <Tooltip title={<NotEligibleRules entry={entry}/>}>
                            <span className="ot-build-environment-detail-rules">
                                {display.detail} ({rules.length} {rules.length === 1 ? 'rule' : 'rules'})
                            </span>
                        </Tooltip> :
                        display.detail
                }
                {
                    hasPipelineLink(entry) &&
                    <>
                        {' · '}
                        <Link href={slotPipelineUri(pipeline.id)}
                              data-testid={`build-environment-pipeline-${slot.id}`}>
                            deployment #{pipeline.number}
                        </Link>
                    </>
                }
            </Typography.Text>
            <span className="ot-build-environment-current" data-testid={`build-environment-current-${slot.id}`}>
                {
                    display.deployed ?
                        <Typography.Text strong>this build</Typography.Text> :
                        current ?
                            <>
                                <BuildLink build={current.build} tooltipText="Build deployed in this environment now"/>
                                {' '}
                                <Typography.Text type="secondary">
                                    (<Link href={slotPipelineUri(current.pipeline.id)}>#{current.pipeline.number}</Link>)
                                </Typography.Text>
                            </> :
                            <Typography.Text type="secondary">nothing deployed</Typography.Text>
                }
            </span>
            <span className="ot-build-environment-actions">
                {
                    build && notReachedStates.includes(state) &&
                    <WhatsMissing
                        build={build}
                        slot={slot}
                        label={name}
                        testId={`build-readiness-slot-${slot.id}`}
                    />
                }
            </span>
        </li>
    )
}

/**
 * Where a build is, one row per slot of its project in environment order (#2307), each saying
 * first whether this build is deployed there.
 *
 * Every slot of the project is drawn, including the ones refusing the build: an environment missing
 * from the list would be indistinguishable from one which does not exist.
 *
 * @param {?Array} journey The entries of `Build.journey`, already in environment order
 * @param {?function} onSlotClick Called with a slot when its name is clicked - the caller opens the
 *   slot drawer
 * @param {?Object} build The build, with its `id`, for the "What's missing" control of the slots it
 *   has not reached yet
 * @param {?string} error The message of a failed journey query, which must not be read as "no slot"
 *   (#2075)
 */
export default function BuildEnvironmentRows({journey, onSlotClick, build, error}) {

    if (error) {
        return (
            <Alert
                type="error"
                showIcon
                title="Could not load the environments."
                description={error}
                data-testid="build-journey-error"
            />
        )
    }

    const entries = journey ?? []

    if (entries.length === 0) {
        return (
            <Typography.Text type="secondary" data-testid="build-journey-empty">
                This project has no deployment slot.
            </Typography.Text>
        )
    }

    return (
        <ol className="ot-build-environments" data-testid="build-journey-strip">
            {
                entries.map(entry => (
                    <EnvironmentRow
                        key={entry.slot.id}
                        entry={entry}
                        onSlotClick={onSlotClick}
                        build={build}
                    />
                ))
            }
        </ol>
    )
}
