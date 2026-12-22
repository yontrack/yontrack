/**
 * Marker of the popup of a click popover or dropdown: one which opens on a click and closes on a
 * click outside of it. A hover card, which closes when the pointer leaves it, does not carry it.
 */
export const CLICK_POPOVER = 'ot-click-popover'

/**
 * `classNames` to give to a click `Popover` or `Dropdown`, so that its popup carries the marker.
 */
export const clickPopoverClassNames = {root: CLICK_POPOVER}

/**
 * Whether the popup of a click popover or dropdown is open. antd keeps a closed popup in the DOM,
 * with a `-hidden` class.
 */
export function isClickPopoverOpen() {
    return document.querySelector(
        `.${CLICK_POPOVER}:not(.ant-popover-hidden):not(.ant-dropdown-hidden)`
    ) !== null
}
