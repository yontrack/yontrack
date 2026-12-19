import {gql} from "graphql-request";
import {callGraphQL, useQuery} from "@components/services/GraphQL";

const EMPTY = []

/**
 * The widget definitions the current user can see: the shared ones, their own private ones and
 * their own drafts, sorted by name. `widgetLibraryModel` splits them.
 *
 * @param refreshState Refresh trigger
 * @return `{definitions, loading, error}` - `loading` stays true until the first answer
 */
export const useWidgetLibrary = ({refreshState}) => {
    const {data, loading, error, finished} = useQuery(
        gql`
            query WidgetLibrary {
                widgetDefinitions {
                    id
                    name
                    description
                    scope
                    state
                    draftOf
                    draft {
                        id
                    }
                    owner {
                        id
                        fullName
                    }
                    authorizations {
                        edit
                        share
                        delete
                    }
                }
            }
        `,
        {
            deps: [refreshState],
            dataFn: data => data.widgetDefinitions ?? EMPTY,
        }
    )
    return {
        definitions: data ?? EMPTY,
        loading: !error && (loading || !finished),
        error,
    }
}

/**
 * Runs a mutation on a widget definition and gives the reason of its refusal, as the server words
 * it: a user error of the payload (a definition in use, a name already taken) or a GraphQL error
 * (a forbidden action).
 *
 * @return The message of the refusal, `null` when the mutation was done
 */
const refusalOf = async (query, userNodeName, id) => {
    try {
        const data = await callGraphQL({query, variables: {id}})
        return data?.[userNodeName]?.errors?.[0]?.message ?? null
    } catch (error) {
        return error.message
    }
}

/**
 * Shares a private published widget definition with every user. This cannot be undone.
 *
 * @return The message of the refusal, `null` when the definition was shared
 */
export const shareWidgetDefinition = (id) => refusalOf(
    gql`
        mutation ShareWidgetDefinition($id: String!) {
            shareWidgetDefinition(input: {id: $id}) {
                errors {
                    message
                }
            }
        }
    `,
    'shareWidgetDefinition',
    id,
)

/**
 * Deletes a widget definition or a draft. The server refuses to delete a definition in use.
 *
 * @return The message of the refusal, `null` when the definition was deleted
 */
export const deleteWidgetDefinition = (id) => refusalOf(
    gql`
        mutation DeleteWidgetDefinition($id: String!) {
            deleteWidgetDefinition(input: {id: $id}) {
                errors {
                    message
                }
            }
        }
    `,
    'deleteWidgetDefinition',
    id,
)
