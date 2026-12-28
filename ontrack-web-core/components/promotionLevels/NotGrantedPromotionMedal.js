import {FaHourglassHalf, FaRegClock, FaShare} from "react-icons/fa";
import {PromotionLevelImage} from "@components/promotionLevels/PromotionLevelImage";
import {
    DEFAULT_NOT_GRANTED_STATE,
    notGrantedPromotionState
} from "@components/promotionLevels/notGrantedPromotionStates";

/**
 * Display of a state not granted, the missing one for a state which is not known.
 */
export const notGrantedMedalDisplay = state =>
    notGrantedPromotionState(state) ?? notGrantedPromotionState(DEFAULT_NOT_GRANTED_STATE)

/**
 * Class names of the element holding a `NotGrantedPromotionMedal` - the link of the branch builds
 * view, the button of the build page: the ring of a failed or blocked state is drawn on it.
 */
export const notGrantedMedalClassName = state =>
    ['ot-promotion-not-granted', notGrantedMedalDisplay(state).className].filter(Boolean).join(' ')

/**
 * The look of the medal of a promotion level which a build does not have, shared by the branch builds
 * view (`NotGrantedPromotionStep`) and the build page (#2307), so that a state reads the same in both.
 *
 * Missing, the dashed outline is what marks the state, and the greying is what makes it visible at a
 * glance. Failed (a required validation did not pass, #2280), the medal is in a red ring with a ✕
 * badge, the badge carrying the meaning without the colour. Blocked (a required validation is stuck,
 * #2283), an amber ring with an hourglass badge; pending (one is in flight), the dashed outline in
 * blue. Scheduled (a required validation waits for its scheduled run, #2284), a neutral clock badge;
 * superseded (its runs went to a newer build), a grey arrow badge.
 *
 * Only the medal and its badge: the element holding them, which gets `notGrantedMedalClassName`,
 * is the host's - it is the one to focus, and it names the state to assistive technologies.
 *
 * @param promotionLevel Promotion level the build does not have
 * @param state State of the promotion for the build (`NotGrantedPromotionState`), missing when not known
 * @param testId Prefix of the test IDs of the badges, followed by `-failed-badge`, `-blocked-badge`...
 * @param testIdSuffix Suffix of the test IDs of the badges, after the badge kind
 * @param size Size of the medal
 */
export default function NotGrantedPromotionMedal({
                                                     promotionLevel,
                                                     state = DEFAULT_NOT_GRANTED_STATE,
                                                     testId,
                                                     testIdSuffix,
                                                     size,
                                                 }) {
    const badgeTestId = kind => `${testId}-${kind}-badge-${testIdSuffix}`
    return (
        <>
            <span className="ot-promotion-not-granted-medal">
                <PromotionLevelImage promotionLevel={promotionLevel} size={size}/>
            </span>
            {
                state === 'FAILED' &&
                <span className="ot-promotion-failed-badge" aria-hidden="true" data-testid={badgeTestId('failed')}>✕</span>
            }
            {
                state === 'BLOCKED' &&
                <span className="ot-promotion-blocked-badge" aria-hidden="true" data-testid={badgeTestId('blocked')}>
                    <FaHourglassHalf focusable="false"/>
                </span>
            }
            {
                state === 'SCHEDULED' &&
                <span className="ot-promotion-scheduled-badge" aria-hidden="true" data-testid={badgeTestId('scheduled')}>
                    <FaRegClock focusable="false"/>
                </span>
            }
            {
                state === 'SUPERSEDED' &&
                <span className="ot-promotion-superseded-badge" aria-hidden="true" data-testid={badgeTestId('superseded')}>
                    <FaShare focusable="false"/>
                </span>
            }
        </>
    )
}
