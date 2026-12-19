import {useQuery} from "@components/services/GraphQL";
import {checkQueryDocument} from "@components/dashboards/configurable/queryDocument";
import {checkVariableValues, graphQLVariables} from "@components/dashboards/configurable/configurableWidget";

/**
 * Runs the query of a widget definition with some values, as the current user, and tells where
 * it got to. This is the one place where the query of a definition is sent: a dashboard cell and
 * the preview of the designer both go through it.
 *
 * Nothing runs unless the values fit the variables and the document is a single query: the latter
 * is checked here, in the browser, whatever was checked when the definition was published - see
 * `checkQueryDocument`.
 *
 * @param definition `{query, variables}`, `null` for nothing to run
 * @param values Values of the variables, by name
 * @return One of
 * - `{status: 'none'}` - no definition
 * - `{status: 'configuration', problems}` - the values do not fit the variables
 * - `{status: 'refused', message}` - the document is not a single query
 * - `{status: 'error', message}` - the query failed
 * - `{status: 'loading', data}` - the query is running; `data` is the previous result, if any
 * - `{status: 'ok', data}` - the result of the query
 */
export default function useWidgetDefinitionResult(definition, values) {

    const problems = definition ? checkVariableValues(definition.variables, values) : []
    const check = definition ? checkQueryDocument(definition.query) : {ok: false}
    const runnable = !!definition && problems.length === 0 && check.ok
    const queryVariables = runnable ? graphQLVariables(definition.variables, values) : {}

    const {data, loading, error, finished} = useQuery(
        definition?.query,
        {
            variables: queryVariables,
            deps: [definition?.query, JSON.stringify(queryVariables)],
            condition: runnable,
        }
    )

    if (!definition) return {status: 'none'}
    if (problems.length > 0) return {status: 'configuration', problems}
    if (!check.ok) return {status: 'refused', message: check.message}
    if (error) return {status: 'error', message: error}
    if (loading || !finished) return {status: 'loading', data}
    return {status: 'ok', data}
}
