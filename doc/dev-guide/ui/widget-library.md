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
| Share  | `authorizations.share`  | Confirmation (`ShareWidgetDefinitionConfirmation`: sharing cannot be undone), then `shareWidgetDefinition` |
| Delete | `authorizations.delete` | Confirmation (`deleteConfirmationText`), then `deleteWidgetDefinition`   |

A refusal is shown **as the server words it**, in an error dialog, whichever way it comes
(`refusalOf` in `WidgetLibraryService`): a user error of the payload — a definition in use,
*The widget definition "Name" cannot be deleted: it is used by 3 dashboards.*, or a name already
taken when sharing — or a GraphQL error, for a forbidden action. The list is reloaded after a
success.

### "New" and "Edit" come with the designer

Both open the designer page (#2238) and are **absent until it exists**: without it, "New" would
create a draft nobody can fill, and "Edit" a draft nobody can publish. Where they go:

- **New** — a command of the page, in `WidgetLibraryView`, before the close command. It needs
  `DashboardEdition`, which the page already requires.
- **Edit** — a button of `WidgetDefinitionActions`, shown on `authorizations.edit`, which is
  already loaded. On a draft, it opens the designer on the draft. On a published definition, it
  calls `openWidgetDefinitionDraft` — which returns the draft the user already has, if any
  (`definition.draft.id` tells it without a call) — then opens the designer on that draft.
- **Somebody else has a draft on the definition.** There is one draft per definition, and a draft
  is seen by its author only: the library cannot tell beforehand, and `authorizations.edit` is
  still true. `openWidgetDefinitionDraft` then answers with a user error of its payload
  (`WidgetDefinitionDraftAlreadyOpenException`): show its message as it is, the way a refused
  deletion is shown.
