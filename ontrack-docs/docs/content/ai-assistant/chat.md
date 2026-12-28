# Asking AI about Yontrack

The **AI chat** answers your questions about the data of this Yontrack instance, in plain
language: _"Is this build ready for GOLD?"_, _"What changed since the last deployment to
production?"_, _"Which validations failed most this month?"_. Its answers come from Yontrack
itself, read as you.

!!! note

    The chat belongs to the desktop UI: the [mobile UI](../mobile/index.md) does not offer it.

## Who can use it

The chat is available on the same conditions as every [AI assistant](index.md#who-can-use-it): the
assistant is enabled by the deployer, the licence enables `extension.ai`, and you hold the
`AssistantUse` global function - an administrator, or the `AI_ASSISTANT_USER` role. It is never
available to an [agent](../agents/index.md) nor through a [read-only token](../security/tokens.md).

When any condition is missing, the _Ask AI_ button and the chat page are not shown.

## Opening the chat

* **Ask AI**, in the header of every page, or **⌘J** (**Ctrl+J** outside a Mac) from anywhere,
  opens the chat in a panel on the right, over the current page. The same shortcut closes it.
* The panel keeps its conversation while you go from page to page, and while it is closed.
* Its header starts a **new conversation**, or opens the conversation on its **full page**.

The full page, `/ai/chat`, lists your conversations on the left - by _Today_, _Last 7 days_ and
_Older_, each titled by its first message - and shows one of them on the right. From there you
resume a conversation, start a new one, or delete one.

## The page you are on

On the page of a project, a branch, a build, a promotion level or a validation stamp, the chat
shows that page as a chip above the message box: your next message is sent **with the page**, so
that _"is this build ready?"_ means the build you are looking at. The assistant is told which
page it was, for that message only.

Remove the chip to send your next messages without the page. Opening another page brings the chip
back, for that page. A conversation is not tied to a page: it carries on across them.

## What it does

* **It only reads.** It reads Yontrack with the tools of the
  [MCP server](../mcp/index.md) which only read - projects, branches, builds, validations,
  promotions, links, searches, build readiness, deployments, changes - and with GraphQL queries,
  all of them **as you, narrowed to read-only**: it sees what you may see, nothing else, and it
  changes nothing.
* **It stays on topic.** A question about anything else than the data of Yontrack is declined in
  one sentence, which still uses your [budget](using.md#limits).
* **It links what it mentions** to its page in Yontrack, and says when data is missing rather than
  inventing it. A model can still be wrong: check what matters.
* **Its answers are Markdown**: tables, lists and code are rendered. HTML in an answer is never
  rendered, and only links to Yontrack itself and `https:` links are links.
* **Its steps are shown**: the tools it called, on a line you can expand, then its answer. There
  is no streaming: each step appears once it is done.

!!! warning "Data sent to the provider"

    Your messages, the page you are on and the Yontrack data the assistant reads are sent to the
    AI provider configured for Yontrack. The chat says so the first time it is shown.

## Limits

The chat shares the limits of every assistant, set by the deployer - see
[Limits](using.md#limits) and [Caps](deployment.md#caps):

* the footer shows the **model** of the conversation - chosen before its first message when several
  are listed - and the **tokens** you used today out of your daily budget;
* a conversation has a maximum number of turns: once it is reached, the chat offers to start a
  new conversation, with your last message;
* a conversation without activity is deleted after the [retention](deployment.md#retention)
  period, 30 days by default.

## Privacy

Only you see your conversations: nobody else, administrators included, can read, resume or delete
them. What is recorded when a conversation ends - who, which model, how many tokens - never
includes what was said: see [Administering the assistant](administration.md).
