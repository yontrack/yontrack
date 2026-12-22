import {CLICK_POPOVER, isClickPopoverOpen} from "@components/common/clickPopover";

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

/**
 * Guard of the selection by a row click, which ignores a click dismissing an open click popover
 * or dropdown (#2287): it closes the popover, it does not select a build as well. Such a popover
 * carries the {@link CLICK_POPOVER} marker.
 *
 * The popover closes on the `mousedown` already, so by the time of the click there is nothing left
 * to see: the guard looks at the `pointerdown`, which comes before it, and keeps the answer for the
 * click which follows. Only for a pointer click - one from the keyboard or a script has no
 * `pointerdown` of its own.
 *
 * - `onPointerDown` - to call on the `pointerdown` of a row
 * - `isSelectionClick(event)` - to call on the click of a row, whether it toggles its build - see
 *   {@link isRowSelectionClick} for the other rules
 */
export function createRowSelectionGuard() {
    let dismissing = false
    return {
        onPointerDown: () => {
            dismissing = isClickPopoverOpen()
        },
        isSelectionClick: (event) => {
            const dismissed = dismissing && event.detail > 0
            dismissing = false
            return !dismissed && isRowSelectionClick(event)
        },
    }
}
