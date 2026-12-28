import {Popover} from "antd";
import Link from "next/link";
import {promotionLevelUri} from "@components/common/Links";
import {
    NotGrantedPromotionLevelContent,
    NotGrantedPromotionLevelTitle
} from "@components/promotionLevels/NotGrantedPromotionLevel";
import {useBuildAutoPromotionConditions} from "@components/promotionLevels/AutoPromotionConditions";
import {useLoadedPopover} from "@components/common/useLoadedPopover";
import {DEFAULT_NOT_GRANTED_STATE} from "@components/promotionLevels/notGrantedPromotionStates";
import NotGrantedPromotionMedal, {
    notGrantedMedalClassName,
    notGrantedMedalDisplay
} from "@components/promotionLevels/NotGrantedPromotionMedal";

/**
 * Medal of a promotion level which a build does not have yet, in the branch builds view: the place to
 * hover, or to focus, to see what the build still needs to reach this level.
 *
 * The medal itself is `NotGrantedPromotionMedal`, shared with the build page (#2307).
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
    const display = notGrantedMedalDisplay(state)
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
                className={notGrantedMedalClassName(state)}
                aria-label={`${promotionLevel.name}: ${display.label.toLowerCase()}`}
                data-testid={`branch-promotion-level-trigger-${build.id}-${promotionLevel.id}`}
            >
                <NotGrantedPromotionMedal
                    promotionLevel={promotionLevel}
                    state={state}
                    testId="branch-promotion-level"
                    testIdSuffix={`${build.id}-${promotionLevel.id}`}
                />
            </Link>
        </Popover>
    )
}
