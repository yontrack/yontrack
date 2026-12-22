import {useEffect, useState} from "react";
import {Button} from "antd";
import {FaCompressAlt, FaExpandAlt} from "react-icons/fa";

/**
 * Where an Escape belongs to something else than the page: a field, Ace, a popup or a dialog.
 */
const ESCAPE_OWNERS = [
    'input', 'textarea', 'select', '[contenteditable="true"]', '.ace_editor',
    '.ant-select', '.ant-dropdown', '.ant-select-dropdown', '.ant-picker-dropdown', '.ant-popover',
    '[role="dialog"]', '[role="menu"]', '[role="listbox"]',
].join(', ')

/**
 * The areas of the designer page, side by side under its header: the editor and the preview.
 *
 * The page has a third area, the conversation with the assistant, which comes with it (#2254):
 * it is given as `conversation` and takes the first column. Without it - no assistant, or none
 * available to the user - the page is the manual editor, complete as it is.
 *
 * The preview can be **expanded** (#2286): it then takes the whole width under the header, the
 * conversation and the editor being hidden - not unmounted, so that they keep their state. Escape
 * collapses it. The state is never remembered: the page always opens collapsed.
 *
 * @param header Name, description, scope and publication
 * @param conversation The conversation area, nothing when there is no assistant
 * @param editor The tabs of the query, the variables and the view
 * @param preview The preview of the widget
 */
export default function WidgetDesignerLayout({header, conversation, editor, preview}) {

    const [expanded, setExpanded] = useState(false)

    // Escape collapses the expanded preview - unless it closes something else, or is typed in a field
    useEffect(() => {
        if (!expanded) return undefined
        const onKeyDown = (e) => {
            if (e.key !== 'Escape' || e.defaultPrevented) return
            const target = e.target instanceof Element ? e.target : null
            if (target?.closest(ESCAPE_OWNERS)) return
            setExpanded(false)
        }
        document.addEventListener('keydown', onKeyDown)
        return () => document.removeEventListener('keydown', onKeyDown)
    }, [expanded])

    const columns = expanded
        ? 'minmax(0, 1fr)'
        : conversation
            ? 'minmax(0, 1fr) minmax(0, 1.2fr) minmax(0, 1.2fr)'
            : 'minmax(0, 1fr) minmax(0, 1fr)'
    const hidden = expanded ? {display: 'none'} : undefined

    return (
        <div style={{display: 'flex', flexDirection: 'column', gap: 16}} data-testid="widget-designer">
            {header}
            <div
                style={{display: 'grid', gridTemplateColumns: columns, gap: 16, alignItems: 'start'}}
                data-testid="widget-designer-areas"
            >
                {
                    conversation &&
                    <section aria-label="Assistant" data-testid="widget-designer-conversation" style={hidden}>
                        {conversation}
                    </section>
                }
                <section aria-label="Editor" data-testid="widget-designer-editor" style={hidden}>
                    {editor}
                </section>
                <section aria-label="Preview">
                    <div style={{display: 'flex', justifyContent: 'flex-end', marginBottom: 8}}>
                        <Button
                            size="small"
                            aria-pressed={expanded}
                            data-testid="widget-designer-preview-expand"
                            icon={expanded ? <FaCompressAlt aria-hidden={true}/> : <FaExpandAlt aria-hidden={true}/>}
                            title={expanded ? "Back to the editor (Esc)" : "Shows the preview on the whole width"}
                            onClick={() => setExpanded(!expanded)}
                        >
                            {expanded ? "Collapse" : "Expand"}
                        </Button>
                    </div>
                    {preview}
                </section>
            </div>
        </div>
    )
}
