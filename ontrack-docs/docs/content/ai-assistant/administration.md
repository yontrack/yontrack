# Administering the assistant

Once the deployer has [enabled the assistant](deployment.md) and the licence allows it, an
administrator decides who may use it, and can follow its use in the events.

## Who may use it

Using the assistant is the `AssistantUse` global function. Every turn calls a model and costs
money, so it is **opt-in**:

* the **administrators** hold it;
* the **`AI_ASSISTANT_USER`** global role (_AI assistant user_) grants it, and nothing else. It is
  meant to be held together with another role, like _PARTICIPANT_ - roles
  [add up](../security/roles.md#roles-add-up). Give it to the accounts or the groups which may use
  the assistant;
* **no other built-in role** holds it, and no setting grants it to everyone.

It is **never granted to an [agent](../agents/index.md)** nor to a
[read-only token](../security/tokens.md), whatever their account holds.

The widget designer assistant also needs what the widget designer needs: the `DashboardEdition`
global function. See [Widget definitions](../dashboards/widget-definitions/index.md#permissions).

A user holding `AssistantUse` uses the assistant only when it is also enabled and licensed. In the
API, `aiAssistant { available models defaultModel }` tells the current user whether the assistant
is available to them, and with which models - never the endpoint nor the credentials of the
provider.

## Conversations are private

A conversation - an assistant session - is visible to its owner only. **An administrator cannot
read the conversations of other users**, through the UI or the API. What is recorded for everyone
else is the audit event below.

## Audit

A conversation starts with the first message of its user - opening the widget designer starts
none. Each conversation records **one event when it ends**, `ai_assistant_session_end`, in the
[events](../operations/events.md) of the instance. It is about no project, and is seen by the
holders of the events audit function. It holds:

| Value | Description |
|-------|-------------|
| `SESSION` | ID of the conversation |
| `OWNER` | The account owning it, by its email |
| `ASSISTANT` | ID of the assistant, `widget-designer` |
| `MODEL` | The model of the conversation |
| `TURNS` | Its number of turns |
| `INPUT_TOKENS`, `OUTPUT_TOKENS` | The totals of its calls to the model |
| `END` | How it ended |

The user of the event is who ended it, the owner being one of its values. It ends as:

| `END` | When |
|-------|------|
| `DELETED` | Its owner deleted it. |
| `CLOSED` | The feature it was about closed it - for the widget designer, when the draft was published or deleted. |
| `EXPIRED` | The retention deleted it, after `session-retention` without activity (30 days by default). |

**No conversation content is ever recorded**: neither the messages, nor the replies, nor the tool
calls and their results, nor what the conversation was about.

The deletion of an account deletes its conversations, without an event.

For the use across all users, see the [metrics](deployment.md#metrics) of the assistant, which are
never tagged by user. The event is described in the
[reference](../generated/events/event-ai_assistant_session_end.md).
