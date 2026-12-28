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

## Charts

Ask about a trend or a distribution - _"how did the builds of main evolve over the last 30
days?"_, _"failures by validation this month"_ - and the chat answers with a **live chart**: a
line chart for a trend over time, a bar chart or a pie chart to compare categories. One chart per
question, unless you ask for more.

* **A chart is a widget definition**, not a picture: a GraphQL query, its variables and one
  `ChartLine`, `ChartBar` or `ChartPie` block, as in a [widget definition](../dashboards/widget-definitions/views.md#charts).
  The assistant never writes the figures of a chart: the chart reads them itself.
* **Its data is live.** The chart runs its query **as you**, each time the conversation is shown -
  the frame says _live data_. Opened again tomorrow, it is up to date; shown to nobody but you, it
  only reads what you may see.
* **It is checked when it is drawn.** Before a chart is shown, Yontrack validates it as a widget
  definition and runs its query as you, read-only: a chart which does not validate is never shown,
  the assistant being told why so that it fixes it. It is told how many items the chart reads, and
  a few of them, to comment on it.
* **A chart which no longer runs** - a field gone after an upgrade, an entity deleted - shows its
  error in its own frame. The rest of the conversation is unaffected.
* **Save as widget** opens the [widget designer](../dashboards/widget-definitions/index.md) on a new
  draft of yours, made of the chart: its title as the name, its query, its variables and its view.
  Change it, then publish it from the designer as any widget definition. The chat itself never
  saves a widget.

Tables stay Markdown: only a trend or a distribution is drawn.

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
