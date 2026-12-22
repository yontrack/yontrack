import {renderHook} from "@testing-library/react";
import usePreviewRun from "@components/dashboards/designer/usePreviewRun";

describe("usePreviewRun", () => {

    it("gives the same values from one render to the next, as long as nothing changes", () => {
        const definition = {
            query: "mutation Nothing { nothing }",
            variables: [{name: "pattern", label: "Pattern", type: "STRING", required: false, default: "a"}],
        }
        const {result, rerender} = renderHook(({definition}) => usePreviewRun(definition), {initialProps: {definition}})
        const first = result.current.values
        expect(first).toEqual({pattern: "a"})
        // Another definition object, with the same content
        rerender({definition: {...definition, variables: [...definition.variables]}})
        expect(result.current.values).toBe(first)
    })
})
