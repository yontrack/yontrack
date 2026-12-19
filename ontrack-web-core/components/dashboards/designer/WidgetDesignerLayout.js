/**
 * The areas of the designer page, side by side under its header: the editor and the preview.
 *
 * The page has a third area, the conversation with the assistant, which comes with it (#2254):
 * it is given as `conversation` and takes the first column. Without it - no assistant, or none
 * available to the user - the page is the manual editor, complete as it is.
 *
 * @param header Name, description, scope and publication
 * @param conversation The conversation area, nothing when there is no assistant
 * @param editor The tabs of the query, the variables and the view
 * @param preview The preview of the widget
 */
export default function WidgetDesignerLayout({header, conversation, editor, preview}) {
    const columns = conversation
        ? 'minmax(0, 1fr) minmax(0, 1.2fr) minmax(0, 1.2fr)'
        : 'minmax(0, 1fr) minmax(0, 1fr)'
    return (
        <div style={{display: 'flex', flexDirection: 'column', gap: 16}} data-testid="widget-designer">
            {header}
            <div style={{display: 'grid', gridTemplateColumns: columns, gap: 16, alignItems: 'start'}}>
                {
                    conversation &&
                    <section aria-label="Assistant" data-testid="widget-designer-conversation">
                        {conversation}
                    </section>
                }
                <section aria-label="Editor">
                    {editor}
                </section>
                <section aria-label="Preview">
                    {preview}
                </section>
            </div>
        </div>
    )
}
