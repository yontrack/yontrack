# Write modes

Through the [MCP server](index.md), agents read Yontrack. They may also **write** - create projects,
branches and builds, record validations, promote, link builds - but only under an explicit choice:
the **write mode** of the account, for the MCP server.

The [AI chat](../ai-assistant/chat.md#making-changes) of the UI writes with the same tools and the
same modes, through a **channel of its own**: each channel - the MCP server, the AI chat - has its
own ceiling and its own mode per account, independent of each other.

| Mode | What the agents may do |
|---|---|
| **Read-only** | Only read: no write tool is listed. The default. |
| **Confirm** | Each write waits for the approval of a human, in Yontrack - or in the MCP client when it supports it: see [Confirm mode](agent-actions.md). |
| **Auto** | Writes run at once, each one recorded as an [agent action](#agent-actions). |

A mode never widens what an account may do: a write runs with the **permissions of the caller** -
for an [agent](../agents/index.md), those of its owner narrowed by the agent policy, so that an
agent promotes only to a promotion level which admits agents. A write the caller is not allowed to
do fails, as it would through the GraphQL API.

## The ceiling

An administrator sets the **ceiling** of each channel - the MCP server, the AI chat: no account goes
above it, whatever it chose. It is **read-only** by default - so that, out of the box, no agent
writes, nor the chat.

The ceiling is a global setting, under *Settings* > *Agent write modes*, or through
[CasC](../configuration/casc.md):

```yaml
ontrack:
  config:
    settings:
      agent-write-modes:
        mcp: AUTO
        chat: CONFIRM
```

The values are `READ_ONLY`, `CONFIRM` and `AUTO`. Lowering the ceiling takes effect at once, for
every account, on its next request: the modes the accounts chose are kept, and apply again when
the ceiling is raised.

## Choosing a mode

Each user chooses its mode on its **profile** page, under *Agent write mode* - one row per channel,
*MCP server* and *AI chat*: the modes above the ceiling cannot be chosen. The page shows the mode chosen, the ceiling, and the mode in effect - the
lowest of the two.

The mode of an **agent** is chosen by its **owner** - or an administrator - on the page of the
agent, with the same select - for the MCP server only: an agent does not use the AI chat. An agent
never sets its own mode.

A [read-only token](../security/tokens.md) is always read-only, whatever the mode of its account.

Through the GraphQL API, the `agentWriteModes` query gives the modes of the current user - or of
one of its agents, with `agentId` - and the `setAgentWriteMode` mutation sets one, for a `channel`:
`MCP` or `CHAT`.

## Write tools

The write tools of the MCP server are the mutation tools of the `yontrack-mcp` sidecar, with the
same names, inputs and outputs:

| Tool | What it does |
|---|---|
| `create_project` | Creates a project |
| `create_branch` | Creates a branch in a project |
| `create_build` | Creates a build on a branch |
| `create_validation_stamp` | Creates a validation stamp on a branch |
| `create_validation_run` | Validates a build on a validation stamp, with a status |
| `create_promotion_level` | Creates a promotion level on a branch |
| `promote_build` | Promotes a build to a promotion level |
| `set_build_links` | Links a build to other builds |

They carry the MCP annotations `readOnlyHint: false` and `destructiveHint: false` - none of them
deletes nor overwrites anything.

They are listed by `tools/list` only when the mode in effect is **confirm** or **auto**. The server is stateless:
the list is computed for each request, and a client which listed the tools before the mode changed
gets, when it calls one, the error result:

> Writes are not enabled for your account on this channel (mode: read-only). Change it in your
> Yontrack profile.

`graphql_query` stays read-only in every mode: an arbitrary mutation cannot be summarised for a
human.

## Agent actions

Every write an agent asks for is recorded as an **agent action**, before it runs: who asked for it
(the agent, or the person), who is accountable for it (the owner of the agent, or the person), the
tool and its arguments, a summary for a human ("Promote the build 1.4.2 of my-app/main to GOLD"),
the name of the client (its `User-Agent`), the [agent session](../agents/index.md) when the agent
gave one, and the project the arguments name, when there is one.

In auto mode, an action is then run, and marked **executed** - with its result - or **failed** -
with its error. In confirm mode, it is recorded **pending**, and runs only once its owner approves
it - see [Confirm mode](agent-actions.md). Results and errors are cut as the results of the tools are
(`ontrack.config.extension.ai.tool-result-max-size`).

Each one posts an event, on its project when there is one, to which notifications can be
subscribed - none is by default:

| Event | When |
|---|---|
| `agent_action_executed` | A write has run and succeeded |
| `agent_action_failed` | A write has run and failed: refused by the permissions or the agent policy, invalid, or not answering in time |
| `agent_action_approved` | A pending write was approved by its owner (confirm mode) |
| `agent_action_rejected` | A pending write was rejected by its owner (confirm mode) |
| `agent_action_expired` | A pending write was not decided in time (confirm mode) |

The agent actions are kept **30 days**, then deleted by a daily job. The retention is a static
configuration property:

```yaml
ontrack:
  config:
    extension:
      ai:
        agent-actions:
          retention: 30d
```

The actions are recorded whether the AI assistant is enabled or not.
