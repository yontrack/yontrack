/**
 * @jest-environment node
 */
import fs from "fs"
import path from "path"
import {buildSchema, parse, validate} from "graphql"
import {
    approveMCPOAuthAuthorizationMutation,
    denyMCPOAuthAuthorizationMutation,
    mcpOAuthAuthorizationCheckQuery,
    mcpOAuthAvailableOf,
    mcpOAuthAvailableQuery,
    mcpOAuthGrantsQuery,
    revokeMCPOAuthGrantMutation,
    revokeMCPOAuthGrantsMutation,
} from "@components/extension/mcp/oauth/mcpOAuthGraphQL"

/**
 * The GraphQL of the consent page and of the authorized clients (#2314), checked against the
 * schema: a mistyped field fails the whole document, and the consent page then cannot authorize
 * any client.
 */
describe('the GraphQL of the MCP authorization server', () => {

    const schema = buildSchema(
        fs.readFileSync(path.join(process.cwd(), 'ontrack.graphql'), 'utf-8'),
    )

    it.each([
        ['the check of an authorization request', mcpOAuthAuthorizationCheckQuery],
        ['the approval', approveMCPOAuthAuthorizationMutation],
        ['the denial', denyMCPOAuthAuthorizationMutation],
        ['the grants', mcpOAuthGrantsQuery],
        ['the revocation of a grant', revokeMCPOAuthGrantMutation],
        ['the revocation of all the grants', revokeMCPOAuthGrantsMutation],
        ['the availability of the MCP server', mcpOAuthAvailableQuery],
    ])('%s is valid', (_, document) => {
        const errors = validate(schema, parse(document))
        expect(errors.map(error => error.message)).toEqual([])
    })
})

describe('the availability of the MCP authorization server', () => {

    it('is the mcpOAuthAvailable field itself', () => {
        expect(mcpOAuthAvailableOf({mcpOAuthAvailable: true})).toBe(true)
        expect(mcpOAuthAvailableOf({mcpOAuthAvailable: false})).toBe(false)
    })

    it('is false when the answer says nothing', () => {
        expect(mcpOAuthAvailableOf(undefined)).toBe(false)
        expect(mcpOAuthAvailableOf({})).toBe(false)
    })

    it('is not the availability of the agent channels', () => {
        expect(mcpOAuthAvailableOf({agentActionsSummary: {available: true}})).toBe(false)
    })
})
