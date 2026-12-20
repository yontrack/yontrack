# Examples of widget definitions

Three complete [widget definitions](index.md), each with its query, its variables and its
[view](views.md). They are the ones of the Yontrack demo: on an instance seeded with the demo data,
they are shared definitions of the widget library, and they are placed on the shared dashboard
_Configurable widgets_.

To try one, open the [designer](index.md#the-widget-designer) on a new definition, paste the query
in the _Query_ tab and the view in the _View_ tab, and declare the variables in the _Variables_
tab.

| Example | Shows |
|---------|-------|
| [Latest promoted builds](#latest-promoted-builds) | A table, links to entities, a relative date, a promotion badge, a `sort` transform; a project, a text and a number variable |
| [Open findings by severity](#open-findings-by-severity) | A stat and a bar chart fed by counts the query returns |
| [Builds of a branch](#builds-of-a-branch) | A stat and a text made of several values; a branch variable feeding two variables of the query |

## Latest promoted builds

The last builds of a project promoted to a level, newest first, with their promotion.

**Variables**

| Name | Label | Type | Required | Default | Query variables |
|------|-------|------|----------|---------|-----------------|
| `project` | Project | Project | Yes | | project: `project` |
| `promotion` | Promoted at least to | Text | Yes | `GOLD` | |
| `count` | Number of builds | Number | Yes | `5` | |

The text and the number feed the variables of the query having their name, `$promotion` and
`$count`. The project is an entity: its name is sent to the variable its _Query variable for the
project_ names, `$project`.

**Query**

```graphql
query LatestPromotedBuilds($project: String!, $promotion: String!, $count: Int!) {
  builds(
    project: $project
    buildProjectFilter: {promotionName: $promotion, maximumCount: $count}
  ) {
    id
    name
    displayName
    creation {
      time
    }
    branch {
      id
      name
      displayName
    }
    promotionRuns(promotion: $promotion, lastPerLevel: true) {
      id
      promotionLevel {
        id
        name
        image
      }
    }
  }
}
```

**View**

```json
{
  "version": 1,
  "padding": false,
  "blocks": [
    {
      "type": "Table",
      "options": {
        "rows": {
          "$path": "/builds",
          "transforms": [{"type": "sort", "by": "/creation/time", "order": "desc"}]
        },
        "columns": [
          {
            "title": "Build",
            "cell": {"type": "EntityLink", "options": {"kind": "BUILD", "entity": {"$item": ""}}}
          },
          {
            "title": "Branch",
            "cell": {"type": "EntityLink", "options": {"kind": "BRANCH", "entity": {"$item": "/branch"}}}
          },
          {
            "title": "Created",
            "cell": {
              "type": "Text",
              "options": {"content": {"$item": "/creation/time", "format": {"type": "date", "style": "relative"}}}
            }
          },
          {
            "title": "Promotion",
            "cell": {
              "type": "PromotionBadge",
              "options": {
                "promotionLevel": {"$item": "/promotionRuns/0/promotionLevel"},
                "promotionRun": {"$item": "/promotionRuns/0"}
              }
            }
          }
        ]
      }
    }
  ]
}
```

What to notice:

* The view is a single `Table`, so it gives up its padding with `"padding": false`: the table
  reaches the edges of the widget, as the tables of the built-in widgets do. See
  [Views and blocks](views.md).
* The rows of the `Table` are the builds, sorted by the binding itself: newest first.
* In a cell, `$item` reads the build of the row. `{"$item": ""}` is the build itself, which the
  `EntityLink` of kind `BUILD` needs as an object, with its `id` and its `name`.
* The query selects `id name image` of the promotion level and the `id` of the promotion run: this
  is what the `PromotionBadge` needs to show the image of the level and to link to the run.

## Open findings by severity

The open security findings of a project, and how many of each severity.

**Variables**

| Name | Label | Type | Required | Default | Query variables |
|------|-------|------|----------|---------|-----------------|
| `project` | Project | Project | Yes | | project: `project` |

**Query**

```graphql
query OpenFindingsBySeverity($project: String!) {
  projects(name: $project) {
    id
    name
    findingsSummary {
      openCount
      open {
        severity
        count
      }
    }
  }
}
```

**View**

```json
{
  "version": 1,
  "blocks": [
    {
      "type": "Stat",
      "options": {
        "title": "Open findings",
        "value": {"$path": "/projects/0/findingsSummary/openCount"}
      }
    },
    {
      "type": "ChartBar",
      "options": {
        "data": {"$path": "/projects/0/findingsSummary/open"},
        "category": "/severity",
        "series": [
          {"field": "/count", "label": "Open findings"}
        ],
        "height": 220
      }
    }
  ]
}
```

What to notice:

* **The chart computes nothing.** The query already returns one item per severity with its `count`,
  and the chart only reads `/severity` for its axis and `/count` for its bars. A query returning
  the findings one by one could not be plotted this way: there is no transform counting the items
  of each group.
* `category` and `field` are pointers read in each item of `data`, written as they are: they are
  not bindings.
* `projects(name: ...)` returns a list, hence the `/projects/0` at the start of the paths.

## Builds of a branch

How many builds a branch has, and its latest one.

**Variables**

| Name | Label | Type | Required | Default | Query variables |
|------|-------|------|----------|---------|-----------------|
| `branch` | Branch | Branch | Yes | | project: `project`, branch: `branch` |

**Query**

```graphql
query BuildsOfABranch($project: String!, $branch: String!) {
  branches(project: $project, name: $branch) {
    id
    name
    buildsPaginated(size: 1) {
      pageInfo {
        totalSize
      }
      pageItems {
        id
        name
        creation {
          time
        }
      }
    }
  }
}
```

**View**

```json
{
  "version": 1,
  "blocks": [
    {
      "type": "Stat",
      "options": {
        "title": "Builds",
        "value": {"$path": "/branches/0/buildsPaginated/pageInfo/totalSize"}
      }
    },
    {
      "type": "Text",
      "options": {
        "content": [
          "Latest build: ",
          {"$path": "/branches/0/buildsPaginated/pageItems/0/name"},
          ", ",
          {
            "$path": "/branches/0/buildsPaginated/pageItems/0/creation/time",
            "format": {"type": "date", "style": "relative"}
          }
        ]
      }
    }
  ]
}
```

What to notice:

* **One variable of the definition feeds two variables of the query.** A branch is stored as the
  name of its project and its own name: the first goes to `$project` and the second to `$branch`.
  Whoever configures the widget selects one branch, with the usual selector.
* The count is not computed by the view: `pageInfo { totalSize }` is the number of builds of the
  branch, while the query only fetches the latest one (`size: 1`).
* The content of the `Text` is a list: two literals and two bindings, put end to end. The date is
  formatted by its binding.
