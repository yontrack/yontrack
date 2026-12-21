import {gql} from "graphql-request";
import {Button, Popover, Space, Tag, theme, Typography} from "antd";
import Link from "next/link";
import {FaHistory} from "react-icons/fa";
import {useQuery} from "@components/services/GraphQL";
import TimestampText from "@components/common/TimestampText";
import Duration from "@components/common/Duration";
import {buildKnownName} from "@components/common/Titles";
import {validationRunUri} from "@components/common/Links";
import {bucketCounts, bucketOf, passRate} from "@components/branches/validationRunHistory";
import {STATUS_COLORS} from "@components/framework/validation-run-data/runDataModel";

/**
 * Maximum number of runs drawn in the History section
 */
export const HISTORY_MAX_RUNS = 100

/**
 * Colors of the buckets, with a contrast of at least 3:1 against the light and the dark
 * backgrounds, and of 4.5:1 for a white text on them (WCAG 2.2 AA).
 */
export const BUCKET_COLORS = {
    passed: STATUS_COLORS.PASSED,
    warning: STATUS_COLORS.WARNING,
    failed: STATUS_COLORS.FAILED,
}

const BUCKET_LABELS = {
    passed: 'Passed',
    warning: 'Warning',
    failed: 'Failed',
}

/**
 * Loads the history of the runs of a build for a validation stamp, and the schedule of the stamp,
 * for the History section of the hover card (#2278). Queried only once the card is asked for.
 *
 * @param run Latest run of the cell: the history is loaded again when it, or its status, changes
 * @return `{history, finished}` - `history` is `{runs, totalSize, schedule}`, the runs being the
 *   latest ones, oldest first by creation
 */
export const useValidationRunCellHistory = ({build, validationStamp, run, condition}) => {
    const {data, finished} = useQuery(
        gql`
            query ValidationRunCellHistory(
                $buildId: Int!,
                $validationStampId: Int!,
                $validationStampName: String!,
                $size: Int!,
            ) {
                build(id: $buildId) {
                    validationRunsPaginated(validationStamp: $validationStampName, size: $size, sortingMode: ID) {
                        pageInfo {
                            totalSize
                        }
                        pageItems {
                            id
                            creation {
                                time
                            }
                            runInfo {
                                runTime
                            }
                            lastStatus {
                                creation {
                                    time
                                }
                                description
                                statusID {
                                    id
                                    name
                                    passed
                                }
                            }
                        }
                    }
                }
                validationStamp(id: $validationStampId) {
                    validationSchedule {
                        cron
                        timeZone
                        description
                        nextExpectedRun(buildId: $buildId)
                    }
                }
            }
        `,
        {
            variables: {
                buildId: Number(build.id),
                validationStampId: Number(validationStamp.id),
                validationStampName: validationStamp.name,
                size: HISTORY_MAX_RUNS,
            },
            condition,
            deps: [build.id, validationStamp.id, run.id, run.lastStatus.statusID.id, run.lastStatus.creation.time],
            dataFn: data => ({
                // By creation of the runs, not of their last status: a run explained later stays in its place
                runs: [...data.build.validationRunsPaginated.pageItems]
                    .sort((a, b) => a.creation.time.localeCompare(b.creation.time)),
                totalSize: data.build.validationRunsPaginated.pageInfo.totalSize,
                schedule: data.validationStamp?.validationSchedule ?? null,
            }),
        }
    )
    return {history: data, finished}
}

/**
 * The runs, one bar each, placed on a time axis by their creation time, coloured by their last status.
 */
function HistoryBars({runs}) {
    const {token} = theme.useToken()
    const times = runs.map(run => new Date(run.creation.time).getTime())
    const first = Math.min(...times)
    const span = Math.max(...times) - first
    return (
        <div
            data-testid="validation-run-cell-card-history-bars"
            style={{
                position: 'relative',
                height: 24,
                borderBottom: `1px solid ${token.colorBorder}`,
                margin: '0 4px',
            }}
        >
            {runs.map((run, index) => {
                const bucket = bucketOf(run.lastStatus.statusID)
                const left = span > 0 ? 100 * (times[index] - first) / span : 50
                return (
                    <Popover
                        key={run.id}
                        content={
                            <Space orientation="vertical" size={0}>
                                <Typography.Text strong>{run.lastStatus.statusID.name}</Typography.Text>
                                <TimestampText value={run.creation.time}/>
                                {
                                    Boolean(run.runInfo?.runTime) &&
                                    <span>Ran in <Duration seconds={run.runInfo.runTime} displaySeconds={false}/></span>
                                }
                                {
                                    run.lastStatus.description &&
                                    <Typography.Text type="secondary">{run.lastStatus.description}</Typography.Text>
                                }
                            </Space>
                        }
                    >
                        <Link
                            href={validationRunUri(run)}
                            aria-label={`Run #${run.id}: ${run.lastStatus.statusID.name}`}
                            data-testid={`validation-run-cell-card-history-bar-${run.id}`}
                            data-bucket={bucket}
                            tabIndex={-1}
                            style={{
                                position: 'absolute',
                                left: `calc(${left}% - 2px)`,
                                bottom: 0,
                                width: 4,
                                height: bucket === 'passed' ? 12 : 22,
                                borderRadius: 1,
                                backgroundColor: BUCKET_COLORS[bucket],
                            }}
                        />
                    </Popover>
                )
            })}
        </div>
    )
}

function Tile({label, value, color, testId}) {
    const {token} = theme.useToken()
    return (
        <div
            data-testid={testId}
            style={{
                flex: 1,
                border: `1px solid ${token.colorBorderSecondary}`,
                borderRadius: token.borderRadiusSM,
                padding: '4px 6px',
                textAlign: 'center',
            }}
        >
            <div style={{fontSize: '120%', fontWeight: 600, color}}>{value}</div>
            <Typography.Text type="secondary" style={{fontSize: '80%'}}>{label}</Typography.Text>
        </div>
    )
}

/**
 * History section of the hover card of a validation cell (#2278): counts per status, pass rate, one
 * bar per run, the last run and, for a stamp with a schedule, the next expected run.
 *
 * Shown when the build has more than one run of the stamp, or when the stamp has a schedule.
 *
 * @param build Build of the cell
 * @param runStatusCounts Counts of all the runs per last status, from the branch page, if loaded
 * @param history Loaded history, see `useValidationRunCellHistory`
 * @param onAllRuns Opens the list of all the runs
 */
export function HistorySection({build, runStatusCounts, history, onAllRuns}) {
    if (!history) return null
    const {runs, totalSize, schedule} = history
    if (runs.length === 0 || (totalSize <= 1 && !schedule)) return null

    // All the runs are counted, also when only the latest ones are drawn
    const counts = bucketCounts(
        runStatusCounts ?? runs.map(run => ({statusID: run.lastStatus.statusID, count: 1}))
    )
    const rate = passRate(counts)
    const firstRun = runs[0]
    const lastRun = runs[runs.length - 1]

    return (
        <Space orientation="vertical" size={8} style={{width: '100%'}} data-testid="validation-run-cell-card-history">
            <Space size={8} wrap>
                <Typography.Text strong>History</Typography.Text>
                {
                    schedule &&
                    <Popover content={`${schedule.cron} (${schedule.timeZone})`}>
                        <Tag data-testid="validation-run-cell-card-history-schedule">Scheduled · {schedule.description}</Tag>
                    </Popover>
                }
            </Space>
            <Typography.Text type="secondary" style={{fontSize: '85%'}}>
                {buildKnownName(build)}
                {' · '}
                <TimestampText value={firstRun.creation.time} format="MMM DD, HH:mm"/>
                {' → '}
                <TimestampText value={lastRun.creation.time} format="MMM DD, HH:mm"/>
                {' · '}
                {totalSize} {totalSize === 1 ? 'run' : 'runs'}
                {totalSize > runs.length && ` (last ${runs.length} of ${totalSize} shown)`}
            </Typography.Text>
            <div style={{display: 'flex', gap: 6}}>
                <Tile testId="validation-run-cell-card-history-passed" label="Passed" value={counts.passed} color={BUCKET_COLORS.passed}/>
                <Tile testId="validation-run-cell-card-history-warning" label="Warning" value={counts.warning} color={BUCKET_COLORS.warning}/>
                <Tile testId="validation-run-cell-card-history-failed" label="Failed" value={counts.failed} color={BUCKET_COLORS.failed}/>
                <Tile testId="validation-run-cell-card-history-pass-rate" label="Pass rate" value={rate === null ? '-' : `${rate}%`}/>
            </div>
            <HistoryBars runs={runs}/>
            <Space orientation="vertical" size={0} style={{fontSize: '85%'}}>
                <span data-testid="validation-run-cell-card-history-last-run">
                    Last run: {BUCKET_LABELS[bucketOf(lastRun.lastStatus.statusID)]}
                    {' · '}
                    <TimestampText value={lastRun.creation.time} relative={true}/>
                </span>
                {
                    schedule?.nextExpectedRun &&
                    <span data-testid="validation-run-cell-card-history-next-run">
                        Next expected run: <TimestampText value={schedule.nextExpectedRun} format="HH:mm"/>
                        {' ('}<TimestampText value={schedule.nextExpectedRun} relative={true}/>{')'}
                    </span>
                }
            </Space>
            <Button
                size="small"
                type="link"
                icon={<FaHistory aria-hidden="true" focusable="false"/>}
                onClick={onAllRuns}
                style={{paddingInline: 0}}
            >
                All runs
            </Button>
        </Space>
    )
}
