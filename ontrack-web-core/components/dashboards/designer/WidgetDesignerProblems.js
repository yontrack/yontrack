import {Alert} from "antd";

/**
 * The problems of one area of the designer - the header or one tab of the editor - as the
 * validation words them. Nothing when there is none.
 *
 * @param area `header`, `query`, `variables` or `view`
 * @param problems Problems of this area: `{location, code, message, line, column}`
 */
export default function WidgetDesignerProblems({area, problems}) {
    if (!problems?.length) return null
    return (
        <Alert
            type="error"
            showIcon={true}
            data-testid={`widget-designer-problems-${area}`}
            title={problems.length === 1 ? "1 problem" : `${problems.length} problems`}
            description={
                <ul style={{paddingLeft: '1.2em', margin: 0}}>
                    {
                        problems.map((problem, index) =>
                            <li key={index}>
                                {problem.message}
                                {
                                    typeof problem.line === 'number' &&
                                    ` (line ${problem.line}${typeof problem.column === 'number' ? `, column ${problem.column}` : ''})`
                                }
                            </li>
                        )
                    }
                </ul>
            }
        />
    )
}
