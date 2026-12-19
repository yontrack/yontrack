import AceEditor from "react-ace";
import {useAceTheme} from "@components/theme/useAceTheme";

/**
 * An editable text of the designer: the GraphQL query or the JSON of the view.
 *
 * The modes are imported in `_app.js`. The workers of Ace are not used: the problems come from
 * the server, as `annotations`.
 *
 * @param name Name of the editor, unique on the page
 * @param mode Mode of Ace: `graphqlschema` or `json`
 * @param value Text
 * @param onChange Called with the new text
 * @param problems Problems to show in the gutter: the ones which have a `line`
 * @param label What the editor edits, for assistive technologies
 */
export default function CodeEditor({name, mode, value, onChange, problems = [], label, height = "28em"}) {
    const theme = useAceTheme()
    const annotations = problems
        .filter(problem => typeof problem.line === 'number')
        .map(problem => ({
            row: problem.line - 1,
            column: (problem.column ?? 1) - 1,
            type: "error",
            text: problem.message,
        }))
    return (
        <div data-testid={`widget-designer-${name}-editor`}>
            <AceEditor
                name={`widget-designer-${name}`}
                mode={mode}
                theme={theme}
                value={value}
                onChange={onChange}
                annotations={annotations}
                width="100%"
                height={height}
                showPrintMargin={false}
                tabSize={2}
                setOptions={{
                    useWorker: false,
                }}
                editorProps={{$blockScrolling: true}}
                aria-label={label}
            />
        </div>
    )
}
