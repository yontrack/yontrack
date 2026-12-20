import Table from "@components/common/table/Table";
import {displayText} from "@components/dashboards/view/bindings";
import {ViewBlock} from "@components/dashboards/view/ViewBlocks";
import {ViewItem} from "@components/dashboards/view/ViewScope";

/**
 * `Table` block: one row per item of an array, each row being the current item of the blocks of
 * its cells.
 */
export default function TableBlock({options}) {
    const {rows, columns} = options
    const dataSource = (Array.isArray(rows) ? rows : []).map((item, index) => ({key: index, item}))
    const tableColumns = (Array.isArray(columns) ? columns : []).map((column, index) => ({
        key: index,
        title: displayText(column?.title),
        render: (_, row) =>
            <ViewItem value={row.item}>
                <ViewBlock block={column?.cell}/>
            </ViewItem>,
    }))
    return (
        <Table
            size="small"
            dataSource={dataSource}
            columns={tableColumns}
            pagination={false}
            // As the built-in table widgets: a table too wide scrolls instead of squeezing its columns
            scroll={{x: 'max-content'}}
        />
    )
}
