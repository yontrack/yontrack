import {Button, Space} from "antd";
import {FaPencilAlt, FaShareAlt, FaTrashAlt} from "react-icons/fa";
import Router from "next/router";
import {widgetDesignerUri} from "@components/common/Links";

/**
 * What the current user can do with one widget definition or one draft of the library, according
 * to its `authorizations`.
 *
 * "Edit" is a link to the designer page, which works on a draft: given a draft it opens it, and
 * given a published definition it opens the draft of that definition - the one the user already
 * has, or a new one. When somebody else has a draft on the definition, the designer page shows
 * the refusal of the server.
 *
 * @param definition Definition or draft, with its `authorizations`
 * @param onShare Called with the definition to share it
 * @param onDelete Called with the definition to delete it
 */
export default function WidgetDefinitionActions({definition, onShare, onDelete}) {
    const {authorizations} = definition
    const draft = definition.state === 'DRAFT'
    const editLabel = draft
        ? `Edit the draft ${definition.name}`
        : `Edit the widget definition ${definition.name}`
    const editUri = widgetDesignerUri({id: definition.id})
    const shareLabel =`Share the widget definition ${definition.name}`
    const deleteLabel = draft
        ? `Delete the draft ${definition.name}`
        : `Delete the widget definition ${definition.name}`
    return (
        <Space size={0}>
            {
                authorizations?.edit &&
                <Button
                    type="text"
                    icon={<FaPencilAlt aria-hidden={true}/>}
                    title={editLabel}
                    aria-label={editLabel}
                    data-testid={`widget-definition-edit-${definition.id}`}
                    // A link, followed without reloading the application
                    href={editUri}
                    onClick={(event) => {
                        event.preventDefault()
                        Router.push(editUri)
                    }}
                />
            }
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
