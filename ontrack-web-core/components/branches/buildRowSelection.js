/**
 * Elements of a build row which keep their own behaviour on a click: links, buttons, form controls,
 * whatever is focusable or acts on a click - the stamps, the promotions, the selection checkbox
 * itself (`ot-action`), the "not run" mark of a validation (`ot-command`).
 */
const INTERACTIVE = [
    'a',
    'button',
    'input',
    'select',
    'textarea',
    'label',
    '[role="button"]',
    '[role="link"]',
    '[role="checkbox"]',
    '[role="menuitem"]',
    '[tabindex]',
    '.ot-action',
    '.ot-command',
].join(',')

/**
 * Whether a click on a build row toggles the selection of its build (#2282): a click on the empty
 * space of the row, the same as a click on its checkbox.
 *
 * Not when:
 * - it lands in an interactive element of the row, which keeps its own behaviour;
 * - it comes from outside the row in the DOM - a popover or a dialog the row renders in a portal,
 *   whose events React bubbles along the component tree;
 * - it ends a text selection in the row, such as a build name dragged over to be copied;
 * - it is the second click of a double click, which would otherwise unselect what the first selected.
 *
 * Pointer-only: the checkbox stays the control for the keyboard and the screen readers.
 *
 * @param event Click event, whose `currentTarget` is the row
 */
export function isRowSelectionClick(event) {
    const row = event.currentTarget
    const target = event.target
    if (event.detail > 1 || !(target instanceof Element) || !row.contains(target)) {
        return false
    }
    const interactive = target.closest(INTERACTIVE)
    if (interactive && row.contains(interactive)) {
        return false
    }
    // A selection elsewhere on the page does not stop the row
    const selection = window.getSelection?.()
    const selecting = selection && !selection.isCollapsed && selection.toString().length > 0 &&
        (row.contains(selection.anchorNode) || row.contains(selection.focusNode))
    return !selecting
}
