# Dashboards

Dashboards are customisable home pages built from **widgets**. Each widget displays a specific view of your delivery data — project lists, branch promotion statuses, charts, dependency trees, and more.

## Scopes

Every dashboard has a scope that controls who can see it:

| Scope | Description |
|-------|-------------|
| **Built-in** | Shipped with Yontrack. Cannot be edited or deleted. |
| **Shared** | Visible to all users. Created and managed by users with the `DashboardSharing` permission. |
| **Private** | Visible only to the user who created it. |

## Selecting a dashboard

Use the **Dashboard** dropdown in the top bar to switch between available dashboards. The currently active dashboard is highlighted with a check mark.

## Creating and editing

From the **Dashboard** menu you can:

- **Create a new dashboard** — starts with a blank private dashboard in edit mode
- **Clone current dashboard** — duplicates the active dashboard as a new private copy
- **Edit current dashboard** — enter edit mode to add, move, resize, or remove widgets
- **Share current dashboard** — promote a private dashboard to shared (requires `DashboardSharing`), after a confirmation: sharing cannot be undone. The private [widget definitions](widget-definitions/index.md#sharing) the dashboard uses are shared with it
- **Delete current dashboard** — remove the active dashboard (built-in dashboards cannot be deleted)

In edit mode, every widget displays the name of its type beside its commands, since its title, which may be custom,
does not always tell what the widget is.

## Dashboards as Code

Shared dashboards can be defined and managed as YAML, enabling version-controlled, team-wide dashboard definitions. See [Dashboards as Code](dashboards-as-code.md).

## Widgets

See the [Widgets](widgets/index.md) section for documentation on individual widget types.

## Widget definitions

When no built-in widget shows what you need, you can write your own, without any code: a **widget definition** is a GraphQL query, the variables it declares and a view made of blocks - stats, tables, charts... Definitions are kept in a library, private or shared like dashboards, and placed on dashboards like any other widget. See [Widget definitions](widget-definitions/index.md).
