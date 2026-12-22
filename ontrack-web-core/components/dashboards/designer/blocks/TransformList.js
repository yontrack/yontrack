import {Button, Dropdown, Space, Typography} from "antd";
import {FaGripVertical, FaPlus, FaTimes} from "react-icons/fa";
import {closestCenter, DndContext, KeyboardSensor, PointerSensor, useSensor, useSensors} from "@dnd-kit/core";
import {
    arrayMove,
    SortableContext,
    sortableKeyboardCoordinates,
    useSortable,
    verticalListSortingStrategy,
} from "@dnd-kit/sortable";
import {restrictToVerticalAxis} from "@dnd-kit/modifiers";
import {CSS} from "@dnd-kit/utilities";
import {newTyped, transformSpecs} from "@components/dashboards/designer/blocks/viewSchemaModel";
import ArgumentFields from "@components/dashboards/designer/blocks/ArgumentFields";

const stepStyle = {
    display: 'flex',
    alignItems: 'flex-start',
    gap: 6,
    border: '1px solid var(--ant-color-border-secondary, #e5e5e5)',
    borderRadius: 6,
    padding: '4px 8px',
    margin: '4px 0',
    fontSize: 12.5,
}

function TransformStep({id, sortId, index, transform, spec, onChange, onRemove, schema}) {
    const {attributes, listeners, setNodeRef, setActivatorNodeRef, transform: move, transition} = useSortable({id: sortId})
    return (
        <div
            ref={setNodeRef}
            data-testid={`${id}-transform-${index}`}
            style={{...stepStyle, transform: CSS.Translate.toString(move), transition}}
        >
            <Button
                ref={setActivatorNodeRef}
                size="small"
                type="text"
                icon={<FaGripVertical aria-hidden={true}/>}
                title="Drag to reorder"
                aria-label={`Reorder the ${transform.type} transform`}
                style={{cursor: 'grab'}}
                {...attributes}
                {...listeners}
            />
            <Typography.Text strong code title={spec?.description}>{transform.type ?? "?"}</Typography.Text>
            <div style={{flex: '1 1 auto', minWidth: 0}}>
                {
                    spec &&
                    <ArgumentFields
                        id={`${id}-transform-${index}`}
                        specs={spec.args}
                        value={transform}
                        onChange={onChange}
                        schema={schema}
                    />
                }
            </div>
            <Button
                size="small"
                type="text"
                icon={<FaTimes aria-hidden={true}/>}
                title="Remove the transform"
                aria-label={`Remove the ${transform.type} transform`}
                data-testid={`${id}-transform-${index}-remove`}
                onClick={onRemove}
            />
        </div>
    )
}

/**
 * The transforms of a binding, in their order: added from the fixed list of the schema, with
 * their arguments, reordered by drag - with the mouse, or the keyboard from the handle - and
 * removed.
 *
 * @param id Prefix of the test IDs
 * @param transforms The transforms, `[]` for none
 * @param onChange Called with the new transforms
 * @param schema The schema of the views
 * @param readOnly If nothing can be changed
 */
export default function TransformList({id, transforms, onChange, schema, readOnly}) {
    const specs = transformSpecs(schema)
    const sensors = useSensors(
        useSensor(PointerSensor, {activationConstraint: {distance: 4}}),
        useSensor(KeyboardSensor, {coordinateGetter: sortableKeyboardCoordinates}),
    )
    const sortIds = transforms.map((_, index) => `transform-${index}`)

    const onDragEnd = ({active, over}) => {
        if (readOnly || !over || active.id === over.id) return
        onChange(arrayMove(transforms, sortIds.indexOf(active.id), sortIds.indexOf(over.id)))
    }

    return (
        <div data-testid={`${id}-transforms`}>
            <Typography.Text type="secondary" style={{fontSize: 12}}>
                Transforms{transforms.length > 1 && ", applied in this order: drag to reorder"}
            </Typography.Text>
            <DndContext sensors={sensors} collisionDetection={closestCenter} modifiers={[restrictToVerticalAxis]}
                        onDragEnd={onDragEnd}>
                <SortableContext items={sortIds} strategy={verticalListSortingStrategy}>
                    {transforms.map((transform, index) => (
                        <TransformStep
                            key={sortIds[index]}
                            id={id}
                            sortId={sortIds[index]}
                            index={index}
                            transform={transform ?? {}}
                            spec={specs.find(it => it.type === transform?.type)}
                            schema={schema}
                            onChange={changed => onChange(transforms.map((it, i) => i === index ? changed : it))}
                            onRemove={() => onChange(transforms.filter((_, i) => i !== index))}
                        />
                    ))}
                </SortableContext>
            </DndContext>
            <Space>
                <Dropdown
                    trigger={['click']}
                    disabled={readOnly}
                    menu={{
                        items: specs.map(spec => ({
                            key: spec.type,
                            label: <span data-testid={`${id}-add-transform-${spec.type}`} title={spec.description}>
                                {spec.type}
                            </span>,
                        })),
                        onClick: ({key}) => onChange([...transforms, newTyped(specs, key)]),
                    }}
                >
                    <Button size="small" type="link" icon={<FaPlus aria-hidden={true}/>}
                            data-testid={`${id}-add-transform`} disabled={readOnly}>
                        Transform
                    </Button>
                </Dropdown>
            </Space>
        </div>
    )
}
