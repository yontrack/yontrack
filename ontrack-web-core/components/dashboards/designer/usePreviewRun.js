import {useMemo, useState} from "react";
import useWidgetDefinitionResult from "@components/dashboards/configurable/useWidgetDefinitionResult";
import {previewVariables, sampleValues} from "@components/dashboards/designer/widgetDesignerModel";

/**
 * What a preview runs: the sample values of the variables, as the author enters them, and the
 * result of the query for them. The designer holds it, so that the Blocks tab shows what the
 * bindings resolve to in the same result as the preview.
 *
 * @param definition `{query, variables}`, `null` for nothing to run
 * @return `{declared, entered, setEntered, values, result}`: the variables asking a sample value,
 * what was entered by name of variable, the values given to the query, and its result
 * (`useWidgetDefinitionResult`)
 */
export default function usePreviewRun(definition) {
    // What the author entered, by name of variable: a value which no longer fits is dropped
    const [entered, setEntered] = useState({})
    const declaredKey = JSON.stringify(previewVariables(definition?.variables))
    const declared = useMemo(() => JSON.parse(declaredKey), [declaredKey])
    // The same object as long as the variables and what was entered are the same: the renderer
    // computes the datasets again only when they change
    const values = useMemo(() => sampleValues(declared, entered), [declared, entered])
    const result = useWidgetDefinitionResult(definition ? {query: definition.query, variables: declared} : null, values)
    return {declared, entered, setEntered, values, result}
}
