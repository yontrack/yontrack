# Confirm mode and agent actions

In the **confirm** [write mode](write-modes.md), an agent may ask for a write through the
[MCP server](index.md), but nothing runs until a person approves it - **in Yontrack**, or, with a
client which supports it, [**in the MCP client**](#approving-in-the-client) through a form Yontrack
sends. The model cannot approve it: there is no tool to do so, and Yontrack does not rely on the
tool-call approval prompt of the client, which a client may skip.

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

## Approving in the client

A client on the **2026-07-28** version of the MCP protocol which declares **form elicitation** gets
the approval in the client: in confirm mode, a write still records its pending action first, then
the call answers with a form instead of the pending response. The client shows it to its user:

* the summary of the action, the tool, when it expires, and the link to the action in Yontrack;
* *Accept* or *Decline* - nothing else to fill in.

The client then sends the same call again with the answer, and Yontrack decides the action through
the same path as the page - the owner, the write mode and the expiry checked:

| Answer | What happens | What the call returns |
|---|---|---|
| Accept | The action is approved and runs | Its status, `executed` with its result, or `failed` with its error |
| Decline | The action is rejected, and never runs | Its status, `rejected` |
| Cancel (the form dismissed) | Nothing: the action stays pending | The pending response, to approve in Yontrack |

An answer is bound to the account which asked and to the call - the same tool and arguments - by a
signed request state, which expires with the action. An answer sent again, or after the action was
decided on the page, returns the current status of the action, as `get_pending_action` does: an
action never runs twice. Any replica of Yontrack takes the answer: nothing waits on the server.

Every other caller gets the pending response, and approves on the
[*Agent actions* page](#the-agent-actions-page):

* a client on the **2025** protocol, or one which does not declare form elicitation;
* an **agent** account - its owner approves, in Yontrack;
* an instance whose confidential store holds no key for the request state and cannot store one -
  see below.

The request state is signed with an HMAC key kept in the
[confidential store](../generated/configurations/net.nemerosa.ontrack.model.support.OntrackConfigProperties.md)
of the instance (`ontrack.config.key-store`), under the name `mcp.request-state.hmac`, so that every
replica opens what another signed:

* with a writable store - `file`, `jdbc`, `vault` - the key is **generated** on first use, and stored;
* with the read-only `secret` store, **provision** it as the file `mcp.request-state.hmac` of the store
  directory (`ontrack.config.file-key-store.directory`), 32 random bytes:

    ```bash
    openssl rand -out mcp.request-state.hmac 32
    ```

    and add it to the secret which already holds the encryption key. Until then, the approval in the
    client is off - every client approves on the page - and a warning is logged. Yontrack looks for
    the key again every minute: a key mounted after the start is found without a restart.

!!! note "Clients approving in the client"

    At the time of writing (December 2026), the clients known to speak 2026-07-28 with form
    elicitation are claude.ai, Claude Code, the GitHub Copilot CLI and Goose, as well as the clients
    built on the MCP Python SDK 2.x. VS Code / Copilot Chat, Gemini CLI, Cline, Zed and Codex use
    the 2025 protocol by default, and approve on the page. This list changes with the clients: when
    a client gets a form, it approves in the client; when it gets the pending response, on the page.

## The *Agent actions* page

The *Agent actions* entry of the user menu - shown while the MCP server or the
[AI chat](../ai-assistant/chat.md#making-changes) is enabled - opens the page of the agent actions of
the current user and of the agents it owns. An action has a **channel**: *MCP server*, or *AI chat*
for a change asked for in the chat - whose agent session is its conversation, approved here or on
its card with the same effect:

* **Pending** - for each action, its summary, its tool, its arguments (expand the row), who asked for
  it, its channel, the name of the client, the link to the agent session, when it was asked for, when it expires,
  and the *Approve* and *Reject* buttons. The URL an agent gives its user shows its action first.
* **History** - the actions of the last 7 days, whatever their mode, filtered by status, with who
  decided and, expanding the row, their result or their error.

The **top bar** shows the number of pending actions of the current user, linking to the page. It is
hidden when nothing is pending, or when neither the MCP server nor the AI chat is enabled.

## On a phone

Approving from a phone is a primary use case: the agent runs on a laptop or in a pipeline, asks, and
its user approves from wherever they are. The [mobile UI](../mobile/index.md) has a page of the
**pending** actions - summary, tool, who asked and through which channel, expiry, the arguments on
demand, *Approve* and *Reject* - reached
from the same badge in its header, and from the link an agent gives. The history and the audit stay on
the desktop UI.

## The audit

The *Agent actions audit* entry of the user menu, under *Information*, lists the agent actions of
**everyone** over the retention period (30 days), filtered by owner, agent, status and project. It is
read-only: an action is decided by its owner only.

It needs the global function `AgentActionsAudit`, granted to the administrators. It is never granted to
an agent; a read-only token may hold it, the audit being read-only. Through the GraphQL API, it is the
`agentActionsAudit` query.
