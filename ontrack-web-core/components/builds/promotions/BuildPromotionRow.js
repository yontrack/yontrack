import {Spin, Tag, Typography} from "antd";
import Link from "next/link";
import {FaCheck, FaHourglassHalf, FaRegCircle, FaRegClock, FaShare, FaSyncAlt, FaTimes} from "react-icons/fa";
import {promotionLevelUri, promotionRunUri} from "@components/common/Links";
import {PromotionLevelImage} from "@components/promotionLevels/PromotionLevelImage";
import {notGrantedPromotionState} from "@components/promotionLevels/notGrantedPromotionStates";
import TimestampText from "@components/common/TimestampText";
import ActorBadge from "@components/common/actors/ActorBadge";
import EntityNotificationsBadge from "@components/extension/notifications/EntityNotificationsBadge";
import WhatsMissing from "@components/readiness/WhatsMissing";
import BuildPromoteAction from "@components/builds/BuildPromoteAction";
import NotGrantedPromotionMedal, {
    notGrantedMedalClassName
} from "@components/promotionLevels/NotGrantedPromotionMedal";
import {BuildPromotionPopover} from "@components/builds/promotions/BuildPromotionPopovers";
import PromotionRunDeleteAction from "@components/promotionRuns/PromotionRunDeleteAction";
import {allConditionsMet, GRANTED, NOT_GRANTED, notGrantedFact} from "@components/builds/promotions/buildPromotionRows";
import {isAuthorized} from "@components/common/authorizations";

/**
 * Icons of the states, so that a status tag never relies on its colour alone.
 */
const stateIcons = {
    [GRANTED]: <FaCheck aria-hidden="true"/>,
    FAILED: <FaTimes aria-hidden="true"/>,
    BLOCKED: <FaHourglassHalf aria-hidden="true"/>,
    PENDING: <FaSyncAlt aria-hidden="true"/>,
    SCHEDULED: <FaRegClock aria-hidden="true"/>,
    SUPERSEDED: <FaShare aria-hidden="true"/>,
    MISSING: <FaRegCircle aria-hidden="true"/>,
}

/**
 * Label and colour of the status of a row.
 */
export const rowStatusDisplay = (status) => {
    if (status === GRANTED) return {label: 'Granted', color: 'success'}
    if (status === NOT_GRANTED) return {label: 'Not granted'}
    return notGrantedPromotionState(status) ?? {label: 'Not granted'}
}

function RowStatus({promotionLevel, status}) {
    if (status === undefined) {
        return <Spin size="small"/>
    }
    const display = rowStatusDisplay(status)
    return (
        <Tag
            color={display.color}
            icon={stateIcons[status]}
            className="ot-build-promotion-status"
            data-testid={`build-promotion-status-${promotionLevel.id}`}
        >
            {display.label}
        </Tag>
    )
}

/**
 * The medal of a row, the place to hover, focus or tap for its popover.
 */
/**
 * Medal of a row, the trigger of its popover: the popover injects its handlers and its ref into
 * its child, which are passed on to the button (React 19: `ref` is a plain prop).
 */
function RowMedal({row, ref, ...triggerProps}) {
    const {promotionLevel, latestRun, status} = row
    if (latestRun) {
        return (
            <button
                {...triggerProps}
                ref={ref}
                type="button"
                className="ot-build-promotion-medal"
                aria-label={`${promotionLevel.name}: granted, show the promotion`}
                aria-haspopup="dialog"
                data-testid={`build-promotion-run-trigger-${promotionLevel.id}`}
            >
                <PromotionLevelImage promotionLevel={promotionLevel} size={20}/>
            </button>
        )
    }
    const state = status === NOT_GRANTED ? undefined : status
    return (
        <button
            {...triggerProps}
            ref={ref}
            type="button"
            className={`ot-build-promotion-medal ${notGrantedMedalClassName(state)}`}
            aria-label={`${promotionLevel.name}: ${rowStatusDisplay(status).label.toLowerCase()}, show the conditions`}
            aria-haspopup="dialog"
            data-testid={`build-promotion-level-trigger-${promotionLevel.id}`}
        >
            <NotGrantedPromotionMedal
                promotionLevel={promotionLevel}
                state={state}
                testId="build-promotion-level"
                testIdSuffix={promotionLevel.id}
                size={20}
            />
        </button>
    )
}

function RowFact({row}) {
    const {latestRun, conditions, promotionLevel} = row
    const testId = `build-promotion-fact-${promotionLevel.id}`
    if (latestRun) {
        return (
            <span className="ot-build-promotion-fact" data-testid={testId}>
                <TimestampText value={latestRun.creation?.time} format="MMM DD, HH:mm"/>
                {' '}
                <ActorBadge signature={latestRun.creation} prefix="by"/>
                {
                    row.runs.length > 1 &&
                    <span className="ot-build-promotion-fact-runs"> · {row.runs.length} promotions</span>
                }
            </span>
        )
    }
    const fact = notGrantedFact(conditions)
    return fact ?
        <span className="ot-build-promotion-fact" data-testid={testId}>{fact}</span> :
        <span className="ot-build-promotion-fact"/>
}

/**
 * One row of the Promotions section of the build page (#2307), about 34px high: the medal, the name
 * of the level linking to its page, its status, one short fact and compact actions.
 *
 * The medal and the status open the popover of the row - the branch builds view's, for a level not
 * granted, and the build page's `PromotionRunPopover` for a granted one.
 *
 * @param build Build, with its `authorizations`
 * @param row Row, from `buildPromotionRows`
 * @param onChange Called when a promotion has been created or deleted from the row
 */
export default function BuildPromotionRow({build, row, onChange}) {
    const {promotionLevel, latestRun, status} = row
    const granted = status === GRANTED
    const canPromote = isAuthorized(build, 'build', 'promote')
    const ready = !granted && allConditionsMet(row.conditions)
    return (
        <li
            className={[
                'ot-build-promotion-row',
                granted ? `promotion-run-pl-${promotionLevel.id}` : 'ot-build-promotion-row-not-granted',
            ].join(' ')}
            data-testid={`build-promotion-row-${promotionLevel.id}`}
        >
            <BuildPromotionPopover build={build} row={row} onChange={onChange}>
                <RowMedal row={row}/>
            </BuildPromotionPopover>
            <Link
                href={promotionLevelUri(promotionLevel)}
                className="ot-build-promotion-name"
                data-testid={`build-promotion-name-${promotionLevel.id}`}
            >
                {promotionLevel.name}
            </Link>
            {/* A second way into the same popover, for the pointer and for touch; the medal is the one to focus */}
            <BuildPromotionPopover build={build} row={row} onChange={onChange}>
                <span className="ot-build-promotion-status-trigger">
                    <RowStatus promotionLevel={promotionLevel} status={status}/>
                </span>
            </BuildPromotionPopover>
            <Typography.Text type="secondary" className="ot-build-promotion-fact-cell">
                <RowFact row={row}/>
            </Typography.Text>
            <span className="ot-build-promotion-actions">
                {
                    !granted &&
                    // What the build still lacks to reach this level (#2023)
                    <WhatsMissing
                        build={build}
                        promotionLevel={promotionLevel}
                        label={promotionLevel.name}
                        testId={`build-readiness-pl-${promotionLevel.id}`}
                        readyAction={
                            canPromote ?
                                <BuildPromoteAction
                                    build={build}
                                    promotionLevel={promotionLevel}
                                    presentation="button"
                                    testId={`build-readiness-promote-${promotionLevel.id}`}
                                    onPromotion={onChange}
                                /> : undefined
                        }
                    />
                }
                {
                    granted &&
                    <EntityNotificationsBadge
                        entityType="PROMOTION_RUN"
                        entityId={latestRun.id}
                        href={promotionRunUri(latestRun)}
                    />
                }
                {
                    canPromote &&
                    <BuildPromoteAction
                        build={build}
                        promotionLevel={promotionLevel}
                        presentation="compact"
                        tooltip={granted ? `Promote again to ${promotionLevel.name}` : `Promote to ${promotionLevel.name}`}
                        className={ready ? 'ot-build-promotion-action ot-build-promotion-action-ready' : 'ot-build-promotion-action'}
                        onPromotion={onChange}
                    />
                }
                {
                    granted && isAuthorized(latestRun, 'promotion_run', 'delete') &&
                    <PromotionRunDeleteAction
                        promotionRun={latestRun}
                        presentation="compact"
                        className="ot-build-promotion-action"
                        onDeletion={onChange}
                    />
                }
            </span>
        </li>
    )
}
