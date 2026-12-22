import React, {useState} from "react";
import {Popover, Space, Timeline, Typography} from "antd";
import dayjs from "dayjs";
import AnnotatedDescription from "@components/common/AnnotatedDescription";
import PromotionLevel from "@components/promotionLevels/PromotionLevel";
import BuildPromoteAction from "@components/builds/BuildPromoteAction";
import {isAuthorized} from "@components/common/authorizations";
import PromotionRunDeleteAction from "@components/promotionRuns/PromotionRunDeleteAction";
import {useQuery} from "@components/services/GraphQL";
import GridCell from "@components/grid/GridCell";
import PromotionRunLink from "@components/promotionRuns/PromotionRunLink";
import {FaCog} from "react-icons/fa";
import EntityNotificationsBadge from "@components/extension/notifications/EntityNotificationsBadge";
import {promotionLevelUri, promotionRunUri} from "@components/common/Links";
import Link from "next/link";
import TimestampText from "@components/common/TimestampText";
import PromotionRunFieldValues from "@components/promotionRuns/PromotionRunFieldValues";
import {
    PromotionRunAutoPromotionConditions,
    useBuildAutoPromotionConditions,
    usePromotionRunAutoPromotionConditions
} from "@components/promotionLevels/AutoPromotionConditions";
import {useLoadedPopover} from "@components/common/useLoadedPopover";
import {
    NotGrantedPromotionLevelContent,
    NotGrantedPromotionLevelTitle
} from "@components/promotionLevels/NotGrantedPromotionLevel";
import WhatsMissing from "@components/readiness/WhatsMissing";
import {gqlSignatureActorFields} from "@components/common/actors/actors";
import ActorBadge from "@components/common/actors/ActorBadge";

/**
 * Popover of a promotion of the build. It opens with its content, not before (#2190).
 */
function PromotionRunPopover({run, children}) {
    const popover = useLoadedPopover()
    const autoPromotion = usePromotionRunAutoPromotionConditions(run.id, {condition: popover.requested})
    return (
        <Popover
            {...popover.props(autoPromotion.loaded)}
            content={
                <div data-testid={`build-promotion-run-popover-${run.id}`}>
                    <Space orientation="vertical">
                        <Typography.Text>Promoted <ActorBadge signature={run.creation} prefix="by" testId={`build-promotion-run-actor-${run.id}`}/></Typography.Text>
                        <TimestampText value={run.creation?.time}/>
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
                    </Space>
                </div>
            }
        >
            {children}
        </Popover>
    )
}

/**
 * Popover of a promotion level the build does not have. It opens with its content, not before (#2190).
 */
function NotGrantedPopover({build, promotionLevel, children}) {
    const popover = useLoadedPopover()
    const autoPromotion = useBuildAutoPromotionConditions(build.id, promotionLevel.id, {condition: popover.requested})
    return (
        <Popover
            {...popover.props(autoPromotion.loaded)}
            title={
                <NotGrantedPromotionLevelTitle
                    promotionLevel={promotionLevel}
                    state={autoPromotion.conditions?.state}
                />
            }
            content={
                <NotGrantedPromotionLevelContent
                    promotionLevel={promotionLevel}
                    conditions={autoPromotion.conditions}
                    testId={`build-promotion-level-popover-${promotionLevel.id}`}
                />
            }
        >
            {children}
        </Popover>
    )
}

const query = `
    query BuildPromotions($buildId: Int!) {
        build(id: $buildId) {
            authorizations {
                name
                action
                authorized
            }
            branch {
                promotionLevels {
                    id
                    name
                    image
                    description
                    annotatedDescription
                }
            }
            promotionRuns {
                id
                creation {
                    time
                    user
                    ${gqlSignatureActorFields}
                }
                authorizations {
                    name
                    action
                    authorized
                }
                description
                annotatedDescription
                promotionLevel {
                    id
                    fields {
                        name
                        displayName
                        type
                    }
                }
                fieldValues {
                    name
                    value
                }
            }
        }
    }
`

/**
 * Listing the promotions and only the promotions of a build.
 */
export default function BuildContentPromotions({build}) {

    const [reloadCount, setReloadCount] = useState(0)

    const reload = () => {
        setReloadCount(prev => prev + 1)
    }

    const {data, loading} = useQuery(query, {
        variables: {buildId: Number(build.id)},
        deps: [build.id, reloadCount],
    })

    const buildData = data?.build
    const promotionLevels = buildData?.branch?.promotionLevels ?? []
    const runs = buildData?.promotionRuns ?? []

    const items = promotionLevels.flatMap(promotionLevel => {
        const plRuns = runs
            .filter(run => run.promotionLevel.id === promotionLevel.id)
            .sort((a, b) => (a.creation?.time ?? '').localeCompare(b.creation?.time ?? ''))

        if (plRuns.length > 0) {
            return plRuns.map(run => ({
                title: <Space className={`promotion-run-pl-${run.promotionLevel.id}`}>
                    {/* Information about the promotion */}
                    <PromotionRunPopover run={run}>
                        <span data-testid={`build-promotion-run-trigger-${run.promotionLevel.id}`}>
                            {run.creation?.time ? dayjs(run.creation.time).format("YYYY MMM DD, HH:mm") : ''}
                        </span>
                    </PromotionRunPopover>
                    {/* Repeating the promotion */}
                    {
                        isAuthorized(buildData, 'build', 'promote') ?
                            <BuildPromoteAction
                                build={build}
                                promotionLevel={promotionLevel}
                                tooltip={`Promotes the build again to ${promotionLevel.name}`}
                                onPromotion={reload}
                            /> : undefined
                    }
                    {/* Link to the promotion run */}
                    {
                        run &&
                        <PromotionRunLink
                            promotionRun={run}
                            text={<FaCog/>}
                        />
                    }
                    {/* Deleting the promotion */}
                    {
                        isAuthorized(run, 'promotion_run', 'delete') ?
                            <PromotionRunDeleteAction
                                promotionRun={run}
                                onDeletion={reload}
                            /> : undefined
                    }
                </Space>,
                content: <Space>
                    <Popover title={promotionLevel.name}
                             content={<AnnotatedDescription entity={promotionLevel}/>}>
                        <Link href={promotionLevelUri(promotionLevel)}>
                            <Typography.Text>{promotionLevel.name}</Typography.Text>
                        </Link>
                    </Popover>
                    <EntityNotificationsBadge
                        entityType="PROMOTION_RUN"
                        entityId={run.id}
                        href={promotionRunUri(run)}
                    />
                </Space>,
                icon: <PromotionLevel
                    promotionLevel={promotionLevel}
                    size={16}
                    displayTooltip={false}
                />,
            }))
        } else {
            const canPromote = isAuthorized(buildData, 'build', 'promote')
            return [{
                title: <Space size={4}>
                    {/* What the build still lacks to reach this level (#2023) */}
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
                                    onPromotion={reload}
                                /> : undefined
                        }
                    />
                    {
                        canPromote &&
                        <BuildPromoteAction
                            build={build}
                            promotionLevel={promotionLevel}
                            onPromotion={reload}
                        />
                    }
                </Space>,
                content: <NotGrantedPopover build={build} promotionLevel={promotionLevel}>
                    <Link
                        href={promotionLevelUri(promotionLevel)}
                        data-testid={`build-promotion-level-trigger-${promotionLevel.id}`}
                    >
                        <Typography.Text type="secondary">{promotionLevel.name}</Typography.Text>
                    </Link>
                </NotGrantedPopover>,
                icon: <PromotionLevel
                    promotionLevel={promotionLevel}
                    size={16}
                    displayTooltip={false}
                />,
            }]
        }
    })

    return (
        <>
            <GridCell id="promotions" title="Promotions" loading={loading} padding={true}>
                <Timeline
                    mode="end"
                    reverse={true}
                    items={items}
                />
            </GridCell>
        </>
    )
}
