# The widget library page

The *widget library* is the page listing the *widget definitions* the current user can see, and
their own drafts. `CONTEXT.md` (section *Dashboards*) defines the terms, and
[The configurable widget](configurable-widget.md) says how a definition gets onto a dashboard.

| What            | Value                                                                          |
|-----------------|--------------------------------------------------------------------------------|
| Route           | `/core/dashboards/widget-library` — `widgetLibraryUri()` in `Links.js`           |
| Page            | `ontrack-web-core/pages/core/dashboards/widget-library.js`                       |
| Components      | `ontrack-web-core/components/dashboards/library/`                                |
| Menu entry      | "Widget library", group *User information* — `CoreUserMenuItemExtension`         |
| Who             | The holders of `DashboardEdition`                                                |
| Mobile          | Not offered: `mobileRoutes.js` names it for the interstitial                     |
| UI test         | `ontrack-web-tests/tests/core/dashboards/widgetLibrary.spec.js`, page object `widgetLibrary.js` |

## Who sees it

The menu entry is contributed on the server, only to who holds `DashboardEdition`
(`CoreUserMenuItemExtensionTest`). The page reached by its address checks
`user.authorizations.dashboard.edit` and shows a notice instead of the lists
(`WidgetLibraryView`). Neither is the security: `WidgetDefinitionService` checks every action.

## What it shows

One query, `widgetDefinitions` without any filter (`useWidgetLibrary`), returns the shared
definitions, the private ones of the user and their drafts. `widgetLibraryModel` splits them:

- **Widget definitions** (`publishedDefinitions`) — name, description, scope and owner. A
  definition the user has a draft on (`WidgetDefinition.draft`) carries a "Draft in progress" tag.
- **My drafts** (`libraryDrafts`) — each with its `origin`: `{kind: 'new'}`, or
  `{kind: 'edit', definition}` for a draft opened on a published definition (`draftOf`), which
  `draftOrigin` words as *New definition* or *Changes to "Name"*.

The owner is `WidgetDefinition.owner { id fullName }` (`WidgetDefinitionOwner`): what names the
account and nothing else, readable by whoever sees the definition, and `null` when the account
does not exist any longer. It is deliberately not the `Account` type, which holds what only an
account manager reads.

## Actions

`WidgetDefinitionActions` shows, for one row, what its `authorizations` give:

| Action | Shown when              | What it does                                                             |
|--------|-------------------------|--------------------------------------------------------------------------|
| Edit   | `authorizations.edit`   | Opens the designer page on the definition or the draft                   |
| Share  | `authorizations.share`  | Confirmation (`ShareWidgetDefinitionConfirmation`: sharing cannot be undone), then `shareWidgetDefinition` |
| Delete | `authorizations.delete` | Confirmation (`deleteConfirmationText`), then `deleteWidgetDefinition`   |

A refusal is shown **as the server words it**, in an error dialog, whichever way it comes
(`refusalOf` in `WidgetLibraryService`): a user error of the payload — a definition in use,
*The widget definition "Name" cannot be deleted: it is used by 3 dashboards.*, or a name already
taken when sharing — or a GraphQL error, for a forbidden action. The list is reloaded after a
success.

### "New" and "Edit" open the designer

Both are links to [the widget designer page](widget-designer.md), which does the rest:

- **New** — the "New widget definition" command of the page (`WidgetLibraryView`), shown to who
  holds `DashboardEdition`. It opens the designer on nothing, which creates a draft.
- **Edit** — a link of `WidgetDefinitionActions`, shown on `authorizations.edit`, to the designer
  on the row: a draft, or a published definition whose draft the designer opens — the one the
  user already has, or a new one. The library calls no mutation for it.
- **Somebody else has a draft on the definition.** There is one draft per definition, and a draft
  is seen by its author only: the library cannot tell beforehand, and `authorizations.edit` is
  still true. The designer page shows the refusal of `openWidgetDefinitionDraft`
  (`WidgetDefinitionDraftAlreadyOpenException`) as the server words it.
