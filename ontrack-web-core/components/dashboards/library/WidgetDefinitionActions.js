import {Button, Space} from "antd";
import {FaShareAlt, FaTrashAlt} from "react-icons/fa";

/**
 * What the current user can do with one widget definition or one draft of the library, according
 * to its `authorizations`.
 *
 * "Edit" is not here yet: it opens the designer page (#2238), on the draft of the definition -
 * `authorizations.edit` is already loaded, and `definition.draft` tells if one is opened.
 *
 * @param definition Definition or draft, with its `authorizations`
 * @param onShare Called with the definition to share it
 * @param onDelete Called with the definition to delete it
 */
export default function WidgetDefinitionActions({definition, onShare, onDelete}) {
    const {authorizations} = definition
    const shareLabel = `Share the widget definition ${definition.name}`
    const deleteLabel = definition.state === 'DRAFT'
        ? `Delete the draft ${definition.name}`
        : `Delete the widget definition ${definition.name}`
    return (
        <Space size={0}>
            {
                authorizations?.share &&
                <Button
                    type="text"
                    icon={<FaShareAlt aria-hidden={true}/>}
                    title={shareLabel}
                    aria-label={shareLabel}
                    data-testid={`widget-definition-share-${definition.id}`}
                    onClick={() => onShare(definition)}
                />
            }
            {
                authorizations?.delete &&
                <Button
                    type="text"
                    danger={true}
                    icon={<FaTrashAlt aria-hidden={true}/>}
                    title={deleteLabel}
                    aria-label={deleteLabel}
                    data-testid={`widget-definition-delete-${definition.id}`}
                    onClick={() => onDelete(definition)}
                />
            }
        </Space>
    )
}
