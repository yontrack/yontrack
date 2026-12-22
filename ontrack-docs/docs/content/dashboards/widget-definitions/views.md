# Views and blocks

The **view** of a [widget definition](index.md) says how the result of its query is displayed. It
is an ordered list of **blocks** - a stat, a table, a chart, a text... - built in the _Blocks_ tab of
the [designer](index.md#the-widget-designer), or written as JSON in its _View_ tab.

A view is data: you choose blocks and set their options. It is never a template and never code.

```json
{
  "version": 1,
  "blocks": [
    {
      "type": "Stat",
      "options": {
        "title": "Projects",
        "value": {"$path": "/projects", "transforms": [{"type": "count"}]}
      }
    }
  ]
}
```

| Field | Required | Description |
|-------|----------|-------------|
| `version` | Yes | Always `1`. |
| `padding` | No | `true` or `false`: is there some space between the blocks and the edges of the widget? `true` when omitted. |
| `datasets` | No | Named [datasets](#datasets), computed once and read by the blocks. |
| `blocks` | Yes | The blocks, displayed one under the other in their order. May be empty. |

Nothing else is accepted at this level.

### Padding

A view is padded by default, which suits a stat, a text or a chart. A view made of a single
[`Table`](#table) reads better without it, the table going from one edge of the widget to the
other as the tables of the built-in widgets do:

```json
{
  "version": 1,
  "padding": false,
  "blocks": [
    {
      "type": "Table",
      "options": {
        "rows": {"$path": "/projects"},
        "columns": [
          {"title": "Project", "cell": {"type": "Text", "options": {"content": {"$item": "/name"}}}}
        ]
      }
    }
  ]
}
```

The padding is all or nothing, and belongs to the view: it has no size, and it is the same wherever
the widget is placed. The preview of the designer shows it as a dashboard does.

## A block

```json
{
  "type": "Stat",
  "options": {"title": "Branches", "value": 12},
  "repeat": {"$path": "/projects"}
}
```

| Field | Required | Description |
|-------|----------|-------------|
| `type` | Yes | Key of the block: one of the [blocks](#block-reference) below. Keys are case-sensitive and written in PascalCase: `Stat`, `ChartBar`, `EntityLink`. |
| `options` | When the block has a required option | The options of the block. Only the options the block declares are accepted. |
| `repeat` | No | A binding to an array: the block is displayed once per item. See [Repeating a block](#repeating-a-block). |

Some blocks hold other blocks - the cells of a table, the lines of a list. They say so in their
options, and there is no other nesting.

## Options: a literal or a binding

The value of an option is one of two things, never a mix:

* a **literal** - a JSON text, number or boolean, used as it is written: `"title": "Projects"`;
* a **binding** - a JSON object which says where to read the value in the result of the query:
  `"value": {"$path": "/projects/0/name"}`.

There is no expression language and no interpolation: a text is displayed exactly as it is written,
whatever it contains. To put a literal and a value side by side, use the
[`Text`](#text) block, whose content can be a list of both.

Some options only accept one of the two: an array is always a binding, and the field of a chart is
always a [pointer](#pointers) written as it is. The reference of each block says which.

## Bindings

```json
{"$path": "/projects/0/name"}
```

```json
{"$item": "/name"}
```

```json
{"$data": "/summary/rate"}
```

```json
{"$var": "branch"}
```

```json
{"$path": "/projects", "transforms": [{"type": "count"}], "format": {"type": "number"}}
```

| Field | Description |
|-------|-------------|
| `$path` | Pointer into the **result of the query**: what the _Raw result_ of the designer shows. |
| `$item` | Pointer into the **current item**: the row of a table, the line of a list, the item of a repeat. |
| `$data` | Pointer into the [datasets](#datasets) of the view, starting with the name of a dataset. |
| `$var` | Name of a **variable** of the definition: its value, as set on the dashboard. |
| `transforms` | Optional. An ordered list of [transforms](#transforms), applied to the array the pointer leads to. |
| `format` | Optional. One [formatter](#formatters), applied last. |

A binding has exactly one of `$path`, `$item`, `$data` and `$var`. The value is computed in this
order: the pointer, then the transforms in their order, then the format.

### Pointers

A pointer is a JSON Pointer: a sequence of `/name` steps from the top.

| Pointer | Leads to |
|---------|----------|
| `""` (empty) | The whole result, or the current item itself |
| `/projects` | The `projects` field |
| `/projects/0` | The first item of the `projects` array - items are addressed by their index, from 0 |
| `/projects/0/name` | The `name` of the first project |

In the rare case where a field name contains `/` or `~`, write `~1` for `/` and `~0` for `~`.

A pointer reads only what the result holds. A pointer leading nowhere, or to `null`, gives **no
value**: the block shows nothing for that option. It is not an error, since a query legitimately
returns `null`.

### The current item

Blocks which display an array - [`Table`](#table) and [`List`](#list) - display the blocks they
hold once per item, and each of these items is the **current item** of those blocks: in the cell of
a table, `{"$item": "/name"}` reads the `name` of the row.

* The current item is the one of the closest table, list or repeat. An outer item cannot be reached
  from an inner one; `$path` always reaches the whole result.
* `$item` used where there is no current item gives no value.

### Repeating a block

`repeat` displays any block once per item of an array, each item being the current item of the
block:

```json
{
  "type": "Stat",
  "repeat": {"$path": "/projects", "transforms": [{"type": "limit", "count": 3}]},
  "options": {
    "title": {"$item": "/name"},
    "value": {"$item": "/branches", "transforms": [{"type": "count"}]}
  }
}
```

A `repeat` which does not lead to an array displays nothing. A `repeat` may itself use `$item`, to
repeat over an array of the current item.

### Datasets

When several blocks need the same computed data, compute it once in a **dataset**, and read it with
`$data`:

```json
{
  "version": 1,
  "datasets": {
    "runs": {"$path": "/branches/0/validationRuns"},
    "failures": {"$data": "/runs", "transforms": [
      {"type": "filter", "by": "/lastStatus/statusID/id", "op": "ne", "value": "PASSED"}
    ]}
  },
  "blocks": [
    {"type": "Stat", "options": {"title": "Failures", "value": {"$data": "/failures", "transforms": [{"type": "count"}]}}},
    {"type": "Table", "options": {"rows": {"$data": "/failures", "transforms": [{"type": "limit", "count": 5}]}, "columns": [...]}}
  ]
}
```

* A dataset is written like a binding, and reads the result of the query (`$path`) or **a dataset
  above it** (`$data`) - never the current item, nor one declared below.
* `{"$data": "/failures"}` is the whole dataset, `{"$data": "/summary/rate"}` a field of it.
* The name of a dataset is made of letters, digits, `_` and `-`.

### Tones

`Stat` and `Text`, the columns of a `Table` and the lines of a `List` take a `tone`: one of
`success`, `warning`, `error`, `info` and `neutral`. A tone is shown by a colour of the theme and,
but for `neutral`, an icon, so that it never relies on the colour alone. There is no free colour.

A tone is a literal - `"tone": "info"` - or a binding, with a [`threshold`](#formatters) for a
number or a [`lookup`](#formatters) for a status:

```json
"tone": {"$data": "/summary/rate", "format": {"type": "threshold", "steps": [{"from": 90, "tone": "success"}, {"from": 70, "tone": "warning"}], "default": "error"}}
```

```json
"tone": {"$item": "/status", "format": {"type": "lookup", "values": {"FAILED": "error", "WARNING": "warning"}, "default": "neutral"}}
```

### Formatters

`format` turns a value into the text to display.

| `type` | Applies to | Options |
|--------|------------|---------|
| `date` | A text holding an ISO 8601 date or timestamp | `style`: `date`, `time`, `datetime` (default) or `relative` |
| `duration` | A number which is not negative | `unit` of that number: `milliseconds`, `seconds` (default), `minutes`, `hours` or `days` |
| `number` | A number | `decimals`: from 0 to 20 (default: as many as the number has); `unit`: a text displayed after the number |
| `lookup` | Anything | `values` (required): what each value becomes, by the value as a text; `default`: what a value without a match becomes |
| `threshold` | A number | `steps` (required): a list of `{"from": <number>, "tone": <tone>}`; `default`: the tone below every step |

```json
{"$path": "/build/creation/time", "format": {"type": "date", "style": "relative"}}
```

```json
{"$item": "/runInfo/runTime", "format": {"type": "duration"}}
```

```json
{"$item": "/ratio", "format": {"type": "number", "decimals": 1, "unit": "%"}}
```

What is displayed:

* `date` - in your time zone, as everywhere in the UI: `2026 Mar 09` (`date`), `14:05` (`time`),
  `2026 Mar 09, 14:05` (`datetime`), `3 hours ago` (`relative`).
* `duration` - the largest unit of the duration and, when it is not zero, the one under it:
  `2h 5m`, `1d`, `1m 5s`, `12s`; under one second, `450ms`.
* `number` - with the separators of the language of your browser, followed by the `unit` exactly as
  it is written, without any space added: `"unit": "%"` gives `87.3%` and `"unit": " builds"`
  gives `3 builds`.
* `lookup` - the value under the key equal to the value, else the `default`, else the value
  itself: a label (`{"PASSED": "Passed"}`) or a [tone](#tones).
* `threshold` - the tone of the step with the highest `from` the number reaches; below every step,
  or for anything but a number, the `default`.

A formatter given a value it does not apply to - a `date` on a number, for instance - displays that
value unchanged.

### Transforms

`transforms` is an ordered list. Each transform takes an array.

| `type` | Arguments | Result |
|--------|-----------|--------|
| `sort` | `by`: pointer in each item (default: the item itself); `order`: `asc` (default) or `desc` | The array, sorted: numbers first and as numbers, then anything else as text. Items without a value are last in both orders. |
| `limit` | `count` (required) | The first `count` items |
| `filter` | A [condition](#conditions): `by`, `op` (required) and `value` | The items matching it |
| `derive` | `name`, `op` and `of` (required) | Each item with a computed field added - see [Derive](#derive) |
| `flatten` | `by` (required): pointer to an array in each item | Those arrays, joined into one |
| `pluck` | `by` (required) | The value at `by` of each item |
| `distinct` | `by` (default: the item itself) | The first item for each value |
| `reverse` | - | The items in reverse order |
| `group-by` | `by` (required); `aggregate` | Groups, `{"key": ..., "items": [...]}`, in the order the values are met, with a field per [aggregation](#aggregations) |
| `bucket` | `by` (required): pointer to a timestamp; `unit` (required): `day`, `week` or `month`; `aggregate` | Groups by period, `{"key": "2026-12-07", "items": [...]}`, sorted by date, the empty periods included |
| `count` | `where` | A number: how many items |
| `sum` | `by` (default: the item itself); `where` | A number: the sum. An item without a number counts for 0. |
| `min`, `max`, `avg` | `by` (default: the item itself); `where` | A number: the lowest, the highest, the average. Items without a number are skipped. |
| `first`, `last` | - | The first, the last item |
| `aggregate` | `aggregate` (required) | One object with a field per [aggregation](#aggregations), as `{"total": 412, "passed": 360}` |

```json
{"$path": "/builds", "transforms": [
  {"type": "sort", "by": "/creation/time", "order": "desc"},
  {"type": "limit", "count": 5}
]}
```

* `count`, `sum`, `min`, `max` and `avg` give a number: nothing can follow them but a `format`.
  `first`, `last` and `aggregate` give one item or one object: only a `derive` can follow them. A
  view breaking this is refused at publication.
* After a `group-by` or a `bucket`, the items are the groups: the next pointers read `/key`,
  `/items` and the fields of the aggregations. Items without a value are grouped under the key
  `null`.
* A `bucket` is in your time zone, a week starting on Monday. Items without a timestamp are left
  out.
* A transform applied to anything but an array gives no value - but `derive`, which also applies to
  the object of a `first`, a `last` or an `aggregate`.

#### Conditions

A `filter`, and the `where` of an aggregation, is a condition on each item:
`{"by": "/status", "op": "eq", "value": "PASSED"}`.

| `op` | The value at `by`... |
|------|----------------------|
| `eq`, `ne` | is, or is not, the `value` |
| `lt`, `le`, `gt`, `ge` | is below, at most, above, at least the `value`: two numbers, or two texts - a timestamp compares as a text |
| `in` | is one of the `value`, a list |
| `contains` | is a text containing the `value` |
| `exists`, `missing` | is there, or not - without any `value` |

The `value` may be a variable of the definition: `{"$var": "status"}`. Several filters in a row
keep the items matching all of them; for "one of", use `in`.

#### Aggregations

An `aggregate` names some `count`, `sum`, `min`, `max` and `avg`, each one becoming a field:

```json
{"type": "group-by", "by": "/severity", "aggregate": {
  "open": {"type": "count"},
  "critical": {"type": "count", "where": {"by": "/critical", "op": "eq", "value": true}}
}}
```

An aggregation takes the arguments of the transform of the same name, and a `where` to count only
some items. `key` and `items` are not names of an aggregation.

#### Derive

`derive` adds a field computed from two operands - a pointer in the item, or a number:

```json
{"type": "derive", "name": "rate", "op": "percent", "of": ["/passed", "/total"]}
```

| `op` | Field |
|------|-------|
| `ratio` | a ÷ b |
| `percent` | a ÷ b × 100 |
| `difference` | a - b |
| `between` | the seconds from the timestamp a to the timestamp b, for the `duration` formatter |

It has no value when an operand has none, or when b is 0 for `ratio` and `percent`. A `derive` is
one operation, never a formula: one cannot hold another.

The list of transforms is fixed. **A computation the transforms cannot do belongs to the query**:
look for a field of the API which already returns the number.

## Block reference

This reference is written by hand, for the blocks Yontrack ships with. An extension may bring
blocks of its own, under a key starting with `extension/`. The exact list of the blocks of your
instance, with their options, is the `widget-view` [JSON schema](../../appendix/json-schemas.md),
which you can also use in your editor to validate a view.

| Key | Displays |
|-----|----------|
| [`Stat`](#stat) | One value shown large, with a title |
| [`Text`](#text) | Plain text |
| [`List`](#list) | One line per item of an array |
| [`Table`](#table) | One row per item of an array |
| [`EntityLink`](#entitylink) | A link to a project, a branch, a build, a promotion level or a validation stamp |
| [`PromotionBadge`](#promotionbadge) | A promotion level, linked to a promotion run |
| [`ValidationBadge`](#validationbadge) | The status of a validation run |
| [`ChartLine`](#chartline) | A line chart |
| [`ChartBar`](#chartbar) | A bar chart |
| [`ChartPie`](#chartpie) | A pie chart |

In the tables below, _text_, _number_ and _value_ options accept a literal or a binding.

### Stat

One value shown large - a count, a sum, a name, a date - with an optional title above it.

| Option | Required | Kind | Description |
|--------|----------|------|-------------|
| `value` | Yes | value | Value to show. Its format is the one of its binding. |
| `title` | No | text | Title above the value. |
| `unit` | No | text | Unit shown after the value. |
| `link` | No | text | Where the value leads when clicked: a page of Yontrack, as in `/project/12`, or an `http(s)` address. Anything else is not a link. |
| `tone` | No | [tone](#tones) | Tone of the value. |

```json
{
  "type": "Stat",
  "options": {
    "title": "Open findings",
    "value": {"$path": "/projects/0/findingsSummary/openCount"}
  }
}
```

### Text

Plain text. It is never read as HTML nor as markdown, and it keeps its line breaks.

| Option | Required | Kind | Description |
|--------|----------|------|-------------|
| `content` | Yes | value, or a list of values | Text to show. A list is put end to end, without any separator. |
| `tone` | No | [tone](#tones) | Tone of the text. |

```json
{
  "type": "Text",
  "options": {
    "content": [
      "Latest build: ",
      {"$path": "/branches/0/buildsPaginated/pageItems/0/name"},
      ", ",
      {"$path": "/branches/0/buildsPaginated/pageItems/0/creation/time", "format": {"type": "date", "style": "relative"}}
    ]
  }
}
```

### List

A list with one line per item of an array. Each line sets the current item for the blocks it shows.

| Option | Required | Kind | Description |
|--------|----------|------|-------------|
| `items` | Yes | array (a binding) | Items of the list. |
| `content` | Yes | list of blocks | Blocks shown in each line, one under the other. In them, `$item` reads the item of the line. |
| `tone` | No | [tone](#tones) | Tone of each line. A binding here is read in the line: `$item` reads its item. |

```json
{
  "type": "List",
  "options": {
    "items": {"$path": "/projects"},
    "content": [
      {"type": "EntityLink", "options": {"kind": "PROJECT", "entity": {"$item": ""}}}
    ]
  }
}
```

### Table

A table with one row per item of an array. Each row sets the current item for the blocks of its
cells.

A table too wide for its widget scrolls sideways. When it is the only block of the view, set
[`"padding": false`](#padding) on the view for the table to reach the edges of the widget.

| Option | Required | Kind | Description |
|--------|----------|------|-------------|
| `rows` | Yes | array (a binding) | Rows of the table. |
| `columns` | Yes | list of columns | Columns of the table, in their order. |
| `columns[].title` | Yes | text | Title of the column. A binding here is read outside the rows. |
| `columns[].cell` | Yes | one block | What a cell of the column shows. In it, `$item` reads the item of the row. |
| `columns[].tone` | No | [tone](#tones) | Tone of the cells of the column. A binding here is read in each row. |

```json
{
  "type": "Table",
  "options": {
    "rows": {"$path": "/projects"},
    "columns": [
      {
        "title": "Project",
        "cell": {"type": "EntityLink", "options": {"kind": "PROJECT", "entity": {"$item": ""}}}
      },
      {
        "title": "Branches",
        "cell": {"type": "Text", "options": {"content": {"$item": "/branches", "transforms": [{"type": "count"}]}}}
      }
    ]
  }
}
```

### EntityLink

A link to the page of a project, a branch, a build, a promotion level or a validation stamp, as
everywhere else in the UI.

| Option | Required | Kind | Description |
|--------|----------|------|-------------|
| `kind` | Yes | one of `PROJECT`, `BRANCH`, `BUILD`, `PROMOTION_LEVEL`, `VALIDATION_STAMP` | Kind of the entity. |
| `entity` | Yes | a binding, never a literal | The entity, as an **object** of the result of the query. |
| `text` | No | text | Text of the link, in place of the name of the entity. |

The query must select the `id` of the entity - **without it, nothing is shown** - and its `name`.
A branch or a build also shows its `displayName` when it is selected, and a promotion level or a
validation stamp its image when `image` is selected.

```graphql
{
  builds(project: "yontrack") {
    id
    name
    branch { id name }
  }
}
```

```json
{"type": "EntityLink", "options": {"kind": "BRANCH", "entity": {"$item": "/branch"}}}
```

### PromotionBadge

A promotion level, as its image and its name, the way the rest of the UI shows it, linked to the
page of a promotion run when one is given.

| Option | Required | Kind | The query selects | Without it |
|--------|----------|------|-------------------|------------|
| `promotionLevel` | Yes | a binding | `id name image` of the promotion level | No `id`: nothing is shown. No `image`: a generated icon, even for a level which has an image. |
| `promotionRun` | No | a binding | `id` of the promotion run | The badge is not a link. |

```graphql
{
  builds(project: "yontrack") {
    promotionRuns(lastPerLevel: true) {
      id
      promotionLevel { id name image }
    }
  }
}
```

```json
{
  "type": "PromotionBadge",
  "options": {
    "promotionLevel": {"$item": "/promotionRuns/0/promotionLevel"},
    "promotionRun": {"$item": "/promotionRuns/0"}
  }
}
```

The badge links to a **run**. To link to the promotion level itself, use an
[`EntityLink`](#entitylink).

### ValidationBadge

The status of a validation run: the image and the name of its validation stamp, and its status,
linked to the page of the validation run when one is given.

| Option | Required | Kind | The query selects | Without it |
|--------|----------|------|-------------------|------------|
| `validationStamp` | Yes | a binding | `id name image` of the validation stamp; `dataType { descriptor { id } }` may be added, for the icon of a stamp without an image | No `id`: nothing is shown. No `image`: an icon, even for a stamp which has an image. |
| `status` | No | a binding | `statusID { id name }` of a status of the run, usually its `lastStatus` | The badge reads _No run_. |
| `validationRun` | No | a binding | `id` of the validation run | The badge is not a link. |

```graphql
{
  builds(project: "yontrack") {
    validationRuns {
      id
      lastStatus { statusID { id name } }
      validationStamp { id name image }
    }
  }
}
```

```json
{
  "type": "Table",
  "options": {
    "rows": {"$path": "/builds/0/validationRuns"},
    "columns": [
      {
        "title": "Validation",
        "cell": {
          "type": "ValidationBadge",
          "options": {
            "validationStamp": {"$item": "/validationStamp"},
            "status": {"$item": "/lastStatus/statusID"},
            "validationRun": {"$item": ""}
          }
        }
      }
    ]
  }
}
```

### Charts

Three blocks draw a chart over the items of an array. They share the same rules:

* **A chart computes nothing.** It draws numbers which are already in its data: the transforms of
  the binding of `data` prepare them. To plot a count per category, group the items with an
  [aggregation](#aggregations) - `{"type": "group-by", "by": "/status", "aggregate": {"count":
  {"type": "count"}}}` - and plot the field `/count`; per day, use a `bucket`, as the
  [Validation trend](examples.md#validation-trend) example does.
* The fields of a chart - `category`, `field`, `name`, `value` - are [pointers](#pointers) read
  **in each item** of `data`, written as they are: `"/count"`, never a binding.
* Only a number is drawn, as it is, without any formatter. An item whose field leads to anything
  else has no value: a gap in a line, no bar, no slice.
* With nothing to draw - no item, or no number - an empty state is shown in place of the chart.
* `height` is in pixels, 240 by default. The width is the one of the widget.

Two things are worth knowing when plotting counts:

* a bar for a count of zero is an empty bar: the category is on the axis, with nothing above it;
* the value axis picks its own graduations, and shows fractional ones (0.5, 1.5...) when the
  numbers are small integers.

#### ChartLine

A line chart, for a value which changes along an ordered axis such as time: one point per item, and
one line per series.

| Option | Required | Kind | Description |
|--------|----------|------|-------------|
| `data` | Yes | array (a binding) | Points of the chart: one item per category, in the order of the axis. |
| `category` | Yes | pointer | Field of the category axis: in each item, the text shown on the axis, as in `/key`. |
| `series` | Yes, at least one | list of series | Series of the chart: one line each. |
| `series[].field` | Yes | pointer | Field of the series: in each item, a number, as in `/count`. |
| `series[].label` | Yes | text | Name of the series, in the legend and in the tooltip. |
| `height` | No | number | Height of the chart, in pixels: 240 by default. |

```json
{
  "type": "ChartLine",
  "options": {
    "data": {"$path": "/builds", "transforms": [{"type": "sort", "by": "/creation/time"}]},
    "category": "/name",
    "series": [
      {"field": "/runInfo/runTime", "label": "Duration (s)"}
    ]
  }
}
```

#### ChartBar

A bar chart, to compare a value between categories: one group of bars per item, and one bar per
series. Its options are the ones of [`ChartLine`](#chartline).

```json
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
```

#### ChartPie

A pie chart, for the parts of a whole: one slice per item. Best with a few slices.

| Option | Required | Kind | Description |
|--------|----------|------|-------------|
| `data` | Yes | array (a binding) | Slices of the pie: one item per slice. |
| `name` | Yes | pointer | Field of the name of a slice: in each item, a text, as in `/key`. |
| `value` | Yes | pointer | Field of the value of a slice: in each item, a number, as in `/count`. An item without a number above zero has no slice. |
| `height` | No | number | Height of the chart, in pixels: 240 by default. |

```json
{
  "type": "ChartPie",
  "options": {
    "data": {"$path": "/projects/0/findingsSummary/open"},
    "name": "/severity",
    "value": "/count"
  }
}
```

## What is checked at publication

The view of a definition is checked when the definition is published, and each time its draft is
saved in the designer:

* it follows the format above: a `version`, blocks, and for each block the options it declares,
  with the required ones;
* it uses only blocks the instance knows;
* its pointers are well-formed;
* nothing follows a `count`, a `sum`, a `min`, a `max` or an `avg`, and only a `derive` follows a
  `first`, a `last` or an `aggregate`;
* a `$data` names a dataset of the view - in a dataset, one declared above it;
* a `$var` names a variable of the definition.

What is **not** checked is whether the paths lead somewhere in the result of the query: this is
what the preview is for.

## A block stays empty

A view never fails: a binding which gives no value shows nothing. When a block is empty or missing:

1. Turn on _Raw result_ in the preview of the designer, and follow the path of the binding in it,
   step by step. A path starts at the top of the result - `/projects/0/name`, not `/name` - and an
   array needs an index, or a block which displays its items.
2. A value displayed as raw JSON means that the path stopped too early, on an object or an array.
3. `$item` only has a value inside a table, a list or a repeated block.
4. `EntityLink`, `PromotionBadge` and `ValidationBadge` show nothing when the query does not select
   the `id` of the entity.
5. A transform gives no value when it is applied to something which is not an array.
