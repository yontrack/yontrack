import {createRowSelectionGuard, isRowSelectionClick} from "@components/branches/buildRowSelection"
import {CLICK_POPOVER} from "@components/common/clickPopover"

/**
 * A row of the builds table, and a click event on one of its descendants - or outside of it, for
 * what a portal renders: React bubbles its events along the component tree, not the DOM.
 */
const setup = (html) => {
    document.body.innerHTML = `<p id="elsewhere">Elsewhere</p><table><tbody><tr id="row">${html}</tr></tbody></table><div id="portal"><button id="in-portal">OK</button></div>`
    const row = document.getElementById('row')
    const click = (id, detail = 1) => ({
        currentTarget: row,
        target: document.getElementById(id),
        detail,
    })
    return {click}
}

describe('isRowSelectionClick', () => {

    afterEach(() => {
        window.getSelection().removeAllRanges()
        document.body.innerHTML = ''
    })

    test('empty space of a cell selects', () => {
        const {click} = setup(`<td id="cell"><span id="text">Some text</span></td>`)
        expect(isRowSelectionClick(click('cell'))).toBe(true)
        expect(isRowSelectionClick(click('text'))).toBe(true)
    })

    test.each([
        ['a link', `<a href="/build/1"><span id="target">1.0.0</span></a>`],
        ['a button', `<button><span id="target">OK</span></button>`],
        ['an input', `<input id="target"/>`],
        ['an element with a button role', `<span role="button"><span id="target">x</span></span>`],
        ['a focusable element', `<span tabindex="0"><span id="target">x</span></span>`],
        ['an action', `<span class="ot-action"><svg id="target"></svg></span>`],
        ['a command', `<span class="ot-command"><svg id="target"></svg></span>`],
    ])('a click in %s keeps its own behaviour', (_, html) => {
        const {click} = setup(`<td>${html}</td>`)
        expect(isRowSelectionClick(click('target'))).toBe(false)
    })

    test('a click from a portal rendered by the row does not select', () => {
        const {click} = setup(`<td id="cell"></td>`)
        expect(isRowSelectionClick(click('in-portal'))).toBe(false)
    })

    test('a click ending a text selection does not select', () => {
        const {click} = setup(`<td id="cell"><span id="text">1.0.0</span></td>`)
        const range = document.createRange()
        range.selectNodeContents(document.getElementById('text'))
        window.getSelection().addRange(range)
        expect(isRowSelectionClick(click('text'))).toBe(false)
    })

    test('a text selection elsewhere on the page does not stop the row', () => {
        const {click} = setup(`<td id="cell"></td>`)
        const range = document.createRange()
        range.selectNodeContents(document.getElementById('elsewhere'))
        window.getSelection().addRange(range)
        expect(isRowSelectionClick(click('cell'))).toBe(true)
    })

    test('the second click of a double click does not toggle again', () => {
        const {click} = setup(`<td id="cell"></td>`)
        expect(isRowSelectionClick(click('cell', 2))).toBe(false)
    })

})

describe('createRowSelectionGuard', () => {

    afterEach(() => {
        document.body.innerHTML = ''
    })

    // The popup of a click popover or dropdown, as antd renders it in a portal: it keeps it in the
    // DOM once closed, with a `-hidden` class
    const addPopup = (classes) =>
        document.body.insertAdjacentHTML('beforeend', `<div id="popup" class="${classes}"><p>Content</p></div>`)

    // A pointer click on a row: `detail` counts the clicks
    const pointerClick = (guard, click) => {
        guard.onPointerDown()
        return guard.isSelectionClick(click)
    }

    test('a click on the empty space of a row selects', () => {
        const {click} = setup(`<td id="cell"></td>`)
        expect(pointerClick(createRowSelectionGuard(), click('cell'))).toBe(true)
    })

    test.each([
        ['popover', `ant-popover ${CLICK_POPOVER}`],
        ['dropdown', `ant-dropdown ${CLICK_POPOVER}`],
    ])('a click dismissing an open click %s does not select', (_, classes) => {
        const {click} = setup(`<td id="cell"></td>`)
        addPopup(classes)
        const guard = createRowSelectionGuard()
        guard.onPointerDown()
        // The popup closes between the pointer down and the click
        document.getElementById('popup').classList.add('ant-popover-hidden')
        expect(guard.isSelectionClick(click('cell'))).toBe(false)
    })

    test('the click after the dismissing one selects again', () => {
        const {click} = setup(`<td id="cell"></td>`)
        addPopup(`ant-popover ${CLICK_POPOVER}`)
        const guard = createRowSelectionGuard()
        expect(pointerClick(guard, click('cell'))).toBe(false)
        document.getElementById('popup').classList.add('ant-popover-hidden')
        expect(pointerClick(guard, click('cell'))).toBe(true)
    })

    test.each([
        ['popover', `ant-popover ant-popover-hidden ${CLICK_POPOVER}`],
        ['dropdown', `ant-dropdown ant-dropdown-hidden ${CLICK_POPOVER}`],
    ])('a closed click %s, still in the DOM, does not stop the selection', (_, classes) => {
        const {click} = setup(`<td id="cell"></td>`)
        addPopup(classes)
        expect(pointerClick(createRowSelectionGuard(), click('cell'))).toBe(true)
    })

    test('an open hover card, which closes on its own, does not stop the selection', () => {
        const {click} = setup(`<td id="cell"></td>`)
        addPopup('ant-popover')
        expect(pointerClick(createRowSelectionGuard(), click('cell'))).toBe(true)
    })

    test('an expanded menu, which is no popover, does not stop the selection', () => {
        // A submenu title of an inline menu, kept in the DOM of a closed drawer
        const {click} = setup(`<td id="cell"></td>`)
        document.body.insertAdjacentHTML('beforeend', `<div aria-haspopup="true" aria-expanded="true">Group</div>`)
        expect(pointerClick(createRowSelectionGuard(), click('cell'))).toBe(true)
    })

    test('a click without a pointer, as the keyboard or a script gives, keeps no memory of an earlier one', () => {
        const {click} = setup(`<td id="cell"></td>`)
        addPopup(`ant-popover ${CLICK_POPOVER}`)
        const guard = createRowSelectionGuard()
        // A pointer down with the popover open, released outside of the row: no click on it
        guard.onPointerDown()
        document.getElementById('popup').classList.add('ant-popover-hidden')
        expect(guard.isSelectionClick(click('cell', 0))).toBe(true)
    })

    test('the other rules of a row selection click still apply', () => {
        const {click} = setup(`<td id="cell"></td><td><button id="button">OK</button></td>`)
        const guard = createRowSelectionGuard()
        expect(pointerClick(guard, click('button'))).toBe(false)
        expect(pointerClick(guard, click('cell', 2))).toBe(false)
    })

})
