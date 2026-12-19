import Link from "next/link";
import PromotionLevel from "@components/promotionLevels/PromotionLevel";
import {promotionRunUri} from "@components/common/Links";
import {entityWithId} from "@components/dashboards/view/entities";

/**
 * `PromotionBadge` block: a promotion level read in the result of the query, as its image and its
 * name, linked to a promotion run when one is given.
 *
 * It draws nothing of its own: the level is the `PromotionLevel` of the rest of the UI, the way
 * `PromotionRun` shows it. The query must select the `id`, the `name` and the `image` of the level,
 * and the `id` of the run.
 */
export default function PromotionBadgeBlock({options}) {
    const promotionLevel = entityWithId(options.promotionLevel)
    // No level to show: it is not in the result, or was queried without its id
    if (!promotionLevel) {
        return null
    }
    const badge = <PromotionLevel
        promotionLevel={promotionLevel}
        displayTooltip={false}
        displayText={true}
    />
    const promotionRun = entityWithId(options.promotionRun)
    return promotionRun ? <Link href={promotionRunUri(promotionRun)}>{badge}</Link> : badge
}
