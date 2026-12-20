# Widget definitions

The [widgets](../widgets/index.md) Yontrack ships with cover the common questions. A **widget definition** is how
you add your own, without any code: you write a GraphQL query, declare the variables it takes and
describe how its result is displayed.

A widget definition is made of:

| Part | What it is |
|------|------------|
| **Name** and **description** | How the definition is listed in the library and in the list of widgets of a dashboard. The name is also the title of the widget. |
| **Query** | One GraphQL query against the Yontrack API. |
| **Variables** | What a dashboard sets for each widget using the definition: a project, a branch, a number of builds... |
| **View** | How the result of the query is displayed: an ordered list of **blocks** - a stat, a table, a chart, a text... See [Views and blocks](views.md). |

A definition is data. Nothing in it is executed but its query: there is no template, no script and
no expression language.

Three complete definitions are described in [Examples](examples.md).

!!! note

    The pages described here belong to the desktop UI. The [mobile UI](../../mobile/index.md) does
    not offer the widget library nor the widget designer.

## Private and shared, draft and published

A definition lives in the **widget library**, separately from the dashboards. Like a dashboard, it
has a scope:

| Scope | Who sees it |
|-------|-------------|
| **Private** | Its owner only. Nobody else - not even an administrator - sees the private definitions of another user. |
| **Shared** | Every user. Each of them can place it on their own dashboards. |

And it has a state:

| State | What it means |
|-------|---------------|
| **Draft** | Work in progress. A draft is seen by its author only, is saved without any check and **cannot be placed on a dashboard**. |
| **Published** | Checked by Yontrack, and available to the dashboards. |

Editing a published definition never changes it directly: a draft is opened beside it, and the
published definition stays as it is - on every dashboard using it - until that draft is published
over it. There is **one draft per definition at a time**: while somebody has a draft on a shared
definition, another user opening it for edition is refused with
`Another user is already editing the widget definition <id>.`

The name of a published definition is unique among the published definitions you can see: your own
private ones and the shared ones. Publishing or sharing under a name which is taken is refused with
`Widget definition with the same name already exists: <name>`.

### Permissions

| Action | Who |
|--------|-----|
| Opening the library; creating, editing, publishing and deleting your own private definitions and your drafts | The `DashboardEdition` global function |
| Sharing one of your definitions; editing a shared definition, whoever owns it; [importing](#export-and-import) definitions | The `DashboardSharing` global function |
| Deleting a shared definition owned by somebody else | The `DashboardGlobal` global function, which administrators hold |

## The widget library

The library is in the user menu, under _User information_ > _Widget library_, at
`/core/dashboards/widget-library`. The entry is only there for the users who can edit dashboards.

It shows two lists:

* **Widget definitions** - the published definitions you can see, yours and the shared ones, with
  their description, their scope and their owner. A definition you have a draft on carries a
  _Draft in progress_ tag.
* **My drafts** - your drafts, each saying where it comes from: _New definition_, or
  _Changes to "Name"_ for a draft opened on a published definition.

The commands of a row depend on what you are allowed to do with it:

| Command | What it does |
|---------|--------------|
| **Edit** | Opens the [designer](#the-widget-designer) on the draft, or on the draft of the published definition: the one you already have, or a new one. |
| **Share** | Shares a private published definition of yours, after a confirmation. See [Sharing](#sharing). |
| **Delete** | Deletes the definition or the draft, after a confirmation. See [Deleting](#deleting). |

_New widget definition_, at the top of the page, opens the designer on a new draft.

## The widget designer

The designer, at `/core/dashboards/widget-designer`, is where a definition is written. It always
works on a draft. It has a header - name, description, scope and the _Publish_ button - and two
areas side by side:

* the **editor**, with three tabs: _Query_, _Variables_ and _View_;
* the **preview**, which shows the widget as it will appear on a dashboard.

A new definition does not start empty: its query lists the projects and its view counts them, so
that the preview displays something at once and shows what each part does.

!!! note

    When the AI assistant is enabled on your instance and you are allowed to use it, the designer
    has a third area, a conversation in which you describe the widget you want and get a proposal
    for the query, the variables and the view. See [Using the assistant](../../ai-assistant/using.md),
    and [AI assistant](../../ai-assistant/index.md) for what it sends to its provider. Everything on
    this page works without it.

### Saving is automatic

There is no _Save_ button. Shortly after you stop typing, the draft is saved and checked, and the
header tells where it is: _Changes not saved yet_, _Saving the draft…_ or _Draft saved_. You can
leave the page and come back to your draft later from the library.

The view is edited as JSON text. **While that text is not valid JSON, the view is not saved**: the
draft keeps the last view which was valid, the rest of the draft is still saved, and the _View_ tab
shows the problem. Leaving the page at that moment loses the text which was not valid.

### Problems

Each time the draft is saved, Yontrack checks it exactly as it would for a publication, and the
problems are shown where they belong: a count on the tab of the query, of the variables or of the
view, the list above the editor, and a mark in the margin of the query editor when the problem has
a line. A problem with the name is shown under the header.

### The preview

The preview runs the definition **as it was last saved**, not at each keystroke, and **as you**:
it shows what you are allowed to see.

* Each variable gets an input under _Sample values_, starting from its default value. Sample
  values are only for the preview: they are not saved with the definition.
* _Raw result_ shows the JSON returned by the query. This is what the paths of the
  [bindings](views.md#bindings) of the view are read in, so it is the place to look when a block
  stays empty.

Only a query is ever run by the preview: a mutation typed in the editor is refused, never executed.

### Publishing

_Publish_ is disabled while the draft has a problem. Publishing checks the draft once more on the
server and then:

* a new draft becomes a published definition;
* a draft opened on a published definition replaces its content. That definition keeps its
  identity, so **every dashboard using it shows the new version at once**. A widget whose values
  no longer fit the new variables says so: see [What the notices mean](#what-the-notices-mean).

The **scope** chosen in the header is applied at publication - a draft is always private to its
author:

| Draft of | Choice |
|----------|--------|
| A new definition | _Private_, or _Shared_ if you hold `DashboardSharing` |
| A private published definition | _Private_, or _Shared_ if you are allowed to share it |
| A shared published definition | _Shared_, which cannot be changed |

When _Shared_ is chosen, the definition is published and then shared. If its name is already the
one of another shared definition, it is published but stays private, and the designer says so.

Once the definition is published, the designer goes back to the library, or to the dashboard it
was opened from.

## Writing the query

The query is a GraphQL query against the Yontrack API, the one the UI itself uses. The query editor
of the designer has no completion: the simplest way to write a query is to try it first in
_GraphiQL_, in the user menu, which knows the schema of your instance, then to paste it.

### What is refused

When a definition is published - and each time its draft is checked - the query must:

* parse as GraphQL and be valid against the schema of the instance;
* hold **exactly one operation, and that operation must be a query**. A mutation or a subscription
  is always refused;
* stay within the [GraphQL query limits](../../security/graphql-limits.md) of the instance: its
  number of aliases, its directives, its depth and its complexity. They are checked even when the
  instance only warns about them, so that a published definition does not stop working the day
  they are enforced;
* have each of its variables fed by a variable of the definition, of a type which fits: see
  [Variables](#variables).

That a widget only ever runs a single query is checked a second time in the browser, right before
the query is sent, whatever way the definition was stored.

### The result depends on who is looking

The query of a widget runs **as the user looking at the dashboard**, with their rights, never as
the author of the definition. Two users looking at the same shared dashboard may therefore see
different results: each one sees the projects they are allowed to see, and nothing else. A shared
definition never gives access to anything.

## Variables

A variable is what makes one definition usable several times: the definition declares it, and each
widget using the definition gives it a value.

| Field | Description |
|-------|-------------|
| **Name** | Identifier of the variable. For any type but an entity, it is also the name of the variable of the query which receives the value: a variable named `count` feeds `$count`. |
| **Label** | What the person configuring the widget reads. |
| **Type** | See below. |
| **Required** | Whether a widget must give a value. |
| **Default value** | The value a widget starts with. Optional. |
| **Choices** | For a choice only: the values to choose from. |
| **Query variables** | For an entity only: the variables of the query which receive each part of its value. |

### Types

| Type | Value | Feeds a query variable of type |
|------|-------|--------------------------------|
| Text (`STRING`) | A text | `String` or `ID` |
| Number (`NUMBER`) | A number | `Int` or `Float` |
| Boolean (`BOOLEAN`) | `true` or `false` | `Boolean` |
| Choice (`CHOICE`) | One of the choices of the variable | `String` or `ID`, or an enumeration which has all the choices |
| Project (`PROJECT`) | A project | `String` or `ID`, for its name |
| Branch (`BRANCH`) | A branch | `String` or `ID`, for the name of its project and for its name |
| Promotion level (`PROMOTION_LEVEL`) | A promotion level | `String` or `ID`, for the name of its project, of its branch and its own |
| Validation stamp (`VALIDATION_STAMP`) | A validation stamp | `String` or `ID`, for the name of its project, of its branch and its own |

A variable never feeds a list.

### Entities are given by names

A project, a branch, a promotion level and a validation stamp are selected with the selectors of
the rest of the UI, and stored **by name, never by ID**. This is what lets a dashboard move to
another Yontrack instance.

Such a value has several parts, and the variable says which variable of the query receives each
one. A branch variable with `project` and `branch` as its query variables feeds this query:

```graphql
query BuildsOfABranch($project: String!, $branch: String!) {
  branches(project: $project, name: $branch) {
    name
  }
}
```

| Type | Parts |
|------|-------|
| Project | `project` |
| Branch | `project`, `branch` |
| Promotion level | `project`, `branch`, `name` |
| Validation stamp | `project`, `branch`, `name` |

When a type is chosen in the designer, the query variables are named after the parts: change them
when the query uses other names. A part without a query variable is not sent.

### What is checked

* Every variable of the query must be fed by a variable of the definition.
* A variable the query requires - `String!` without a default value - needs a variable of the
  definition which is required or which has a default value.
* Two variables of the definition cannot feed the same variable of the query.
* A variable of the definition the query does not use is not a problem.

## Using a definition on a dashboard

A published definition is added to a dashboard like any other widget:

1. Edit the [dashboard](../index.md) and select _Add a widget..._
2. The list holds the built-in widgets and, as one widget each, the published definitions you can
   see: yours and the shared ones.
3. The widget is added with the default values of its variables. Edit it to set them: its form has
   one input per variable.

A dashboard may use the same definition several times, with different values. The title of the
widget is the name of the definition.

### Creating a definition from a dashboard

In the list of widgets, _Create a new widget..._ opens the designer on a new draft. Once the
definition is published, you are brought back to the dashboard, in edition, with the new widget
under the others: save the dashboard to keep it.

!!! warning

    Opening the designer **leaves the dashboard page**: the changes to the dashboard which are not
    saved yet are lost. The confirmation says so - save the dashboard first.

### Saving the dashboard

A dashboard is not saved when one of its widgets refers to a definition which is not usable:

| Message | Meaning |
|---------|---------|
| `The widget definition <id> does not exist, is not published or cannot be seen.` | The widget refers to a draft, to a definition which was deleted, or to the private definition of somebody else. |
| `A shared dashboard uses only shared widget definitions. These ones are private: <names>.` | A private definition was placed on a shared dashboard. Share the definition first. |

The values of the variables are not checked when the dashboard is saved: a value which does not fit
is a notice in the widget, never a refusal.

### What the notices mean

A widget which cannot display its result says why, in its own cell. The rest of the dashboard is
never affected.

| Notice | Meaning | What to do |
|--------|---------|------------|
| _The definition of this widget no longer exists, or you cannot see it._ | The definition is not available to you. | Edit the dashboard and remove the widget. |
| _The definition of this widget could not be loaded._ | The request for the definition failed; the reason follows. | Usually temporary: reload the page. |
| _The configuration of this widget does not match its definition._ | The definition changed since the widget was configured. The notice lists what no longer fits: a variable which was added, a required variable without a value, a value of another type, a value for a variable which was removed. The query is not run. | Edit the dashboard and configure the widget again. |
| _The query of this widget was not run._ | The query of the definition is not a single query: for instance `Only a query can run in a widget: this one is a mutation.` | Fix the definition. |
| _The query of this widget failed._ | The API returned an error, which follows: a query the schema no longer accepts, a limit which is exceeded, something you are not allowed to read... | Depends on the error. Since the query runs as you, another user may not get it. |
| `Unknown block: <type>` | The view uses a block this instance does not have: the definition was imported from an instance with other extensions, or an extension was removed. The other blocks are displayed. | Edit the view of the definition. |
| `The block <type> cannot be displayed.` | One block failed. The other blocks are displayed. | Check the options of that block in the view. |
| `This view has the version <n>, which this version of Yontrack cannot display.` | The view was written for another version of Yontrack. | Edit the view of the definition. |

A widget which displays nothing at all, without any notice, usually has a binding whose path leads
nowhere - or a variable naming a project or a branch which does not exist, in which case the query
simply returns nothing. See [A block stays empty](views.md#a-block-stays-empty).

## Sharing

Sharing a published definition makes it visible to every user, who can then place it on their own
dashboards. It is done from the library, from the scope of the designer, or together with a
dashboard.

!!! warning

    **Sharing cannot be undone.** A shared definition cannot be made private again, exactly as a
    shared dashboard.

Dashboards and definitions are kept consistent:

* **A shared dashboard uses only shared definitions.** Otherwise, some of its viewers would get a
  widget they cannot see. Saving a shared dashboard with a private definition on it is refused:
  `A shared dashboard uses only shared widget definitions. These ones are private: <names>.`
* **Sharing a dashboard shares its definitions.** When you share a private dashboard which uses
  private definitions of yours, the confirmation lists them, and they are shared together with
  the dashboard - all of them or nothing.
* A shared definition can be edited by any user holding `DashboardSharing`, not only by its owner.

## Deleting

* Deleting a **draft** opened on a published definition leaves that definition as it is.
* Deleting a **published definition** also deletes the draft opened on it.
* **A definition in use cannot be deleted**, by anybody, an administrator included:
  `The widget definition "<name>" cannot be deleted: it is used by 3 dashboards.` Every dashboard
  counts, the private dashboards of other users included - which is why the message gives a number
  and never the names of the dashboards. Remove the widget from the dashboards you can see; for
  the others, their owners have to.

A private definition is deleted by its owner. A shared one is deleted by its owner, or by a user
holding `DashboardGlobal`.

## Export and import

There is no file format for a definition on its own: a definition moves from one Yontrack instance
to another **with a dashboard using it**. The YAML of a dashboard embeds the published definitions
it uses, and its widgets refer to them by name. See
[Dashboards as Code](../dashboards-as-code.md#widget-definitions) for the format and for what
happens when such a file is applied. In short:

* an export never contains a draft, nor any identifier belonging to the instance;
* an imported definition is always **shared and published**, and it is checked as a publication
  is: a file with a definition which has a problem is refused as a whole;
* a definition is matched by its **name**: importing a file updates the shared definition having
  that name.
