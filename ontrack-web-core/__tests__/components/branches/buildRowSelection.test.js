import {isRowSelectionClick} from "@components/branches/buildRowSelection"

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
