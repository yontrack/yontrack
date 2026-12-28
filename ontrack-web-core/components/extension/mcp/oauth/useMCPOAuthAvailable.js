import {useQuery} from "@components/services/GraphQL";
import {mcpOAuthAvailableOf, mcpOAuthAvailableQuery} from "@components/extension/mcp/oauth/mcpOAuthGraphQL";

/**
 * Whether the authorized MCP clients are worth showing: the authorization server of the MCP
 * clients is served by this instance - the MCP server itself, not any agent channel such as the
 * AI chat.
 */
export function useMCPOAuthAvailable() {
    const {data: available} = useQuery(mcpOAuthAvailableQuery, {
        initialData: false,
        dataFn: mcpOAuthAvailableOf,
    })
    return available === true
}
