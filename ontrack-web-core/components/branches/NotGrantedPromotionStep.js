import {Popover} from "antd";
import {FaHourglassHalf, FaRegClock, FaShare} from "react-icons/fa";
import Link from "next/link";
import {promotionLevelUri} from "@components/common/Links";
import {PromotionLevelImage} from "@components/promotionLevels/PromotionLevelImage";
import {
    NotGrantedPromotionLevelContent,
    NotGrantedPromotionLevelTitle
} from "@components/promotionLevels/NotGrantedPromotionLevel";
import {useBuildAutoPromotionConditions} from "@components/promotionLevels/AutoPromotionConditions";
import {useLoadedPopover} from "@components/common/useLoadedPopover";
import {
    DEFAULT_NOT_GRANTED_STATE,
    notGrantedPromotionState
} from "@components/promotionLevels/notGrantedPromotionStates";

/**
 * Medal of a promotion level which a build does not have yet, in the branch builds view: the place to
 * hover, or to focus, to see what the build still needs to reach this level.
 *
 * Missing, the dashed outline is what marks the state, and the greying is what makes it visible at a
 * glance. Failed (a required validation did not pass, #2280), the medal is in a red ring with a ✕
 * badge, the badge carrying the meaning without the colour. Blocked (a required validation is stuck, #2283),
 * an amber ring with an hourglass badge; pending (one is in flight), the dashed outline in blue. Scheduled
 * (a required validation waits for its scheduled run, #2284), a neutral clock badge; superseded (its runs
 * went to a newer build), a grey arrow badge.
 *
 * @param build Build
 * @param promotionLevel Promotion level the build does not have
 * @param state State of the promotion for the build (`NotGrantedPromotionState`), missing when not known
 */
export default function NotGrantedPromotionStep({build, promotionLevel, state = DEFAULT_NOT_GRANTED_STATE}) {
    const display = notGrantedPromotionState(state) ?? notGrantedPromotionState(DEFAULT_NOT_GRANTED_STATE)
    const failed = state === 'FAILED'
    const blocked = state === 'BLOCKED'
    const scheduled = state === 'SCHEDULED'
    const superseded = state === 'SUPERSEDED'
    // The popover opens with its content, not before (#2190)
    const popover = useLoadedPopover()
    const autoPromotion = useBuildAutoPromotionConditions(build.id, promotionLevel.id, {condition: popover.requested})
    return (
        <Popover
            {...popover.props(autoPromotion.loaded)}
            trigger={['hover', 'focus']}
            // Once loaded, the state of the conditions the popover lists, which can be more recent
            title={
                <NotGrantedPromotionLevelTitle
                    promotionLevel={promotionLevel}
                    state={autoPromotion.conditions?.state ?? state}
                />
            }
            content={
                <NotGrantedPromotionLevelContent
                    promotionLevel={promotionLevel}
                    conditions={autoPromotion.conditions}
                    testId={`branch-promotion-level-popover-${build.id}-${promotionLevel.id}`}
                />
            }
        >
            <Link
                href={promotionLevelUri(promotionLevel)}
                className={['ot-promotion-not-granted', display.className].filter(Boolean).join(' ')}
                aria-label={`${promotionLevel.name}: ${display.label.toLowerCase()}`}
                data-testid={`branch-promotion-level-trigger-${build.id}-${promotionLevel.id}`}
            >
                <span className="ot-promotion-not-granted-medal">
                    <PromotionLevelImage promotionLevel={promotionLevel}/>
                </span>
                {
                    failed &&
                    <span
                        className="ot-promotion-failed-badge"
                        aria-hidden="true"
                        data-testid={`branch-promotion-level-failed-badge-${build.id}-${promotionLevel.id}`}
                    >✕</span>
                }
                {
                    blocked &&
                    <span
                        className="ot-promotion-blocked-badge"
                        aria-hidden="true"
                        data-testid={`branch-promotion-level-blocked-badge-${build.id}-${promotionLevel.id}`}
                    ><FaHourglassHalf focusable="false"/></span>
                }
                {
                    scheduled &&
                    <span
                        className="ot-promotion-scheduled-badge"
                        aria-hidden="true"
                        data-testid={`branch-promotion-level-scheduled-badge-${build.id}-${promotionLevel.id}`}
                    ><FaRegClock focusable="false"/></span>
                }
                {
                    superseded &&
                    <span
                        className="ot-promotion-superseded-badge"
                        aria-hidden="true"
                        data-testid={`branch-promotion-level-superseded-badge-${build.id}-${promotionLevel.id}`}
                    ><FaShare focusable="false"/></span>
                }
            </Link>
        </Popover>
    )
}
