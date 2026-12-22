import {Button, Dropdown, Space, Typography} from "antd";
import {FaArrowDown, FaArrowUp, FaPlus, FaTimes} from "react-icons/fa";
import {addDataset, moveIn, removeIn, setIn} from "@components/dashboards/designer/blocks/viewEdit";
import {blockTypes, newBlock} from "@components/dashboards/designer/blocks/viewSchemaModel";

const pathKey = (path) => path.join(".")

/**
 * One node of the outline: selected by a click or by Enter, with its actions.
 */
function OutlineNode({path, label, kind, depth, selected, onSelect, actions}) {
    const key = pathKey(path)
    return (
        <div
            role="button"
            tabIndex={0}
            aria-current={selected ? "true" : undefined}
            data-testid={`widget-designer-outline-node-${key}`}
            onClick={() => onSelect(path)}
            onKeyDown={e => {
                if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault()
                    onSelect(path)
                }
            }}
            style={{
                display: 'flex',
                alignItems: 'center',
                gap: 6,
                padding: '2px 6px',
                paddingLeft: 6 + depth * 16,
                borderRadius: 4,
                cursor: 'pointer',
                background: selected ? 'var(--ant-color-primary-bg, #e6f4ff)' : undefined,
            }}
        >
            <span style={{flex: '1 1 auto', minWidth: 0, overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap'}}>
                {depth > 0 && "› "}{label}
            </span>
            <Typography.Text type="secondary" code style={{fontSize: 11, flex: '0 0 auto'}}>{kind}</Typography.Text>
            {
                actions.length > 0 &&
                <Space size={0} onClick={e => e.stopPropagation()} onKeyDown={e => e.stopPropagation()}>
                    {actions}
                </Space>
            }
        </div>
    )
}

const action = ({id, title, icon, onClick, disabled}) => (
    <Button
        key={id}
        size="small"
        type="text"
        icon={icon}
        title={title}
        aria-label={title}
        data-testid={id}
        disabled={disabled}
        onClick={onClick}
    />
)

/**
 * The outline of the *Blocks* tab: the datasets of the view, then its blocks, the blocks held by
 * an option of a block - the cell of a column, the content of a list - right under it.
 *
 * Datasets are added and removed (renamed in their form). Blocks are added at the end of the view,
 * and the blocks of a list of blocks are moved up and down, and removed.
 *
 * @param view The view
 * @param outline Its outline (`outlineOf`)
 * @param schema The schema of the views, for the types of blocks
 * @param selected Key of the selected node
 * @param onSelect Called with the path of the node to select
 * @param onChange Called with the new view, and the path of the node to select then (`null` for
 * the first one)
 * @param readOnly If nothing can be changed
 */
export default function BlocksOutline({view, outline, schema, selected, onSelect, onChange, readOnly}) {

    const types = blockTypes(schema)

    const addBlock = (type) => {
        const blocks = Array.isArray(view.blocks) ? view.blocks : []
        onChange(setIn(view, ["blocks"], [...blocks, newBlock(schema, type)]), ["blocks", blocks.length])
    }

    const newDataset = () => {
        const changed = addDataset(view)
        const names = Object.keys(changed.datasets)
        onChange(changed, ["datasets", names[names.length - 1]])
    }

    const heading = (text, button) => (
        <div style={{display: 'flex', alignItems: 'center', justifyContent: 'space-between', margin: '8px 0 4px'}}>
            <Typography.Text type="secondary" strong style={{fontSize: 11, textTransform: 'uppercase', letterSpacing: '.04em'}}>
                {text}
            </Typography.Text>
            {button}
        </div>
    )

    return (
        <nav aria-label="Outline of the view" data-testid="widget-designer-outline" style={{fontSize: 13}}>
            {heading(
                "Datasets",
                <Button
                    size="small"
                    type="link"
                    icon={<FaPlus aria-hidden={true}/>}
                    data-testid="widget-designer-outline-add-dataset"
                    disabled={readOnly}
                    onClick={newDataset}
                >
                    Add
                </Button>
            )}
            {
                outline.datasets.length === 0 &&
                <Typography.Text type="secondary" style={{fontSize: 12}}>No dataset</Typography.Text>
            }
            {
                outline.datasets.map(dataset => (
                    <OutlineNode
                        key={pathKey(dataset.path)}
                        path={dataset.path}
                        label={dataset.name}
                        kind={dataset.kind}
                        depth={0}
                        selected={selected === pathKey(dataset.path)}
                        onSelect={onSelect}
                        actions={readOnly ? [] : [
                            action({
                                id: `widget-designer-outline-remove-${pathKey(dataset.path)}`,
                                title: `Remove the ${dataset.name} dataset`,
                                icon: <FaTimes aria-hidden={true}/>,
                                onClick: () => onChange(removeIn(view, dataset.path), null),
                            }),
                        ]}
                    />
                ))
            }
            {heading(
                "Blocks",
                <Dropdown
                    trigger={['click']}
                    disabled={readOnly}
                    menu={{
                        items: types.map(type => ({
                            key: type.key,
                            label: <span data-testid={`widget-designer-outline-add-block-${type.key}`} title={type.description}>
                                {type.name}
                            </span>,
                        })),
                        onClick: ({key}) => addBlock(key),
                    }}
                >
                    <Button
                        size="small"
                        type="link"
                        icon={<FaPlus aria-hidden={true}/>}
                        data-testid="widget-designer-outline-add-block"
                        disabled={readOnly}
                    >
                        Add
                    </Button>
                </Dropdown>
            )}
            {
                outline.blocks.length === 0 &&
                <Typography.Text type="secondary" style={{fontSize: 12}}>No block</Typography.Text>
            }
            {
                outline.blocks.map(block => {
                    const key = pathKey(block.path)
                    const list = block.list
                    const actions = readOnly || !list ? [] : [
                        action({
                            id: `widget-designer-outline-up-${key}`,
                            title: "Move up",
                            icon: <FaArrowUp aria-hidden={true}/>,
                            disabled: list.index === 0,
                            onClick: () => onChange(moveIn(view, list.path, list.index, -1), [...list.path, list.index - 1]),
                        }),
                        action({
                            id: `widget-designer-outline-down-${key}`,
                            title: "Move down",
                            icon: <FaArrowDown aria-hidden={true}/>,
                            disabled: list.index === list.length - 1,
                            onClick: () => onChange(moveIn(view, list.path, list.index, 1), [...list.path, list.index + 1]),
                        }),
                        action({
                            id: `widget-designer-outline-remove-${key}`,
                            title: "Remove the block",
                            icon: <FaTimes aria-hidden={true}/>,
                            onClick: () => onChange(removeIn(view, block.path), null),
                        }),
                    ]
                    return (
                        <OutlineNode
                            key={key}
                            path={block.path}
                            label={block.label}
                            kind={block.type}
                            depth={block.depth}
                            selected={selected === key}
                            onSelect={onSelect}
                            actions={actions}
                        />
                    )
                })
            }
        </nav>
    )
}
