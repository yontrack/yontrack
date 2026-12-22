import React, {useState} from "react";
import {fireEvent, render, screen} from "@testing-library/react";
import '@testing-library/jest-dom';
import WidgetDesignerLayout from "@components/dashboards/designer/WidgetDesignerLayout";

Object.defineProperty(window, 'matchMedia', {
    writable: true,
    value: jest.fn().mockImplementation(query => ({
        matches: false,
        media: query,
        onchange: null,
        addListener: jest.fn(),
        removeListener: jest.fn(),
        addEventListener: jest.fn(),
        removeEventListener: jest.fn(),
        dispatchEvent: jest.fn(),
    })),
})

/**
 * An editor keeping a state of its own, to check it is kept while the preview is expanded.
 */
const Editor = () => {
    const [text, setText] = useState("")
    return <input data-testid="editor-input" value={text} onChange={e => setText(e.target.value)}/>
}

const renderLayout = (conversation = <div data-testid="conversation-content">Assistant</div>) => render(
    <WidgetDesignerLayout
        header={<div data-testid="header">Header</div>}
        conversation={conversation}
        editor={<Editor/>}
        preview={<div data-testid="preview-content">Preview</div>}
    />
)

describe("WidgetDesignerLayout", () => {

    it("shows the areas side by side, the preview collapsed", () => {
        renderLayout()
        const toggle = screen.getByTestId("widget-designer-preview-expand")
        expect(toggle).toHaveAttribute("aria-pressed", "false")
        expect(toggle).toHaveTextContent("Expand")
        expect(screen.getByTestId("widget-designer-conversation")).toBeVisible()
        expect(screen.getByTestId("widget-designer-editor")).toBeVisible()
    })

    it("expands the preview to the whole width, hiding the assistant and the editor but keeping their state", () => {
        renderLayout()
        fireEvent.change(screen.getByTestId("editor-input"), {target: {value: "kept"}})

        fireEvent.click(screen.getByTestId("widget-designer-preview-expand"))
        const toggle = screen.getByTestId("widget-designer-preview-expand")
        expect(toggle).toHaveAttribute("aria-pressed", "true")
        expect(toggle).toHaveTextContent("Collapse")
        expect(screen.getByTestId("widget-designer-conversation")).not.toBeVisible()
        expect(screen.getByTestId("widget-designer-editor")).not.toBeVisible()
        expect(screen.getByTestId("header")).toBeVisible()
        expect(screen.getByTestId("preview-content")).toBeVisible()
        // jsdom 31 reads a unitless 0 back as 0px (#2289)
        expect(screen.getByTestId("widget-designer-areas").style.gridTemplateColumns).toBe("minmax(0px, 1fr)")

        // Collapsed: back as it was
        fireEvent.click(toggle)
        expect(screen.getByTestId("widget-designer-editor")).toBeVisible()
        expect(screen.getByTestId("editor-input")).toHaveValue("kept")
    })

    it("collapses the preview on Escape", () => {
        renderLayout(null)
        fireEvent.click(screen.getByTestId("widget-designer-preview-expand"))
        expect(screen.getByTestId("widget-designer-editor")).not.toBeVisible()
        fireEvent.keyDown(document, {key: "Escape"})
        expect(screen.getByTestId("widget-designer-editor")).toBeVisible()
        expect(screen.getByTestId("widget-designer-preview-expand")).toHaveAttribute("aria-pressed", "false")
    })

    it("does not collapse on an Escape which closes something else, or is typed in a field", () => {
        render(
            <WidgetDesignerLayout
                header={<div>Header</div>}
                editor={<div>Editor</div>}
                preview={<div>
                    <input data-testid="sample"/>
                    <div data-testid="popup" tabIndex={0} onKeyDown={e => e.preventDefault()}>Popup</div>
                </div>}
            />
        )
        fireEvent.click(screen.getByTestId("widget-designer-preview-expand"))
        fireEvent.keyDown(screen.getByTestId("sample"), {key: "Escape"})
        expect(screen.getByTestId("widget-designer-preview-expand")).toHaveAttribute("aria-pressed", "true")
        fireEvent.keyDown(screen.getByTestId("popup"), {key: "Escape"})
        expect(screen.getByTestId("widget-designer-preview-expand")).toHaveAttribute("aria-pressed", "true")
        fireEvent.keyDown(document.body, {key: "Escape"})
        expect(screen.getByTestId("widget-designer-preview-expand")).toHaveAttribute("aria-pressed", "false")
    })

    it("never remembers the state: a new page starts collapsed", () => {
        const {unmount} = renderLayout()
        fireEvent.click(screen.getByTestId("widget-designer-preview-expand"))
        unmount()
        renderLayout()
        expect(screen.getByTestId("widget-designer-preview-expand")).toHaveAttribute("aria-pressed", "false")
    })
})
