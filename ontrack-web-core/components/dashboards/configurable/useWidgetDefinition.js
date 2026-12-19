import {gql} from "graphql-request";
import {useQuery} from "@components/services/GraphQL";

/**
 * Loads the widget definition a configurable widget displays, as whoever looks at the dashboard.
 *
 * Only a **published** definition is one a widget can display: a definition which does not exist,
 * which the viewer cannot see, or which is a draft, is `null`.
 *
 * @param id ID of the definition
 * @return `{definition, loading, error}` - `loading` stays true until the first answer
 */
export default function useWidgetDefinition(id) {
    const hasId = typeof id === 'string' && id !== ''
    const {data, loading, error, finished} = useQuery(
        gql`
            query ConfigurableWidgetDefinition($id: String!) {
                widgetDefinition(id: $id) {
                    id
                    name
                    description
                    state
                    query
                    variables {
                        name
                        label
                        type
                        required
                        default
                        choices
                        targets {
                            project
                            branch
                            name
                        }
                    }
                    view
                }
            }
        `,
        {
            variables: {id},
            deps: [id],
            condition: hasId,
            dataFn: data => data.widgetDefinition,
        }
    )
    const definition = hasId && data && data.id === id && data.state === 'PUBLISHED' ? data : null
    return {
        definition,
        loading: hasId && !error && (loading || !finished),
        error: hasId ? error : undefined,
    }
}
