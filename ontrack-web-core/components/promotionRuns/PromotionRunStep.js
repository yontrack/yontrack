import {Popover, Space, Typography} from "antd";
import PromotionLevelLink from "@components/promotionLevels/PromotionLevelLink";
import TimestampText from "@components/common/TimestampText";
import AnnotatedDescription from "@components/common/AnnotatedDescription";
import EntityNotificationsBadge, {useEntityNotificationCounts} from "@components/extension/notifications/EntityNotificationsBadge";
import {promotionRunUri} from "@components/common/Links";
import {isAuthorized} from "@components/common/authorizations";
import BuildPromoteAction from "@components/builds/BuildPromoteAction";
import PromotionRunDeleteAction from "@components/promotionRuns/PromotionRunDeleteAction";
import Link from "next/link";
import {PromotionLevelImage} from "@components/promotionLevels/PromotionLevelImage";
import React from "react";
import PromotionRunFieldValues from "@components/promotionRuns/PromotionRunFieldValues";
import {
    PromotionRunAutoPromotionConditions,
    usePromotionRunAutoPromotionConditions
} from "@components/promotionLevels/AutoPromotionConditions";
import {useLoadedPopover} from "@components/common/useLoadedPopover";
import ActorBadge from "@components/common/actors/ActorBadge";

/**
 * Representation of a promotion run to place in a list of steps.
 *
 * @param run Promotion run
 * @param onChange Function to call when the promotion run triggers an action (delete or promotion)
 */
export default function PromotionRunStep({run, onChange}) {
    // The popover opens with its content, not before (#2190)
    const popover = useLoadedPopover()
    const autoPromotion = usePromotionRunAutoPromotionConditions(run.id, {condition: popover.requested})
    // Once for the corner count of the medal and for the popover
    const notifications = useEntityNotificationCounts('PROMOTION_RUN', run.id)
    return (
        <>
            <Popover
                {...popover.props(autoPromotion.loaded && notifications.loaded)}
                content={
                    <div data-testid={`promotion-run-popover-${run.id}`}>
                        <Space orientation="vertical">
                            <PromotionLevelLink promotionLevel={run.promotionLevel}/>
                            <Typography.Text>Promoted <ActorBadge signature={run.creation} prefix="by" testId={`promotion-run-actor-${run.id}`}/></Typography.Text>
                            <TimestampText value={run.creation.time}/>
                            <AnnotatedDescription entity={run}/>
                            {
                                run.fieldValues?.length > 0 &&
                                <PromotionRunFieldValues
                                    fields={run.promotionLevel.fields}
                                    fieldValues={run.fieldValues}
                                />
                            }
                            <PromotionRunAutoPromotionConditions
                                promotionRunId={run.id}
                                conditions={autoPromotion.conditions}
                            />
                            <EntityNotificationsBadge
                                entityType="PROMOTION_RUN"
                                entityId={run.id}
                                href={promotionRunUri(run)}
                                showText={true}
                                counts={notifications.counts}
                            />
                            <Space>
                                {/* Repromoting */}
                                {
                                    isAuthorized(run, 'build', 'promote') ?
                                        <BuildPromoteAction
                                            build={run.build}
                                            promotionLevel={run.promotionLevel}
                                            onPromotion={onChange}
                                        /> : undefined

                                }
                                {/* Deleting the promotion */}
                                {
                                    isAuthorized(run, 'promotion_run', 'delete') ?
                                        <PromotionRunDeleteAction
                                            promotionRun={run}
                                            onDeletion={onChange}
                                        /> : undefined
                                }
                            </Space>
                        </Space>
                    </div>
                }
            >
                <Link href={promotionRunUri(run)} className={`promotion-run-pl-${run.promotionLevel.id}`} data-testid={`promotion-run-link-${run.id}`}>
                    <EntityNotificationsBadge
                        entityType="PROMOTION_RUN"
                        entityId={run.id}
                        href={promotionRunUri(run)}
                        counts={notifications.counts}
                    >
                        <PromotionLevelImage promotionLevel={run.promotionLevel}/>
                    </EntityNotificationsBadge>
                </Link>
            </Popover>
        </>
    )
}