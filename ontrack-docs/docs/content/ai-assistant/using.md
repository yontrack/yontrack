# Using the assistant

The widget designer assistant lives in the
[widget designer](../dashboards/widget-definitions/index.md#the-widget-designer). When the
assistant is [available to you](index.md#who-can-use-it), the designer has a third area,
_Assistant_, beside the editor and the preview. Otherwise that area is absent, and the designer
works as a manual editor.

!!! note

    The widget designer belongs to the desktop UI: the [mobile UI](../mobile/index.md) offers
    neither the designer nor the assistant.

## The conversation

Describe the widget you want in the message box, and send it with _Enter_ (_Shift+Enter_ for a new
line). For example: _"The last five builds of a branch, with their promotions"_.

The assistant then works on your message - a **turn** - and the conversation shows what it does as
it goes, step by step: the tools it calls (_Searches the GraphQL schema_, _Describes a GraphQL
type_, _Looks up an entity_, _Runs a GraphQL query_, _Lists the blocks a view can use_, _Proposes a
widget definition_), its replies, and finally its answer. There is no streaming: each step appears
once it is done. While a turn runs, you cannot send another message.

The assistant only designs widgets: a request about anything else is **declined** in a short
sentence, which still uses your [budget](#limits).

The assistant reads **your draft as it is** each time it calls the model: the draft is saved before
each of your messages, so the changes you make by hand between two messages are what it works from.

The first time a conversation is shown, a notice reminds you that your messages, the draft and the
results of the queries the assistant runs - real Yontrack data - are sent to the AI provider
configured for Yontrack. You can close it.

### Choosing a model

When the deployer lists several models, the area lets you choose one **before your first
message**. The model is then shown, and stays the one of this conversation. With a single model,
there is nothing to choose.

## Proposals

When the assistant has a definition to offer, it proposes it. Yontrack checks the proposal exactly
as it would check a publication - except for the name, which stays yours:

* a proposal with problems goes back to the assistant, which fixes it. The conversation says how
  many problems were found;
* a valid proposal is shown as a card, _Proposed widget definition_, with its own preview. The
  latest one is previewed at once; for an earlier one, use _Show the preview_.

_Accept_ replaces the **query, the variables and the view** of your draft with the proposal. The
name and the description of the draft are not touched. The draft is then saved as after any other
change, and the proposal is marked _Accepted_.

Accepting is never final: the draft is still yours, you can edit it by hand, ask the assistant for
changes, accept another proposal, and you decide when to [publish](../dashboards/widget-definitions/index.md#publishing).

## Drafts and conversations

A conversation belongs to **one draft**, and a draft has at most **one conversation**:

* **Resuming**: leave the designer and come back to the draft later, from the widget library: the
  conversation is where you left it.
* **Publishing or deleting the draft deletes its conversation.** Deleting a published definition,
  which deletes the draft opened on it, deletes that conversation too.
* **Expired conversations**: a conversation with no activity for a while - 30 days unless the
  deployer changed it - is deleted. The draft itself is kept. Reopening the draft says
  _The previous conversation about this draft no longer exists_, and a new conversation starts,
  from the draft as it is.

A conversation is visible to you only: nobody else, not even an administrator, can read it.

## Limits

Each turn calls a model, which costs money. The deployer sets limits, and when one is reached the
turn stops with a message saying which:

| Limit | Default | What happens |
|-------|---------|--------------|
| Daily token budget | 2,000,000 tokens per user | The budget covers all your conversations. It is renewed at **midnight UTC**. Once it is used up, the assistant stops before its next call to the model. |
| Tokens per turn | 500,000 | The turn stops; send a message to go on. |
| Tool calls per turn | 25 | The turn stops; send a message to go on. |
| Turns per conversation | 50 | Every further message of the conversation is answered that the limit is reached. |
| Length of a message | 4,000 characters | The message box shows a counter and stops there. A longer message is refused, and nothing is sent. |
| Length of a reply | 4,000 characters | A longer reply of the assistant is cut, and says so. A proposal is never cut. |

The title of the area shows **what remains of your budget today**, and its tooltip what was used.
A limit is checked before each call to the model, never during one: the call which crosses a limit
completes, so the use can go slightly beyond it.

Deleting a conversation does not give its tokens back: the budget counts what was used, whatever
became of the conversation. The budget is **yours**: using the assistant for something else than
designing widgets - or trying to - costs your own tokens, and nobody else's.

!!! note

    The designer has no command to start a new conversation on the same draft. A draft whose
    conversation has reached its limit of turns gets a new one once that conversation is deleted:
    after the retention, or when the draft is published. A new draft always starts a new
    conversation.

## When something goes wrong

* _The assistant could not answer_: the call to the model failed - the provider was unreachable,
  refused the call, or took too long. Send your message again; if it keeps failing, tell your
  administrator.
* _The assistant stopped_: a limit was reached, see above.
* A refusal shown in the area, or no conversation area after reloading the page: the assistant is
  no longer available to you - its configuration, the licence or your permissions changed.
