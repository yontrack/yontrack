# AI assistant

Yontrack can call an AI model itself, to help a user author something: an **AI assistant**. The
first one is the **widget designer assistant**: in the
[widget designer](../dashboards/widget-definitions/index.md#the-widget-designer), you describe the
widget you want, and the assistant explores Yontrack and proposes a query, its variables and a
view, which you accept into your draft - or not. The second one is the **chat**: from any page,
[_Ask AI_](chat.md) answers your questions about the data of Yontrack - read-only, as you.

!!! warning "Off by default"

    The assistant is **disabled** until the deployer of Yontrack enables it and chooses a model
    provider. **When it is enabled, Yontrack data is sent to that provider**: the messages of the
    users, the draft being worked on, the page a chat message is sent about, and the results of
    the queries the assistant runs - project, branch and build names, and whatever else a user's
    queries return. See
    [Deploying the assistant](deployment.md).

## What the assistant can and cannot do

* **It only reads.** Every query it runs, it runs **as you, narrowed to read-only**: it sees what
  you are allowed to see, and nothing else, and any write is refused, as for a
  [read-only token](../security/tokens.md).
* **It never saves.** Its only output is a proposal, checked by Yontrack exactly as a publication
  would be. Accepting it, saving the draft and publishing the definition are yours.
* **What it helps to author works without it.** A widget definition is plain data: it is displayed
  with no model involved, and the designer is a complete editor on its own.

## Who can use it

The assistant is available to a user only when all of these hold:

| Condition | Set by | See |
|-----------|--------|-----|
| The assistant is enabled, with a provider and its models | The deployer, through static configuration properties | [Deploying the assistant](deployment.md) |
| The licence enables the `extension.ai` feature | The licence key | [Licensing](../appendix/licensing.md) |
| The user holds the `AssistantUse` global function | An administrator, through the `AI_ASSISTANT_USER` role | [Administering the assistant](administration.md) |

When any of them is missing, the designer simply has no conversation area, and the _Ask AI_
button and the chat page are not shown.

## Pages

* [Using the assistant](using.md) - the conversation in the widget designer, proposals, resuming,
  the daily budget.
* [Asking AI about Yontrack](chat.md) - the chat: its panel and its page, the page you are on,
  what it reads, its limits.
* [Deploying the assistant](deployment.md) - enabling it, the providers, models, caps, retention,
  metrics, proxies and licence.
* [Administering the assistant](administration.md) - who may use it, and what is recorded.
