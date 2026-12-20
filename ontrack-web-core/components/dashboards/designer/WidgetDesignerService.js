import {gql} from "graphql-request";
import {callGraphQL} from "@components/services/GraphQL";
import {STARTER_CONTENT} from "@components/dashboards/designer/widgetDesignerModel";

/**
 * The calls of the designer page. None of them throws: a refusal - a user error of a payload or
 * a GraphQL error - comes back as a `refusal`, the message the server words.
 */

const gqlDesignerDefinition = gql`
    fragment DesignerDefinition on WidgetDefinition {
        id
        name
        description
        scope
        state
        draftOf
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
        authorizations {
            edit
            share
        }
    }
`

const contentInput = `
    $name: String!,
    $description: String!,
    $query: String!,
    $variables: [WidgetDefinitionVariableInput!]!,
    $view: JSON,
`

const contentFields = `
    name: $name,
    description: $description,
    query: $query,
    variables: $variables,
    view: $view,
`

/**
 * What the mutations and the validation take: the view is a JSON variable, never a literal - it
 * holds bindings (`$path`, `$item`).
 */
const contentVariables = ({name, description, query, variables, view}) => ({
    name,
    description,
    query,
    variables,
    view: view ?? null,
})

const messageOf = (error) => error?.message ?? String(error)

/**
 * Runs a mutation returning a `WidgetDefinitionPayload`.
 *
 * @return `{definition}`, or `{refusal, problems}`
 */
const mutate = async (query, userNodeName, variables) => {
    try {
        const data = await callGraphQL({query, variables})
        const payload = data?.[userNodeName]
        const refusal = payload?.errors?.[0]?.message
        if (refusal) {
            return {refusal, problems: payload.problems ?? null}
        } else if (payload?.widgetDefinition) {
            return {definition: payload.widgetDefinition}
        } else {
            return {refusal: "The server did not answer."}
        }
    } catch (error) {
        return {refusal: messageOf(error)}
    }
}

const findDefinition = async (id) => {
    const data = await callGraphQL({
        query: gql`
            query DesignerDefinition($id: String!) {
                widgetDefinition(id: $id) {
                    ...DesignerDefinition
                }
            }
            ${gqlDesignerDefinition}
        `,
        variables: {id},
    })
    return data?.widgetDefinition ?? null
}

/**
 * Creates the draft of a new definition.
 *
 * @return `{definition}` or `{refusal}`
 */
export const createDraft = (content = STARTER_CONTENT) => mutate(
    gql`
        mutation DesignerCreateDraft(${contentInput}) {
            createWidgetDefinitionDraft(input: {${contentFields}}) {
                errors {
                    message
                }
                widgetDefinition {
                    ...DesignerDefinition
                }
            }
        }
        ${gqlDesignerDefinition}
    `,
    'createWidgetDefinitionDraft',
    contentVariables(content),
)

/**
 * Opens the draft of a published definition, or gets back the one the user has already opened.
 * The server refuses when somebody else has a draft on the definition.
 *
 * @return `{definition}` - the draft - or `{refusal}`
 */
export const openDraft = (id) => mutate(
    gql`
        mutation DesignerOpenDraft($id: String!) {
            openWidgetDefinitionDraft(input: {id: $id}) {
                errors {
                    message
                }
                widgetDefinition {
                    ...DesignerDefinition
                }
            }
        }
        ${gqlDesignerDefinition}
    `,
    'openWidgetDefinitionDraft',
    {id},
)

/**
 * Gets the draft the designer works on.
 *
 * - Nothing to open: the draft of a new definition is created.
 * - A draft: itself.
 * - A published definition: the draft opened on it, which is created when there is none.
 *
 * @param id ID of a draft or of a published definition, nothing for a new definition
 * @return `{draft, published, resumed}` - `published` being the definition the draft was opened on,
 * `null` for a new definition, and `resumed` true when `id` was the draft itself, which existed
 * before - or `{refusal}`, or `{notFound: true}` when the user sees no such definition
 */
export const openDesignerDraft = async (id) => {
    try {
        if (!id) {
            const {definition, refusal} = await createDraft()
            return refusal ? {refusal} : {draft: definition, published: null}
        }
        const definition = await findDefinition(id)
        if (!definition) {
            return {notFound: true}
        } else if (definition.state === 'DRAFT') {
            return {
                draft: definition,
                published: definition.draftOf ? await findDefinition(definition.draftOf) : null,
                resumed: true,
            }
        } else {
            const {definition: draft, refusal} = await openDraft(id)
            return refusal ? {refusal} : {draft, published: definition}
        }
    } catch (error) {
        return {refusal: messageOf(error)}
    }
}

/**
 * Saves the content of a draft: a plain overwrite, which the server does not check.
 *
 * @param id ID of the draft
 * @param content `{name, description, query, variables, view}`
 * @return `{definition}` or `{refusal}`
 */
export const saveDraft = (id, content) => mutate(
    gql`
        mutation DesignerSaveDraft($id: String!, ${contentInput}) {
            saveWidgetDefinitionDraft(input: {id: $id, ${contentFields}}) {
                errors {
                    message
                }
                widgetDefinition {
                    id
                }
            }
        }
    `,
    'saveWidgetDefinitionDraft',
    {id, ...contentVariables(content)},
)

/**
 * The checks of a publication, on a content which is not published.
 *
 * @param content `{name, description, query, variables, view}`
 * @return `{problems}`, or `{refusal}` when the checks did not run
 */
export const validateContent = async (content) => {
    try {
        const data = await callGraphQL({
            query: gql`
                query DesignerValidation(${contentInput}) {
                    widgetDefinitionValidation(input: {${contentFields}}) {
                        problems {
                            location
                            code
                            message
                            line
                            column
                        }
                    }
                }
            `,
            variables: contentVariables(content),
        })
        return {problems: data?.widgetDefinitionValidation?.problems ?? []}
    } catch (error) {
        return {refusal: messageOf(error)}
    }
}

/**
 * Publishes a draft: the server checks its content and refuses it with its problems.
 *
 * @param id ID of the draft
 * @return `{definition}` - the published definition - or `{refusal, problems}`
 */
export const publishDraft = (id) => mutate(
    gql`
        mutation DesignerPublish($id: String!) {
            publishWidgetDefinition(input: {id: $id}) {
                errors {
                    message
                }
                problems {
                    location
                    code
                    message
                    line
                    column
                }
                widgetDefinition {
                    id
                    name
                    scope
                    state
                }
            }
        }
    `,
    'publishWidgetDefinition',
    {id},
)
