# The widget designer page

The *widget designer* is the page where a *widget definition* is created and edited by hand: an
editor of its query, its variables and its view, beside a live preview. `CONTEXT.md` (section
*Dashboards*) defines the terms; [The widget library page](widget-library.md) is where it is
reached from, [Widget blocks and views](widget-blocks.md) is what the view tab edits, and
[The configurable widget](configurable-widget.md) is what the preview imitates.

| What            | Value                                                                              |
|-----------------|------------------------------------------------------------------------------------|
| Routes          | `/core/dashboards/widget-designer` and `/core/dashboards/widget-designer/{id}` — `widgetDesignerUri({id, dashboard})` in `Links.js` |
| Pages           | `ontrack-web-core/pages/core/dashboards/widget-designer/index.js` and `[id].js`      |
| Components      | `ontrack-web-core/components/dashboards/designer/`                                   |
| Who             | The holders of `DashboardEdition`                                                    |
| Backend         | Nothing of its own: the mutations and the validation of `WidgetDefinitionController` |
| Mobile          | Not offered: `mobileRoutes.js` names it for the interstitial                         |
| UI test         | `ontrack-web-tests/tests/core/dashboards/widgetDesigner.spec.js`, page object `widgetDesigner.js`; the Blocks tab and the expanded preview in `widgetDesignerBlocks.spec.js`; the assistant in `widgetDesignerAssistant.spec.js` |

## The page always works on a draft

`openDesignerDraft` (`WidgetDesignerService`) turns what the address names into a draft:

| Address                         | What happens                                                              |
|---------------------------------|---------------------------------------------------------------------------|
| No `id`                         | `createWidgetDefinitionDraft` with `STARTER_CONTENT`: no name, a query and a view which display at once |
| `id` of a draft                 | That draft; when it was opened on a published definition, that definition is loaded too |
| `id` of a published definition  | `openWidgetDefinitionDraft`: the draft the user already has on it, or a new one |
| `id` of nothing the user sees   | A notice                                                                  |

The page then **takes the address of the draft** (`router.replace`): reloading it or coming back
to it never creates a second draft. `WidgetDesignerContent` opens once per address, and remembers
that the draft it just got is the same thing as what was asked for.

A refusal — somebody else has a draft on the definition
(`WidgetDefinitionDraftAlreadyOpenException`), or the user may not edit it — is shown on the page
as the server words it. This is why "Edit" in the library is a plain link, for a draft and for a
published definition alike.

## Layout

`WidgetDesignerLayout`: a header, then the areas side by side.

- **Header** — name, description, scope, the state of the automatic save and "Publish".
- **Editor** — four tabs: *Query* (`CodeEditor`, Ace in `graphqlschema` mode), *Variables*
  (`WidgetDesignerVariables`), *Blocks* (`blocks/WidgetDesignerBlocks`, see
  [below](#the-blocks-tab)) and *View* (`CodeEditor`, Ace in `json` mode, see
  [below](#the-view-tab)).
- **Preview** — `WidgetDesignerPreview`, with an *Expand* / *Collapse* toggle (see
  [below](#preview-expanded)).
- **Conversation** — the area of the assistant, `WidgetDesignerAssistant`, in a first column, only
  for a user holding `assistant/use` (see [below](#the-conversation-with-the-assistant)). Without
  it, the page is the manual editor, complete as it is, with no trace of the assistant.

The query editor is `react-ace`, not the editor of `graphiql`. GraphiQL 4 does not expose its
query editor without its own providers, schema fetching and storage, which is a second
application inside the page; `react-ace` is what the UI already uses for YAML and JSON, follows
the theme (`useAceTheme`) and takes the problems of the server as gutter annotations. What is
lost is completion against the schema. The Ace mode is imported in `_app.js`, with the others.

## The Blocks tab

`components/dashboards/designer/blocks/` (#2286): the view as a form, beside its JSON.

- **The JSON of the *View* tab is the source of truth.** The tab parses the text at each render;
  a change made in the form rewrites the **whole** view, `JSON.stringify(view, null, 2)`, and goes
  through the same `change({viewText})` as a keystroke in Ace — so it is saved by the automatic
  save, and the *View* tab shows it. Every edit (`viewEdit`: `setIn`, `removeIn`, `moveIn`,
  `renameKey`) **keeps the order of the keys**, a new key going at the end of its object. The
  *View* tab is always mounted (`forceRender`), so that Ace's undo takes a change of the form back.
- **While the text is not JSON**, the tab shows a notice and the last view which was, read-only
  (`ConfigProvider componentDisabled`, and the update refuses anything).
- **The outline** (`BlocksOutline`, `outlineOf`): the datasets — added under a free name,
  removed, renamed in their form (a name taken or not a name is refused; what reads the dataset is
  not changed) — then the blocks, a block held by an option right under it, found in the view
  itself whatever the block: an option holding a block (a column's `cell`), a list of blocks (a
  List's `content`), or a list of objects holding blocks (a Table's `columns`). Blocks are added at
  the end of the view, from the registered types; a block of a list of blocks is moved up and
  down, and removed.
- **The form of a node is generated from the schema of the views**, `widgetViewSchema`
  (`useWidgetViewSchema`), read by `viewSchemaModel` — no block is known by name, and a new block
  gets its form with no UI work:

  | Option kind (`optionKind`)                         | Field (`OptionField`)                                      |
  |----------------------------------------------------|------------------------------------------------------------|
  | `text`, `number`, `boolean`, `value`, `tone`       | **Literal** or **Binding**, switched by a `Segmented`      |
  | `array` (and the `repeat` of a block)              | A binding                                                  |
  | `pointer`, `choice`                                | A literal; a pointer is picked in the first item of the block's array |
  | `block`, `blocks`                                  | Opened in the outline; set, replaced or added from the registered types |
  | `objects` (columns, series)                        | An editable list, each object with the fields of its own options |
  | anything else                                      | JSON                                                       |

  An optional literal left empty removes the option. A new block, column or cell gets its
  required options only (`newBlock`, `newOptions`), a cell being a `Text` when there is one.
- **A binding** (`BindingEditor`, also the form of a dataset, which reads `$path` or `$data`
  only): its source, its pointer — typed, or **picked** in a tree (`PointerPicker`,
  `pointerTree`) of what the source reads in the preview: the result for `$path`, the datasets for
  `$data`, the current item for `$item`; a variable name for `$var` — its transforms
  (`TransformList`: added from `$defs.transform.oneOf`, reordered with `@dnd-kit/sortable` — by
  the handle, with the mouse or the keyboard — and removed) and its format
  (`$defs.formatter.oneOf`). The arguments of a transform, a formatter or an aggregation are
  fields generated from their schema too (`ArgumentFields`, `argumentKind`), with dedicated
  sub-forms for a condition (`where`, `filter`: `by`, `op`, and a value of the type the author
  chooses — a text stays a text even when it reads as a number — or a `$var`), an `aggregate`
  (named aggregations, each with its `where`), the operands of a `derive`, the values of a
  `lookup` and the steps of a `threshold`.
- **The value each binding and dataset resolves to** is shown under it (`ResolvedValue`,
  `shortValue`: shortened, "No value" for none), with `resolveBinding` against the result of the
  preview: `scopeAt` gives a dataset the datasets above it only, and a block the datasets and, as
  the current item, the **first** item of its repeat or of the rows of the block holding it. A
  tone of a block which has rows or lines — of a List, of the columns of a Table — is read in each
  of them, and is shown against the first one (`scopeAt(..., {inRows: true})`).
  For this, the designer holds what the preview runs (`usePreviewRun`: the sample values and the
  result) and gives it to `WidgetDesignerPreview` as `run`; a preview without `run` — a proposal
  of the assistant — runs its own.

## The View tab

- **Completion**: `CodeEditor` takes `completions`, the words `viewCompletions` reads in the
  schema — the keys of a view, of a block and of a binding, the block types, the option names,
  the transforms, the formatters, the aggregations and their arguments, the tones and the
  operators — offered as the author types, with their kind. It is not aware of the position in
  the document: it is a list of what the schema allows. `ext-language_tools` is imported by the
  editor which needs it, when it loads.
- **Inline problems**: the problems of the view are annotations of the gutter, at the line their
  `location` leads to (`viewProblemLines`, `lineOfPointer` — a small JSON reader keeping the line
  of each node; a location which does not exist goes to the closest node above it, a text which is
  not JSON to its first line).

## Automatic save

There is no "save" action. Every change goes to `draftSaver`:

- the **last** content only is saved, once the author has stopped for 600 ms;
- **never two saves at once**, so that an older content never lands after a newer one;
- `flush()` saves at once what is waiting — when the page is left, and before a publication.

A save is `saveWidgetDefinitionDraft`, which checks nothing, followed by
`widgetDefinitionValidation` on the same content. The header says where it is: *Changes not saved
yet*, *Saving the draft…*, *Draft saved* — which also means that the problems on the screen are
the ones of what was saved — or the reason of a failure.

**The view is a text**, which is not JSON at every keystroke. While it is not, the draft keeps
the last view which was, the rest of the content is still saved, and the text is a problem of its
own on the *View* tab (`VIEW_NOT_JSON`, which only exists in the browser). Leaving the page at
that moment loses the text which was not JSON.

## Problems

The problems of `widgetDefinitionValidation` are put against the area their `location` belongs to
(`problemsByArea`): `/query…`, `/variables…` and `/view…` on their tab — a count on the label and
the list above the editor — and anything else, the name in practice, under the header. A problem
of the query which has a `line` is also an annotation in the gutter of the editor, and so is every
problem of the view, at the line of its location (see [the View tab](#the-view-tab)). The *Blocks*
tab has no count of its own: the problems of the view are on the *View* tab.

## Publication

"Publish" is disabled while there is a problem. Otherwise it saves what is waiting, then calls
`publishWidgetDefinition`: the server runs the same checks, and its refusal is shown — its
`problems` on their tabs, or its message (a name already taken) in the header.

**The scope** of the header is the scope the definition has once published. A draft has no scope
of its own on the server, and sharing is a mutation of its own: the choice is not saved with the
draft, and "Shared" calls `shareWidgetDefinition` right after the publication (`scopeChoice`):

| Draft of                      | Choice                                                         |
|-------------------------------|----------------------------------------------------------------|
| A new definition              | Private; "Shared" for who holds `DashboardSharing`             |
| A private published definition| Private; "Shared" when its `authorizations.share` is true      |
| A shared published definition | Shared, and not editable: unsharing does not exist             |

A definition which was published but could not be shared — its name is taken by another shared
one — says so, and stays private.

Once published, the page goes to the widget library, or back to the dashboard it came from.

## Preview

The preview runs the **content as it was last saved**, not as it is at each keystroke. It goes
through `useWidgetDefinitionResult`, the hook a dashboard cell uses: the values are checked
against the variables, the document is checked to be a single query (`checkQueryDocument`) and
only then does the query run, **as the current user**; the result goes to `ViewRenderer`. The
mutation an author writes in the editor never runs.

Each variable which has a name gets an input for a **sample value** (`WidgetVariableInput`),
starting from its default (`sampleValues`). The sample values are not saved. "Raw result" shows
the JSON the view is bound to.

## Preview expanded

`WidgetDesignerLayout` has an *Expand* / *Collapse* toggle above the preview (`aria-pressed`;
Escape collapses). Expanded, the preview takes the whole width under the header; the assistant
and the editor are hidden with `display: none`, **not unmounted**, so that they keep their state
— the conversation, the tab, the selection of the outline. The state is **never remembered**,
neither in the browser nor in the preferences: the designer always opens collapsed.

## The conversation with the assistant

`components/dashboards/designer/assistant/`: `WidgetDesignerAssistant` (the area),
`DesignerAssistantService` (its calls) and `designerConversation` (what it shows out of the steps,
pure). [The AI assistant engine](../backend/ai-engine.md) says what the server does.

- **Shown only when the user may use the assistant**: the global `assistant/use` authorization
  (`UserContext`), which is the same answer as `aiAssistant.available` — enabled, licensed,
  `AssistantUse` granted. `WidgetDesigner` renders no conversation otherwise.
- **One session per draft**: `widget-designer`, context `widget-definition-draft` and the ID of the
  draft. Opening the page loads `aiAssistantSessions(context)` with the steps, and starts nothing:
  the **first message** starts the session (#2265), `startAIAssistantSession` then
  `sendAIAssistantMessage` — the start gives the session back when there is one. A refused start
  keeps the message in the input.
- **Expired**: `aiAssistantExpiredSession(context)`, read with the sessions, is true when the
  retention deleted a session about the draft which had a turn, and nothing started since — the
  server records it (`AI_ASSISTANT_EXPIRED_SESSIONS`). The page then says so, until the next
  message starts a new session from the draft as it is. A session gone while it is polled says so
  the same way, without asking the server, and the next message starts a new one.
- **Polling, no streaming**: while the session is `RUNNING`, `aiAssistantSession(id) { steps(since) }`
  every second, with the daily budget; each step is shown as soon as it is stored.
- **What is shown** (`conversationItems`): the messages, the texts of the replies, each tool call
  with a summary (`toolSummary`) — running until its result is stored, its error when it failed —
  the failure of a turn (`ERROR`) and a cap reached (`CAP_REACHED`, the text the server words).
- **A proposal** is read from the `arguments` of the `widget_propose_definition` call, paired by
  the ID of the call with its result: offered as a card with a preview (`WidgetDesignerPreview`,
  under its own `idPrefix`) once the result says `valid: true`; an invalid one is a line saying how
  many problems went back to the model. **Accepting** replaces the query, the variables and the
  view of the content — the name and the description stay the user's — which the automatic save
  then saves. Only the latest valid proposal runs its preview at once.
- **Before each message**, `draftSaver.flush()`: the assistant reads the draft from the server at
  each call to the model, and must read what is on the screen.
- **The model** is chosen only when several are configured, and only before the first message: it
  is kept on the page, and given to the start of the session. Only a session whose first message was
  refused is deleted when the model changes. Then the model is shown.
- **A new conversation** (#2264): `deleteAIAssistantSession`, the next message starting the new
  session with the model of the previous one - no mutation of its own; the end event says
  `DELETED`. Offered in
  the alert of the `TURNS_PER_SESSION` cap (the last one only), which puts the refused message
  (`refusedByTurnsCap`) back in an empty input, and in the header of the area at any time once
  there is a turn and none is running, behind a `Popconfirm`. When `turnsLeft(session.turns,
  aiAssistant.maxTurnsPerSession)` is 5 or fewer, the area says so above the input.
- **The budget** of the day is in the title of the area, refreshed at each poll.
- **The notice** that the data goes to the configured provider is shown before the first message,
  once per draft: a `CloseableAlert` whose ID holds the draft.
- **No call breaks the page**: a refusal or an unreachable server is an alert in the area.

**UI tests**: the test stack runs the assistant on the `mock` provider (#2255, see
[the engine](../backend/ai-engine.md#testing)). `widgetDesignerAssistantMockProvider.spec.js` goes
through it, from a first message to an accepted proposal and a published definition, and checks
that a user without the role gets the manual editor only. `widgetDesignerAssistant.spec.js` scripts
the assistant in the browser instead (`designerAssistant.js`, which answers the assistant
operations by name — the drafts and their publication go to Yontrack), for the states a shared
instance does not reach on demand: a session gone with the retention, a provider failing, a budget
nearly used up.

## From a dashboard and back

"Add a widget" on a dashboard in edition has "Create a new widget..." (`WidgetSelectionDialog`),
which opens the designer with `?dashboard={uuid}`. The dashboard page is left: its changes which
are not saved yet are lost, and the confirmation says so.

Once the definition is published, the designer goes to
`/?dashboard={uuid}&addWidgetDefinition={id}` (`dashboardWithNewWidgetDefinitionUri`).
`usePlaceNewWidgetDefinition` then starts the edition of the dashboard with the configurable
widget of the definition under its other widgets (`placedDefinitionWidget`,
`startEditionWithWidget`), and takes the definition off the address. Saving the dashboard is left
to the user — a private definition on a shared dashboard is refused there, as for any other.
