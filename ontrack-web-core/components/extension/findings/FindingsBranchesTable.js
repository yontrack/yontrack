import Link from "next/link";
import {theme, Typography} from "antd";
import Table from "@components/common/table/Table";
import {projectFindingsUri} from "@components/common/Links";
import FindingSeverityTag from "@components/extension/findings/FindingSeverityTag";
import FindingSeverityCountTag from "@components/extension/findings/FindingSeverityCountTag";
import {FindingsCountLink} from "@components/extension/findings/FindingsSummaryCounts";
import {FINDING_SEVERITIES, severityCount} from "@components/extension/findings/findingsModel";

/**
 * Title of the group of the branches which do not count toward the state of the findings of the
 * project: their findings are not in its totals.
 */
const NOT_COUNTING_TITLE = "Outside the branch model, not counted in the totals"

/**
 * Key of the row heading the branches which do not count
 */
const NOT_COUNTING_KEY = 'not-counting'

/**
 * Whether a branch counts toward the state of the findings of the project. A summary which does
 * not say has every branch counting.
 */
const isCounting = (it) => it.counting !== false

/**
 * Exposure of the findings of a project per branch: a row per branch, its open findings by
 * severity, each count linking to the findings page filtered on the branch and the severity.
 *
 * The branches which count toward the state of the findings of the project come first, in the
 * order they are given. The ones outside its branch model follow, under a row saying that their
 * findings are not in the totals of the project, greyed: a finding open on them only is neither
 * open nor resolved in the project.
 *
 * @param project Project, with its `id`
 * @param branches `{branch, open, openCount, counting}` per branch
 * @param testIdPrefix Prefix of the test IDs of the table and its counts
 */
export default function FindingsBranchesTable({project, branches, testIdPrefix}) {

    const {token} = theme.useToken()

    const counting = branches.filter(isCounting)
    const notCounting = branches.filter(it => !isCounting(it))
    const rows = notCounting.length > 0 ?
        [...counting, {key: NOT_COUNTING_KEY}, ...notCounting] :
        counting

    const isGroupRow = (row) => row.key === NOT_COUNTING_KEY

    // The group row spans the whole table, from its first cell
    const columnCount = FINDING_SEVERITIES.length + 2
    const spanFirst = (row) => isGroupRow(row) ? {colSpan: columnCount} : {}
    const spanOther = (row) => isGroupRow(row) ? {colSpan: 0} : {}

    const columns = [
        {
            key: 'branch',
            title: 'Branch',
            onCell: spanFirst,
            render: (_, row) =>
                isGroupRow(row) ?
                    <Typography.Text type="secondary" strong data-testid={`${testIdPrefix}-branches-not-counting`}>
                        {NOT_COUNTING_TITLE}
                    </Typography.Text> :
                    <Link
                        href={projectFindingsUri(project, {branch: row.branch.name, state: 'OPEN'})}
                        style={isCounting(row) ? undefined : {color: token.colorTextSecondary}}
                    >
                        {row.branch.name}
                    </Link>,
        },
        ...FINDING_SEVERITIES.map(severity => ({
            key: severity,
            title: <FindingSeverityTag severity={severity}/>,
            align: 'right',
            onCell: spanOther,
            render: (_, row) =>
                !isGroupRow(row) &&
                <FindingSeverityCountTag
                    severity={severity}
                    count={severityCount(row.open, severity)}
                    href={projectFindingsUri(project, {branch: row.branch.name, state: 'OPEN', severity})}
                    short={true}
                    testId={`${testIdPrefix}-branch-${row.branch.name}-${severity}`}
                />,
        })),
        {
            key: 'total',
            title: 'Open',
            align: 'right',
            onCell: spanOther,
            render: (_, row) =>
                !isGroupRow(row) &&
                <FindingsCountLink
                    project={project}
                    filter={{branch: row.branch.name, state: 'OPEN'}}
                    count={row.openCount}
                    testId={`${testIdPrefix}-branch-${row.branch.name}-total`}
                    label={`Findings open on ${row.branch.name}`}
                />,
        },
    ]

    return (
        <Table
            data-testid={`${testIdPrefix}-branches`}
            size="small"
            rowKey={row => isGroupRow(row) ? NOT_COUNTING_KEY : row.branch.id}
            onRow={row => isGroupRow(row) ? {} : {'data-counting': isCounting(row) ? 'true' : 'false'}}
            columns={columns}
            dataSource={rows}
            pagination={false}
        />
    )
}
