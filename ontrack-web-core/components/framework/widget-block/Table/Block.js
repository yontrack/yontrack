import Table from "@components/common/table/Table";
import {displayText} from "@components/dashboards/view/bindings";
import {ViewBlock} from "@components/dashboards/view/ViewBlocks";
import {useViewScope, ViewItem} from "@components/dashboards/view/ViewScope";
import Toned, {resolveTone} from "@components/dashboards/view/tones";

/**
 * `Table` block: one row per item of an array, each row being the current item of the blocks of
 * its cells - and of the tone of the cells of a column.
 */
export default function TableBlock({options, rawOptions}) {
    const {rows, columns} = options
    const scope = useViewScope()
    // The tone of a column is read in each row, where the resolved options have read it outside them
    const rawColumns = Array.isArray(rawOptions?.columns) ? rawOptions.columns : []
    const dataSource = (Array.isArray(rows) ? rows : []).map((item, index) => ({key: index, item}))
    const tableColumns = (Array.isArray(columns) ? columns : []).map((column, index) => ({
        key: index,
        title: displayText(column?.title),
        render: (_, row) =>
            <ViewItem value={row.item}>
                <Toned tone={resolveTone(rawColumns[index]?.tone, {...scope, item: row.item})}>
                    <ViewBlock block={column?.cell}/>
                </Toned>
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
