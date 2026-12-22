import {Space, Tag} from "antd";
import AnnotatedDescription from "@components/common/AnnotatedDescription";
import PromotionLevel from "@components/promotionLevels/PromotionLevel";
import {BuildAutoPromotionConditions} from "@components/promotionLevels/AutoPromotionConditions";
import {notGrantedPromotionState} from "@components/promotionLevels/notGrantedPromotionStates";

/**
 * Title of the popover of a promotion level which a build does not have, with the state of the
 * promotion for the build - "Not granted" while it is not known.
 *
 * @param promotionLevel Promotion level
 * @param state State of the promotion for the build (`NotGrantedPromotionState`), if known
 */
export function NotGrantedPromotionLevelTitle({promotionLevel, state}) {
    // A level without auto promotion has no state
    const chip = notGrantedPromotionState(state) ?? {label: 'Not granted'}
    return (
        <Space data-testid={`promotion-level-not-granted-title-${promotionLevel.id}`}>
            <PromotionLevel
                promotionLevel={promotionLevel}
                displayText={true}
                displayTooltip={false}
            />
            <Tag color={chip.color} data-testid={`promotion-level-not-granted-state-${promotionLevel.id}`}>
                {chip.label}
            </Tag>
        </Space>
    )
}

/**
 * Content of the popover of a promotion level which a build does not have: the description of the
 * level and its auto promotion conditions, with their state for the build.
 *
 * The conditions are loaded by `useBuildAutoPromotionConditions`, by the popover showing this, which
 * waits for them before it opens (#2190).
 */
export function NotGrantedPromotionLevelContent({promotionLevel, conditions, testId}) {
    return (
        <div data-testid={testId}>
            <Space orientation="vertical">
                <AnnotatedDescription entity={promotionLevel}/>
                <BuildAutoPromotionConditions
                    promotionLevelId={promotionLevel.id}
                    conditions={conditions}
                />
            </Space>
        </div>
    )
}
