import {Divider, Popover, Space, Typography} from "antd";
import AnnotatedDescription from "@components/common/AnnotatedDescription";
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
import ActorBadge from "@components/common/actors/ActorBadge";
import Link from "next/link";
import {promotionRunUri} from "@components/common/Links";
import {isAuthorized} from "@components/common/authorizations";
import PromotionRunDeleteAction from "@components/promotionRuns/PromotionRunDeleteAction";

/**
 * How the popover of a promotion row opens: on hover and on focus, and on click for touch (#2307).
 */
const triggers = ['hover', 'focus', 'click']

/**
 * The earlier runs of a level promoted several times, in the popover of its latest run: when and by
 * whom, each one linked to its page, and deleted from there when authorized.
 */
function EarlierPromotionRuns({runs, onChange}) {
    return (
        <div data-testid="build-promotion-earlier-runs">
            <Divider size="small"/>
            <Typography.Text strong>Earlier promotions</Typography.Text>
            <ul className="ot-build-promotion-earlier-runs">
                {
                    runs.map(run => (
                        <li key={run.id} data-testid={`build-promotion-earlier-run-${run.id}`}>
                            <Link href={promotionRunUri(run)}>
                                <TimestampText value={run.creation?.time}/>
                            </Link>
                            <Typography.Text type="secondary">
                                <ActorBadge signature={run.creation} prefix="by"/>
                            </Typography.Text>
                            {
                                isAuthorized(run, 'promotion_run', 'delete') &&
                                <PromotionRunDeleteAction
                                    promotionRun={run}
                                    presentation="compact"
                                    className="ot-build-promotion-action"
                                    onDeletion={onChange}
                                />
                            }
                        </li>
                    ))
                }
            </ul>
        </div>
    )
}

/**
 * Popover of a promotion of the build: the one the build page always had, which opens with its
 * content, not before (#2190) - plus the earlier runs of the level, when it was promoted several times.
 */
export function PromotionRunPopover({run, earlierRuns = [], onChange, children}) {
    const popover = useLoadedPopover()
    const autoPromotion = usePromotionRunAutoPromotionConditions(run.id, {condition: popover.requested})
    return (
        <Popover
            {...popover.props(autoPromotion.loaded)}
            trigger={triggers}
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
                    {
                        earlierRuns.length > 0 &&
                        <EarlierPromotionRuns runs={earlierRuns} onChange={onChange}/>
                    }
                </div>
            }
        >
            {children}
        </Popover>
    )
}

/**
 * Popover of a promotion level the build does not have: exactly the one of the branch builds view
 * (`NotGrantedPromotionStep`). It opens with its content, not before (#2190).
 *
 * @param build Build
 * @param promotionLevel Promotion level the build does not have
 * @param state State of the promotion known by the row, until the popover has loaded a fresher one
 */
export function NotGrantedPopover({build, promotionLevel, state, children}) {
    const popover = useLoadedPopover()
    const autoPromotion = useBuildAutoPromotionConditions(build.id, promotionLevel.id, {condition: popover.requested})
    return (
        <Popover
            {...popover.props(autoPromotion.loaded)}
            trigger={triggers}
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
                    testId={`build-promotion-level-popover-${promotionLevel.id}`}
                />
            }
        >
            {children}
        </Popover>
    )
}

/**
 * The popover of a promotion row, whichever the row is.
 */
export function BuildPromotionPopover({build, row, onChange, children}) {
    return row.latestRun ?
        <PromotionRunPopover run={row.latestRun} earlierRuns={row.runs.slice(1)} onChange={onChange}>
            {children}
        </PromotionRunPopover> :
        <NotGrantedPopover build={build} promotionLevel={row.promotionLevel} state={row.conditions?.state}>
            {children}
        </NotGrantedPopover>
}
