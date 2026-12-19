import {graphQLCall, graphQLCallMutation} from "@ontrack/graphql";

const gqlWidgetDefinition = `
    errors { message }
    problems { location code message }
    widgetDefinition { id name state scope }
`

/**
 * Content of a widget definition, for the mutations which take one. The view holds bindings
 * (`$path`, `$item`), which a GraphQL literal does not accept: it is always sent as a variable.
 */
const contentVariables = ({name, description = "", query, variables = [], view}) => ({
    name,
    description,
    query,
    variables,
    view,
})

const call = async (connection, userNode, query, variables) => {
    const data = await graphQLCallMutation(connection, userNode, query, variables)
    return data[userNode].widgetDefinition
}

/**
 * Creates a widget definition, publishes it and shares it: it can be placed on any dashboard, by
 * any user.
 *
 * @param connection Connection to Yontrack
 * @param content `{name, description, query, variables, view}`
 * @return The published definition: `{id, name, state, scope}`
 */
export const createSharedWidgetDefinition = async (connection, content) => {
    const published = await createPrivateWidgetDefinition(connection, content)
    return call(
        connection,
        'shareWidgetDefinition',
        `
            mutation ShareWidgetDefinition($id: String!) {
                shareWidgetDefinition(input: {id: $id}) {
                    ${gqlWidgetDefinition}
                }
            }
        `,
        {id: published.id}
    )
}

/**
 * Creates a widget definition and publishes it, without sharing it: it stays private to the user
 * of the connection, who is the only one to place it on a dashboard.
 *
 * @param connection Connection to Yontrack
 * @param content `{name, description, query, variables, view}`
 * @return The published definition: `{id, name, state, scope}`
 */
export const createPrivateWidgetDefinition = async (connection, content) => {
    const draft = await createWidgetDefinitionDraft(connection, content)
    return publishWidgetDefinition(connection, draft.id)
}

/**
 * Creates a widget definition and leaves it as a draft: only the user of the connection sees it,
 * and it cannot be placed on a dashboard.
 *
 * @param connection Connection to Yontrack
 * @param content `{name, description, query, variables, view}`
 * @return The draft: `{id, name, state, scope}`
 */
export const createWidgetDefinitionDraft = (connection, content) =>
    call(
        connection,
        'createWidgetDefinitionDraft',
        `
            mutation CreateWidgetDefinitionDraft(
                $name: String!,
                $description: String!,
                $query: String!,
                $variables: [WidgetDefinitionVariableInput!]!,
                $view: JSON,
            ) {
                createWidgetDefinitionDraft(input: {
                    name: $name,
                    description: $description,
                    query: $query,
                    variables: $variables,
                    view: $view,
                }) {
                    ${gqlWidgetDefinition}
                }
            }
        `,
        contentVariables(content)
    )

/**
 * Opens a draft on a published widget definition, for the user of the connection: the definition
 * is left as it is.
 *
 * @param connection Connection to Yontrack
 * @param id ID of the published definition
 * @return The draft: `{id, name, state, scope}`
 */
export const openWidgetDefinitionDraft = (connection, id) => call(
    connection,
    'openWidgetDefinitionDraft',
    `
        mutation OpenWidgetDefinitionDraft($id: String!) {
            openWidgetDefinitionDraft(input: {id: $id}) {
                ${gqlWidgetDefinition}
            }
        }
    `,
    {id}
)

/**
 * Gets a widget definition the user of the connection can see.
 *
 * @return `{id, name, state, scope}`, `null` when there is none
 */
export const findWidgetDefinition = async (connection, id) => {
    const data = await graphQLCall(
        connection,
        `query WidgetDefinition($id: String!) { widgetDefinition(id: $id) { id name state scope } }`,
        {id}
    )
    return data.widgetDefinition
}

/**
 * Replaces the content of a published widget definition, the way its author does: a draft is
 * opened on it, saved with the new content and published over it. The definition keeps its ID.
 *
 * @param connection Connection to Yontrack
 * @param id ID of the published definition
 * @param content `{name, description, query, variables, view}`
 */
export const republishWidgetDefinition = async (connection, id, content) => {
    const draft = await openWidgetDefinitionDraft(connection, id)
    await call(
        connection,
        'saveWidgetDefinitionDraft',
        `
            mutation SaveWidgetDefinitionDraft(
                $id: String!,
                $name: String!,
                $description: String!,
                $query: String!,
                $variables: [WidgetDefinitionVariableInput!]!,
                $view: JSON,
            ) {
                saveWidgetDefinitionDraft(input: {
                    id: $id,
                    name: $name,
                    description: $description,
                    query: $query,
                    variables: $variables,
                    view: $view,
                }) {
                    ${gqlWidgetDefinition}
                }
            }
        `,
        {id: draft.id, ...contentVariables(content)}
    )
    return publishWidgetDefinition(connection, draft.id)
}

const publishWidgetDefinition = (connection, id) => call(
    connection,
    'publishWidgetDefinition',
    `
        mutation PublishWidgetDefinition($id: String!) {
            publishWidgetDefinition(input: {id: $id}) {
                ${gqlWidgetDefinition}
            }
        }
    `,
    {id}
)
