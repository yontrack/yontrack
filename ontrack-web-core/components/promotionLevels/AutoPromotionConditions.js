import {Space, Spin, Tag, Typography} from "antd";
import {EXPECTATION_DISPLAY, gqlValidationScheduleFields, isScheduledOnLatestBuild} from "@components/branches/validationExpectations";
import {ManualTrigger} from "@components/branches/ValidationRunCellState";
import Link from "next/link";
import {gql} from "graphql-request";
import {useQuery} from "@components/services/GraphQL";
import ValidationStamp from "@components/validationStamps/ValidationStamp";
import PromotionLevel from "@components/promotionLevels/PromotionLevel";
import ValidationRunStatus from "@components/validationRuns/ValidationRunStatus";
import {promotionRunUri, validationRunUri} from "@components/common/Links";

/**
 * Conditions of an auto promotion, as `autoPromotionConditions` returns them.
 *
 * Two variants, which expect the matching shape of conditions:
 *
 * - **plain** (`PromotionLevel.autoPromotionConditions`) - the required validation stamps and
 *   promotion levels alone;
 * - **with build** (`withBuild`, `PromotionRun.autoPromotionConditions` or
 *   `Build.autoPromotionConditions`) - each of them with its state for the build, a link to the run
 *   when there is one, and a summary line.
 *
 * These are the *current* conditions and states, not a record of what triggered a promotion.
 */
export default function AutoPromotionConditions({conditions, withBuild = false}) {
    const validationStamps = conditions.validationStamps ?? []
    const promotionLevels = conditions.promotionLevels ?? []
    return (
        <Space orientation="vertical" data-testid="auto-promotion-conditions" style={{maxWidth: '32em'}}>
            {
                withBuild && <AutoPromotionSummary validationStamps={validationStamps} promotionLevels={promotionLevels}/>
            }
            {
                validationStamps.length > 0 && <>
                    <Typography.Text strong>Validations</Typography.Text>
                    <Space orientation="vertical" size={4}>
                        {
                            validationStamps.map(item => withBuild ?
                                <ValidationStampCondition key={item.validationStamp.id} condition={item}/> :
                                <ValidationStampRow key={item.id} validationStamp={item}/>
                            )
                        }
                    </Space>
                </>
            }
            {
                promotionLevels.length > 0 && <>
                    <Typography.Text strong>Promotions</Typography.Text>
                    <Space orientation="vertical" size={4}>
                        {
                            promotionLevels.map(item => withBuild ?
                                <PromotionLevelCondition key={item.promotionLevel.id} condition={item}/> :
                                <PromotionLevelRow key={item.id} promotionLevel={item}/>
                            )
                        }
                    </Space>
                </>
            }
            <AutoPromotionPatterns conditions={conditions}/>
            {
                conditions.autoRevoke &&
                <Typography.Text type="secondary">
                    Revoked when a prerequisite is no longer valid
                </Typography.Text>
            }
        </Space>
    )
}

function AutoPromotionSummary({validationStamps, promotionLevels}) {
    const parts = []
    if (validationStamps.length > 0) {
        const passed = validationStamps.filter(it => it.passed).length
        const noun = validationStamps.length === 1 ? 'validation' : 'validations'
        parts.push(`${passed}/${validationStamps.length} ${noun} passed`)
    }
    if (promotionLevels.length > 0) {
        const granted = promotionLevels.filter(it => it.promotionRun).length
        const noun = promotionLevels.length === 1 ? 'promotion' : 'promotions'
        parts.push(`${granted}/${promotionLevels.length} ${noun} granted`)
    }
    return parts.length > 0 ?
        <Typography.Text data-testid="auto-promotion-summary">{parts.join(' · ')}</Typography.Text> :
        null
}

function AutoPromotionPatterns({conditions}) {
    const parts = []
    if (conditions.include) {
        parts.push(<span key="include">Include <Typography.Text code>{conditions.include}</Typography.Text></span>)
    }
    if (conditions.exclude) {
        parts.push(<span key="exclude">Exclude <Typography.Text code>{conditions.exclude}</Typography.Text></span>)
    }
    return parts.length > 0 ?
        <Typography.Text type="secondary" data-testid="auto-promotion-patterns">
            <Space size={8} wrap>{parts}</Space>
        </Typography.Text> :
        null
}

function ValidationStampRow({validationStamp}) {
    return <span data-testid={`auto-promotion-vs-${validationStamp.name}`}>
        <ValidationStamp validationStamp={validationStamp} displayTooltip={false}/>
    </span>
}

function PromotionLevelRow({promotionLevel}) {
    return <span data-testid={`auto-promotion-pl-${promotionLevel.name}`}>
        <PromotionLevel promotionLevel={promotionLevel} displayText={true} displayTooltip={false}/>
    </span>
}

function ValidationStampCondition({condition}) {
    const {validationStamp, lastRun, failed, expectation} = condition
    const stamp = <ValidationStamp
        validationStamp={validationStamp}
        displayLink={false}
        displayTooltip={false}
    />
    return <span data-testid={`auto-promotion-vs-${validationStamp.name}`}>
        {
            lastRun ?
                <Link href={validationRunUri(lastRun)} data-testid={`auto-promotion-vs-link-${validationStamp.name}`}>
                    <Space size={8}>
                        {stamp}
                        <ValidationRunStatus status={lastRun.lastStatus} tooltip={false}/>
                        {
                            // The latest run does not pass for the auto promotion (#2280)
                            failed &&
                            <Tag color="error" data-testid={`auto-promotion-vs-failed-${validationStamp.name}`}>
                                Failed
                            </Tag>
                        }
                    </Space>
                </Link> :
                <Space size={8}>
                    <span style={{opacity: 0.5}}>{stamp}</span>
                    {
                        // Expected and not reported yet (#2283)
                        expectation ?
                            <Tag
                                color={EXPECTATION_DISPLAY[expectation].color}
                                data-testid={`auto-promotion-vs-${expectation.toLowerCase().replace('_', '-')}-${validationStamp.name}`}
                            >
                                {EXPECTATION_DISPLAY[expectation].label}
                            </Tag> :
                            <Tag>Not run</Tag>
                    }
                    {
                        // Only runs on a schedule, on the latest build of the branch: how to run it now (#2284)
                        expectation && isScheduledOnLatestBuild(validationStamp) &&
                        <ManualTrigger schedule={validationStamp.validationSchedule}/>
                    }
                </Space>
        }
    </span>
}

function PromotionLevelCondition({condition}) {
    const {promotionLevel, promotionRun} = condition
    const level = <PromotionLevel promotionLevel={promotionLevel} displayText={true} displayTooltip={false}/>
    return <span data-testid={`auto-promotion-pl-${promotionLevel.name}`}>
        {
            promotionRun ?
                <Link href={promotionRunUri(promotionRun)} data-testid={`auto-promotion-pl-link-${promotionLevel.name}`}>
                    {level}
                </Link> :
                <Space size={8}>
                    <span style={{opacity: 0.5}}>{level}</span>
                    <Tag>Not granted</Tag>
                </Space>
        }
    </span>
}

const entityFields = `
    id
    name
    image
`

const patternsFields = `
    include
    exclude
    autoRevoke
`

const buildConditionsFields = `
    ${patternsFields}
    state
    validationStamps {
        validationStamp {
            ${entityFields}
            ${gqlValidationScheduleFields}
        }
        passed
        failed
        expectation
        lastRun {
            id
            lastStatus {
                statusID {
                    id
                    name
                }
            }
        }
    }
    promotionLevels {
        promotionLevel { ${entityFields} }
        promotionRun { id }
    }
`

const plainConditionsFields = `
    ${patternsFields}
    validationStamps { ${entityFields} }
    promotionLevels { ${entityFields} }
`

/**
 * Loads and displays the conditions of the auto promotion of a promotion level.
 *
 * Meant to be mounted lazily (inside a popover): the query runs when the component mounts.
 */
export function PromotionLevelAutoPromotionConditions({promotionLevelId}) {
    const {data: conditions, loading, finished} = useQuery(
        gql`
            query PromotionLevelAutoPromotionConditions($id: Int!) {
                promotionLevel(id: $id) {
                    autoPromotionConditions {
                        ${plainConditionsFields}
                    }
                }
            }
        `,
        {
            variables: {id: Number(promotionLevelId)},
            deps: [promotionLevelId],
            dataFn: data => data.promotionLevel?.autoPromotionConditions,
        }
    )
    if (loading || !finished) {
        return <Spin size="small"/>
    }
    return conditions ?
        <AutoPromotionConditions conditions={conditions}/> :
        <Typography.Text type="secondary">No auto promotion condition</Typography.Text>
}

/**
 * Loads the conditions of the auto promotion of the promotion level of a run, with their state for
 * the run's build - for `PromotionRunAutoPromotionConditions`.
 *
 * @param promotionRunId ID of the promotion run
 * @param condition Whether to load them - the popover showing them being asked for (`useLoadedPopover`)
 * @return `conditions` (null when the promotion level has no auto promotion) and whether they are `loaded`
 */
export function usePromotionRunAutoPromotionConditions(promotionRunId, {condition = true} = {}) {
    const {data: conditions, loading, finished} = useQuery(
        gql`
            query PromotionRunAutoPromotionConditions($id: Int!) {
                promotionRuns(id: $id) {
                    autoPromotionConditions {
                        ${buildConditionsFields}
                    }
                }
            }
        `,
        {
            variables: {id: Number(promotionRunId)},
            deps: [promotionRunId],
            condition,
            dataFn: data => data.promotionRuns?.[0]?.autoPromotionConditions,
        }
    )
    return {conditions, loaded: finished && !loading}
}

/**
 * Displays the conditions of the auto promotion of the promotion level of a run, with their state
 * for the run's build, under a "Auto promotion conditions" title.
 *
 * Displays nothing when the promotion level has no auto promotion.
 *
 * The conditions are loaded by `usePromotionRunAutoPromotionConditions`, by whatever shows this, so
 * that a popover can wait for them before it opens (#2190).
 */
export function PromotionRunAutoPromotionConditions({promotionRunId, conditions}) {
    return <BuildConditionsSection
        conditions={conditions}
        testId={`promotion-run-auto-promotion-conditions-${promotionRunId}`}
    />
}

/**
 * Loads the conditions of the auto promotion of a promotion level, with their state for a build,
 * whether the build is promoted to this level or not - for `BuildAutoPromotionConditions`.
 *
 * @param buildId ID of the build
 * @param promotionLevelId ID of the promotion level
 * @param condition Whether to load them - the popover showing them being asked for (`useLoadedPopover`)
 * @return `conditions` (null when the promotion level has no auto promotion) and whether they are `loaded`
 */
export function useBuildAutoPromotionConditions(buildId, promotionLevelId, {condition = true} = {}) {
    const {data: conditions, loading, finished} = useQuery(
        gql`
            query BuildAutoPromotionConditions($buildId: Int!, $promotionLevelId: Int!) {
                build(id: $buildId) {
                    autoPromotionConditions(promotionLevelId: $promotionLevelId) {
                        ${buildConditionsFields}
                    }
                }
            }
        `,
        {
            variables: {buildId: Number(buildId), promotionLevelId: Number(promotionLevelId)},
            deps: [buildId, promotionLevelId],
            condition,
            dataFn: data => data.build?.autoPromotionConditions,
        }
    )
    return {conditions, loaded: finished && !loading}
}

/**
 * Displays the conditions of the auto promotion of a promotion level, with their state for a build,
 * whether the build is promoted to this level or not, under a "Auto promotion conditions" title.
 *
 * Displays nothing when the promotion level has no auto promotion.
 *
 * The conditions are loaded by `useBuildAutoPromotionConditions`, by whatever shows this, so that a
 * popover can wait for them before it opens (#2190).
 */
export function BuildAutoPromotionConditions({promotionLevelId, conditions}) {
    return <BuildConditionsSection
        conditions={conditions}
        testId={`build-auto-promotion-conditions-${promotionLevelId}`}
    />
}

function BuildConditionsSection({conditions, testId}) {
    return conditions ?
        <Space orientation="vertical" data-testid={testId}>
            <Typography.Text strong>Auto promotion conditions</Typography.Text>
            <AutoPromotionConditions conditions={conditions} withBuild={true}/>
        </Space> :
        null
}
