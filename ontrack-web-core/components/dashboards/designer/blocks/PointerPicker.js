import {Tree, Typography} from "antd";
import {pointerTree} from "@components/dashboards/designer/blocks/pointerTree";

const treeData = (id, nodes) => nodes.map(node => ({
    key: node.key,
    title: <span data-testid={`${id}-node-${node.key}`}>
        {node.name} <Typography.Text type="secondary" style={{fontSize: 12}}>{node.summary}</Typography.Text>
    </span>,
    children: node.children ? treeData(id, node.children) : undefined,
}))

/**
 * The nodes open to start with: the first levels.
 */
const EXPANDED_DEPTH = 3

const expandedKeys = (nodes, depth = 0) =>
    depth >= EXPANDED_DEPTH
        ? []
        : nodes.flatMap(node => node.children ? [node.key, ...expandedKeys(node.children, depth + 1)] : [])

/**
 * A tree of a value - the result of the preview, its datasets, the current item - where a click on
 * a field gives its JSON Pointer. An array shows its first items only, and the first levels are
 * open.
 *
 * @param id Test ID
 * @param value What the pointers are read in
 * @param selected The pointer being edited, highlighted when it is in the tree
 * @param onPick Called with the pointer of the field which was clicked
 */
export default function PointerPicker({id, value, selected, onPick}) {
    const nodes = pointerTree(value)
    return (
        <div
            data-testid={id}
            style={{
                marginTop: 6,
                border: '1px solid var(--ant-color-primary, #1677ff)',
                borderRadius: 6,
                padding: '6px 8px',
                maxHeight: '20em',
                overflow: 'auto',
            }}
        >
            <Typography.Text type="secondary" style={{fontSize: 11}}>
                {
                    nodes.length > 0
                        ? "From the result of the preview. Click a field to use its pointer."
                        : "The preview has nothing to pick from here: type the pointer."
                }
            </Typography.Text>
            {
                nodes.length > 0 &&
                <Tree
                    blockNode={true}
                    treeData={treeData(id, nodes)}
                    defaultExpandedKeys={expandedKeys(nodes)}
                    selectedKeys={selected ? [selected] : []}
                    onSelect={(keys, {node}) => onPick(node.key)}
                />
            }
        </div>
    )
}
