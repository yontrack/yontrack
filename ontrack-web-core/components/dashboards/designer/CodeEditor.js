import {useRef} from "react";
import AceEditor from "react-ace";
import {useAceTheme} from "@components/theme/useAceTheme";

/**
 * Completer of Ace offering some words, whatever the position: what the schema of the views allows.
 * It reads the words through a ref, so that the editor keeps one completer for its whole life.
 */
const wordsCompleter = (wordsRef) => ({
    // A key of a binding starts with $, and a transform may have a - in its name
    identifierRegexps: [/[a-zA-Z_0-9$\-¢-￿]/],
    getCompletions: (editor, session, pos, prefix, callback) => {
        callback(null, (wordsRef.current ?? []).map(word => ({
            caption: word.value,
            value: word.value,
            meta: word.meta,
            score: 1000,
        })))
    },
})

/**
 * An editable text of the designer: the GraphQL query or the JSON of the view.
 *
 * The modes are imported in `_app.js`. The workers of Ace are not used: the problems come from
 * the server, as `annotations`. Given `completions`, the editor completes the words it is given as
 * the author types - `ext-language_tools` is loaded with the first editor which needs it.
 *
 * @param name Name of the editor, unique on the page
 * @param mode Mode of Ace: `graphqlschema` or `json`
 * @param value Text
 * @param onChange Called with the new text
 * @param problems Problems to show in the gutter: the ones which have a `line`
 * @param label What the editor edits, for assistive technologies
 * @param completions Words to complete: `{value, meta}` (`viewCompletions`), none by default
 */
export default function CodeEditor({name, mode, value, onChange, problems = [], label, height = "28em", completions}) {
    const theme = useAceTheme()
    const words = useRef(completions)
    words.current = completions
    const annotations = problems
        .filter(problem => typeof problem.line === 'number')
        .map(problem => ({
            row: problem.line - 1,
            column: (problem.column ?? 1) - 1,
            type: "error",
            text: problem.message,
        }))
    const onLoad = (editor) => {
        if (!completions) return
        import("ace-builds/src-noconflict/ext-language_tools").then(() => {
            editor.completers = [wordsCompleter(words)]
            editor.setOptions({enableBasicAutocompletion: true, enableLiveAutocompletion: true})
        })
    }
    return (
        <div data-testid={`widget-designer-${name}-editor`}>
            <AceEditor
                name={`widget-designer-${name}`}
                mode={mode}
                theme={theme}
                value={value}
                onChange={onChange}
                onLoad={onLoad}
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
