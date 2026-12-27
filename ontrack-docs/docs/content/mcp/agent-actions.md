# Confirm mode and agent actions

In the **confirm** [write mode](write-modes.md), an agent may ask for a write through the
[MCP server](index.md), but nothing runs until a person approves it **in Yontrack**. The model cannot
approve it: there is no tool to do so, and Yontrack does not rely on the approval prompt of the
client, which a client may skip.

## What the agent gets

In confirm mode, the write tools are listed as in auto mode. A call records a **pending** agent action
and changes nothing. The tool returns:

```json
{
  "status": "pending",
  "id": "4c3b1a0e-…",
  "summary": "Promote the build 1.4.2 of my-app/main to GOLD",
  "url": "https://yontrack.example.com/extension/ai/agent-actions?id=4c3b1a0e-…",
  "expiresAt": "2026-12-27T10:25:00"
}
```

followed by a text asking the model to have its user approve the action at that URL, and to check it
with the `get_pending_action` tool.

`get_pending_action(id)`, a read tool listed in every mode, returns the status of the action -
`pending`, `approved`, `rejected`, `expired`, `executed` or `failed` - who decided and when, and, once
it ran, its result or its error. A caller only sees the actions it asked for itself.

## Approving

A pending action is decided by its **owner** only: the person who asked for it, or the owner of the
agent which asked for it - not an administrator on somebody else's behalf, never an agent, and never
through a [read-only token](../security/tokens.md). It is decided once.

On approval, Yontrack runs **the stored call** - the very tool and arguments which were asked for,
bound by a hash - as the account which asked for it: an agent's permissions are those of its owner,
narrowed by the agent policy. The action is then marked **executed**, with its result, or **failed**,
with its error. If the write mode of the requester, or the ceiling, has been lowered to read-only
since, the approval is refused and the action stays pending.

A pending action **expires** after 10 minutes by default: it can no longer be approved, and a job marks
it expired, every minute. The delay is a static configuration property:

```yaml
ontrack:
  config:
    extension:
      ai:
        agent-actions:
          expiry: 10m
```

Through the GraphQL API, `pendingAgentActions` lists the pending actions of the current user,
`agentActionsHistory(status)` its actions of the last 7 days, and the `approveAgentAction` and
`rejectAgentAction` mutations decide one, by its `id`.

## The *Agent actions* page

The *Agent actions* entry of the user menu - shown while the MCP server is enabled - opens the page of
the agent actions of the current user and of the agents it owns:

* **Pending** - for each action, its summary, its tool, its arguments (expand the row), who asked for
  it, the name of the client, the link to the agent session, when it was asked for, when it expires,
  and the *Approve* and *Reject* buttons. The URL an agent gives its user shows its action first.
* **History** - the actions of the last 7 days, whatever their mode, filtered by status, with who
  decided and, expanding the row, their result or their error.

The **top bar** shows the number of pending actions of the current user, linking to the page. It is
hidden when nothing is pending, or when the MCP server is disabled.

## On a phone

Approving from a phone is a primary use case: the agent runs on a laptop or in a pipeline, asks, and
its user approves from wherever they are. The [mobile UI](../mobile/index.md) has a page of the
**pending** actions - summary, tool, expiry, the arguments on demand, *Approve* and *Reject* - reached
from the same badge in its header, and from the link an agent gives. The history and the audit stay on
the desktop UI.

## The audit

The *Agent actions audit* entry of the user menu, under *Information*, lists the agent actions of
**everyone** over the retention period (30 days), filtered by owner, agent, status and project. It is
read-only: an action is decided by its owner only.

It needs the global function `AgentActionsAudit`, granted to the administrators. It is never granted to
an agent; a read-only token may hold it, the audit being read-only. Through the GraphQL API, it is the
`agentActionsAudit` query.
