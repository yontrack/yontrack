package net.nemerosa.ontrack.extension.mcp

/**
 * The `instructions` of the MCP server: the guidance of the `yontrack-mcp` sidecar, on a Yontrack 6
 * - the agent-context and agent policy tools always there.
 */
object MCPInstructions {

    val INSTRUCTIONS = """
        Use the specific tools (list_projects, get_build, etc.) for simple, single-entity lookups.
        When a task would require calling multiple tools in a loop — for example fetching builds across many branches, or collecting validation runs for a list of builds — use graphql_query instead to retrieve all needed data in a single round-trip.
        Read the yontrack://schema resource before writing a GraphQL query to understand available types and fields.
        When displaying branches, builds, or other entities to the user, always prefer the displayName field over the name field.
        When displaying promotion levels (in any form: list, table, chart, or graph), always fetch their image using get_promotion_level_image for each level whose image field is true, and embed the returned base64 data directly as a data URI (e.g. <img src="data:image/png;base64,...">) alongside the promotion level name. Do not reference the MCP server URL for images as it is not accessible from the browser.
        To know whether a build is ready for a promotion level or a slot, what changed since what is deployed, what is deployed where, or which dependency builds are at a level, prefer build_readiness, changes_since_deployed, deployments and dependency_builds_at_level over graphql_query.
        To know what the agent behind the current token may do on a project (promote, deploy, record evidence), use agent_policy.
        For a question about how to use, set up or configure Yontrack - CI configuration, CasC, notifications, templating, auto-versioning, properties, events - search the documentation of this version with search_docs and read its pages with read_doc (or the yontrack://docs/... resources), rather than answering from memory. Cite the url of the pages used.
    """.trimIndent()
}
