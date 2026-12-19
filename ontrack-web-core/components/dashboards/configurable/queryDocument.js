import {parse} from "graphql/language/parser";
import {Kind} from "graphql/language/kinds";

/**
 * Checks the GraphQL document of a widget definition before it runs: it must hold exactly one
 * operation, and that operation must be a query.
 *
 * Publishing a definition checks the same on the server (`WidgetDefinitionQueryValidation`), and
 * this repeats it on purpose: the query of a widget runs in the browser, as whoever looks at the
 * dashboard, and a mutation written by somebody else must never run with their rights - whatever
 * way the definition was stored.
 *
 * It never throws.
 *
 * @param query Text of the document
 * @return `{ok: true}`, or `{ok: false, message}` with the reason of the refusal
 */
export function checkQueryDocument(query) {
    if (typeof query !== 'string' || !query.trim()) {
        return refused("The widget definition has no query.")
    }
    let document
    try {
        document = parse(query)
    } catch (error) {
        return refused(`The query of the widget definition is not GraphQL: ${error.message}`)
    }
    const operations = document.definitions.filter(it => it.kind === Kind.OPERATION_DEFINITION)
    if (operations.length !== 1) {
        return refused(`A widget runs exactly one query: this document holds ${operations.length} operations.`)
    }
    const operation = operations[0].operation
    if (operation !== 'query') {
        return refused(`Only a query can run in a widget: this one is a ${operation}.`)
    }
    return {ok: true}
}

const refused = (message) => ({ok: false, message})
