import {Typography} from "antd";
import Table from "@components/common/table/Table";
import FindingStateTag from "@components/extension/findings/FindingStateTag";
import {stateName} from "@components/extension/findings/findingsModel";
import {
    FindingAcceptanceCell,
    FindingComponentsCell,
    FindingIdentityCell,
    FindingLocationCell,
    FindingSeverityCell,
    FindingStampsCell,
    FindingVersionsCell,
} from "@components/extension/findings/FindingCells";

/**
 * One page of the findings of a build, one row per finding, in the order of the server: the most
 * severe first, then the new ones, then by external ID.
 *
 * NB: `new` is a reserved word — a row is never destructured, its flag is read as `row.new`.
 *
 * @param branch Branch of the build, for the title of its state column
 */
export default function BuildFindingsTable({
                                               branch,
                                               findings,
                                               totalSize,
                                               loading,
                                               current,
                                               pageSize,
                                               onPageChange,
                                           }) {

    const columns = [
        {
            key: 'severity',
            title: 'Severity',
            render: (_, row) => <FindingSeverityCell severity={row.severity} rawSeverity={row.rawSeverity}/>,
        },
        {
            key: 'finding',
            title: 'Finding',
            render: (_, row) => <FindingIdentityCell finding={row.finding} isNew={row.new}/>,
        },
        {
            key: 'location',
            title: 'Location',
            render: (_, row) => <FindingLocationCell location={row.finding.location}/>,
        },
        {
            key: 'versions',
            title: 'Installed / fixed',
            render: (_, row) =>
                <FindingVersionsCell installedVersion={row.installedVersion} fixedVersion={row.fixedVersion}/>,
        },
        {
            key: 'stamps',
            title: 'Stamps',
            render: (_, row) => <FindingStampsCell observations={row.observations}/>,
        },
        {
            key: 'components',
            title: 'Components',
            render: (_, row) => <FindingComponentsCell components={row.components}/>,
        },
        {
            key: 'acceptance',
            title: 'Acceptance',
            render: (_, row) => <FindingAcceptanceCell acceptance={row.acceptance}/>,
        },
        {
            key: 'stateOnBranch',
            title: branch?.name ? `State on ${branch.name}` : 'State on the branch',
            render: (_, row) =>
                <span title={row.finding.state ? `In the project: ${stateName(row.finding.state)}` : undefined}>
                    {
                        row.stateOnBranch ?
                            <FindingStateTag state={row.stateOnBranch}/> :
                            <Typography.Text type="secondary">-</Typography.Text>
                    }
                </span>,
        },
    ]

    return (
        <Table
            data-testid="build-findings"
            size="small"
            rowKey={row => row.finding.id}
            loading={loading}
            columns={columns}
            dataSource={findings}
            locale={{emptyText: 'No finding matches this filter'}}
            pagination={{
                current,
                pageSize,
                total: totalSize,
                showSizeChanger: true,
                showTotal: (total) => `${total} finding${total === 1 ? '' : 's'}`,
                onChange: onPageChange,
            }}
        />
    )
}
