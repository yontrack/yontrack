# The configurable widget

The *configurable widget* is the one widget type which displays a *widget definition* on a
dashboard: it runs the query of the definition with the values of its cell, and gives the result
to the view of the definition. `CONTEXT.md` (section *Dashboards*) defines the terms, and
[Widget blocks and views](widget-blocks.md) is the contract of the view.

## The widget and its configuration

| What            | Value                                                                       |
|-----------------|-----------------------------------------------------------------------------|
| Key             | `home/Configurable` — `ConfigurableWidget.KEY`, `CONFIGURABLE_WIDGET_KEY`   |
| Backend         | `ConfigurableWidget`, `ConfigurableWidgetConfig` (`ontrack-model/.../dashboards/widgets/`) |
| Display         | `ontrack-web-core/components/widgets/home/ConfigurableWidget.js`            |
| Form            | `ontrack-web-core/components/widgets/home/ConfigurableWidgetForm.js`        |
| What they share | `ontrack-web-core/components/dashboards/configurable/`                      |

The configuration of a cell:

```json
{
  "definition": "5f0c…",
  "variables": {
    "pattern": "yon",
    "count": 5,
    "active": false,
    "period": null,
    "target": {"project": "yontrack", "branch": "main"},
    "level": {"project": "yontrack", "branch": "main", "name": "GOLD"}
  }
}
```

- `definition` is the **ID** of a published definition, which is stable across its
  republications. Never its name — except in the YAML form of a dashboard, which names the
  definition because an ID belongs to one instance
  ([Export and import](#export-and-import)).
- `variables` holds **one entry per variable** of the definition, under the `name` of the
  variable — never under the GraphQL variable an entity targets. A variable without a value is
  `null`, and is still there: a missing entry means that the variable was added to the definition
  since.
- A text, a number, a boolean and a choice are stored as they are. The value of an entity is an
  object of **names**, never IDs: `{project}`, `{project, branch}`, and `{project, branch, name}`
  for a promotion level or a validation stamp (`WidgetDefinitionVariable`).
- `WidgetInstance.widgetDefinitionId` and `Dashboard.widgetDefinitionIds` read the definitions a
  dashboard uses: this is the way to find the dashboards using a definition, from
  `DashboardStorageService`.

## Adding it to a dashboard

The widget is never offered as such. `WidgetSelectionDialog` lists the built-in widgets and, with
`widgetDefinitions(state: PUBLISHED)`, each published definition the user can see — their own and
the shared ones — as one widget (`selectableWidgets`, `definitionAsWidget`): the configurable
widget, configured with the definition and the defaults of its variables. The list is loaded each
time the dialog opens.

## Saving a dashboard

`DashboardService.saveDashboard` refuses a configurable widget which does not refer to a
**published definition the current user can see** (`DashboardWidgetDefinitionRequiredException`,
`DashboardWidgetDefinitionNotAvailableException` — one message for a definition which does not
exist, is a draft or is private to somebody else). The values are not checked on the server: a
value which does not fit is a notice in the cell, never a refusal. The dashboard page shows the
refusal and stays in edition.

## Dashboards and definitions stay consistent

Three rules, all enforced on the server (`DashboardWidgetDefinitionConsistencyIT`):

1. **A shared dashboard uses only shared definitions.**
   - `saveDashboard` with the `SHARED` scope refuses the private definitions, by name:
     `DashboardPrivateWidgetDefinitionsException` — *A shared dashboard uses only shared widget
     definitions. These ones are private: A, B.* Naming them reveals nothing: a private
     definition on a dashboard is always one of the current user.
   - `shareDashboard` refuses the same way, unless its input carries
     `shareWidgetDefinitions: true`: the private definitions the dashboard uses are then shared
     with it, in one transaction — all of it or nothing. It needs `DashboardSharing`, which
     sharing the dashboard already requires.
   - `Dashboard.privateWidgetDefinitions` (`DashboardService.getPrivateWidgetDefinitions`) lists
     what would be shared. The dashboard page shows them in the confirmation of "Share current
     dashboard" (`ShareDashboardConfirmation`), and sends `shareWidgetDefinitions` when there is
     at least one.
   - `applyDashboards` creates shared dashboards: the definitions a dashboard embeds are imported
     as shared ones, and it refuses in the same way a private definition of the caller which a
     widget names without the file embedding it ([Export and import](#export-and-import)).
2. **A definition in use cannot be deleted**, by anybody — the owner and whoever holds
   `DashboardGlobal` alike. "In use" is one configurable widget of one stored dashboard at least,
   whatever its scope and whoever owns it (`DashboardStorageService.countDashboardsUsingWidgetDefinition`).
   The refusal is a `WidgetDefinitionInUseException`, a user error of the `deleteWidgetDefinition`
   payload: *The widget definition "Name" cannot be deleted: it is used by 3 dashboards.* It gives
   the **number** of dashboards and never their names: most of them may be private to other users.
   The permission is checked first: who may not delete the definition is not told whether it is
   used. A draft is never in use, and the draft opened on a definition in use is deleted freely.
3. **Unsharing does not exist**, for a definition as for a dashboard: no mutation makes a shared
   definition private, and `saveDashboard` refuses to save a shared dashboard as a private one
   (`DashboardCannotUnshareException`). The confirmation of a sharing says so.

## Export and import

A dashboard moves between instances as **one YAML file, its definitions included**
(`DashboardWidgetDefinitionYamlIT`). There is no CasC context for the definitions, and no file
format for a definition on its own.

```yaml
- name: "Delivery"
  widgetDefinitions:
  - name: "Projects like"
    description: "Projects whose name matches a pattern"
    query: |
      query($pattern: String) {
        projects(pattern: $pattern) { name }
      }
    variables:
    - name: "pattern"
      label: "Pattern"
      type: "STRING"
      required: true
    view:
      version: 1
      blocks: []
  widgets:
  - key: "home/Configurable"
    layout: {x: 0, y: 0, w: 12, h: 20}
    config:
      definition: "Projects like"
      variables:
        pattern: "yon"
```

- `DashboardDefinition.widgetDefinitions` holds a `DashboardDefinitionWidgetDefinition` per
  definition: name, description, query, variables and view — the `WidgetDefinitionContent`, and
  nothing which belongs to one instance (ID, owner, scope, state).
- In this form, and in this form only, `config.definition` is the **name** of the definition.
  `DashboardServiceImpl` turns the ID into the name on the way out and the name into the ID on
  the way in; what is stored never changes.
- **Export** (`dashboardAsYaml`, `Dashboard.asYaml`): the published definitions the dashboard
  uses, sorted by name; absent when it uses none. A draft is never exported: a dashboard only
  ever refers to a published definition, and the draft opened on it is a separate one.
- **Import** (`applyDashboards`): each embedded definition goes through
  `WidgetDefinitionService.importSharedDefinition`, which makes it a **shared, published**
  definition found by its name:
    1. the shared definition having this name is updated, whoever owns it — it keeps its ID and
       its owner, and the draft opened on it is not touched;
    2. otherwise the private definition of the caller having this name is shared and updated;
    3. otherwise a definition is created, owned by the caller, with an ID derived from its name
       (`WidgetDefinition.importedId`, as `upsertSharedDashboard` does for a dashboard) — or a
       random one when a definition renamed since holds that ID.
- An imported definition goes through `WidgetDefinitionValidationService` the way a publication
  does. A problem refuses the import with a `DashboardWidgetDefinitionInvalidException`: *The
  widget definition "Name" cannot be imported, it has 2 problem(s): [/query] … [/view/blocks/0]
  …*, a user error of the `applyDashboards` payload.
- A widget may name a definition the file does not embed: a published one the caller sees, found
  with `WidgetDefinitionService.findPublishedDefinitionByName` (the shared one first). A name
  which resolves to nothing is a refusal — `DashboardWidgetDefinitionNameNotFoundException`; no
  definition at all, `DashboardWidgetDefinitionRequiredException`; twice the same name for one
  dashboard, `DashboardWidgetDefinitionDuplicateException`. So a dashboard is never imported with
  a widget pointing at nothing.
- `applyDashboards` is one transaction: a refusal leaves every dashboard and every definition of
  the file as they were.
- The values of the variables are copied as they are. An entity is stored by names, so it survives
  the move; a name which does not exist on the target instance is not an import error, it is what
  the cell shows once displayed.
- `WidgetDefinitionVariable` and its targets are written without their `null` fields, in the YAML
  as in the store.

## Display

1. The definition is loaded as the viewer — `useWidgetDefinition`, over `widgetDefinition(id)`.
   No definition, or one which is not published: the notice `widget-definition-unavailable`.
2. The values are checked against the variables (`checkVariableValues`): a variable added or
   removed, a value of another type, a required variable without a value. Any of them: the notice
   `widget-configuration-notice`, which lists them, and nothing runs.
3. The document is checked (`checkQueryDocument`): exactly one operation, and a query. Anything
   else: the notice `widget-query-refused`, and nothing runs.
4. The query runs **in the browser, as the viewer**, through `useQuery`, with the values as
   GraphQL variables (`graphQLVariables`): a value under the name of its variable, and each part
   of an entity under the name the `targets` of its variable give.
5. The result goes to `ViewRenderer`. A GraphQL error is the notice `widget-query-error`.

The title of the cell is the name of the definition.

Steps 2 to 4 are `useWidgetDefinitionResult`, which the preview of
[the widget designer](widget-designer.md) uses as well: there is one place where the query of a
definition is sent.

### Only a query ever runs

Publishing a definition refuses anything but a single query, on the server
(`WidgetDefinitionQueryValidation`). The display checks it **again, in the browser**, because that
is where the query is sent from: it goes to the same `/graphql` endpoint as every other request of
the UI, with the rights of the viewer, and the server cannot tell the query of a widget from a
mutation the UI legitimately sends. The check therefore sits at the only place which knows that
the document comes from a definition, and does not depend on how the definition was stored.
`GraphQLLimitsInstrumentation` applies to the request as to any other.

## Form

One input per variable, by type (`WidgetVariableInput`): a text, a number, a switch, a select for
a choice, and the selectors of the rest of the UI for a project, a branch, a promotion level and a
validation stamp. A required variable is enforced, and an entity must be completely selected
(`validateVariableValue`). What is stored is computed by `storedValue`: the value of a variable
which was removed from the definition is dropped when the form is saved.
