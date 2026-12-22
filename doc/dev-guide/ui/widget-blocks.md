# Widget blocks and views

A *widget definition* is a GraphQL query, the variables it declares and a **view**: how the result
of the query is displayed. A view is data — an ordered list of **blocks** — and never a template or
code. `CONTEXT.md` (section *Dashboards*) defines the terms.

This page is the contract of the view: the backend (which describes and validates it), the frontend
renderer (which displays it) and whatever writes one (a user in the designer, the assistant, an
import) all follow the shapes below. One JSON schema says the same thing to a machine:

| Where                 | What                                                                 |
|-----------------------|----------------------------------------------------------------------|
| GraphQL               | `widgetViewSchema` (the schema), `widgetBlocks` (the registered blocks) |
| Resources page        | `widget-view`, downloadable at `/rest/ref/schema/json/widget-view`   |
| Backend               | `ViewSchemaService.getViewSchema()`                                  |

The schema is **aggregated**: its fixed part (view, bindings, formatters, transforms) comes from
`ViewSchema`, and one definition per registered block is added to it. It therefore differs from one
instance to another, with the extensions that are installed.

## The view

```json
{
  "version": 1,
  "blocks": [
    {"type": "Stat", "options": {"title": "Projects", "value": 12}}
  ]
}
```

- `version` is `1` (`ViewSchema.VERSION`). Required.
- `padding` is a boolean: is there some padding around the blocks? Optional, `true` by default.
  `false` is for a view which must reach the edges of the widget — a single `Table`, to look like
  a built-in table widget: `{"version": 1, "padding": false, "blocks": [...]}`. It is all or
  nothing: no size, no side, and no override where the widget is placed (#2260).
- `datasets` is an object of named datasets, computed once before the blocks (#2286) — see
  [Datasets](#datasets). Optional.
- `blocks` is displayed in its order. Required, may be empty.
- Nothing else is accepted at this level.

`padding` and `datasets` were added without changing the `version`: they are optional, and a view
without them is displayed as before.

## A block

```json
{
  "type": "<key>",
  "options": { },
  "repeat": {"$path": "/projects"}
}
```

| Field     | Required                                   | Meaning                                                  |
|-----------|--------------------------------------------|----------------------------------------------------------|
| `type`    | yes                                        | Key of a registered block                                |
| `options` | when the block has a required option       | What the block declares, and nothing else                |
| `repeat`  | no                                         | A binding to an array: the block is displayed once per item |

A block that holds other blocks — the cells of a table, the items of a list — says so in its
options: an option is then one block, or a list of blocks, of the same shape as above. There is no
other nesting.

A view naming a `type` the instance does not know is **not valid against the schema**, and yet must
not break a dashboard: the renderer shows a placeholder in place of that block (the definition may
have been imported, or an extension removed).

## Options: a literal or a binding

The value of an option is one of two things, never a mix:

- a **literal** — a JSON string, number or boolean, used as it is;
- a **binding** — a JSON object which says where to read the value in the result of the query.

A literal is never an object, so the two cannot be confused. There is no expression language and
no interpolation: `"Hello {{name}}"` is the literal text `Hello {{name}}`.

The schema names the kinds of option a block can declare:

| Kind      | Literal accepted          | Binding accepted | Declared with (`blockOptions`) |
|-----------|---------------------------|------------------|--------------------------------|
| `text`    | string                    | yes              | `text(...)`                    |
| `number`  | number                    | yes              | `number(...)`                  |
| `boolean` | boolean                   | yes              | `boolean(...)`                 |
| `value`   | string, number or boolean | yes              | `value(...)`                   |
| `array`   | none                      | yes, only        | `array(...)`                   |
| `pointer` | a JSON Pointer            | no               | `pointer(...)`                 |
| choice    | one of fixed strings      | no               | `choice(...)`                  |
| `tone`    | one of the [tones](#tones) | yes             | `tone(...)`                    |
| `block`   | one block                 | —                | `block(...)`                   |
| `blocks`  | a list of blocks          | —                | `blocks(...)`                  |
| objects   | a list of objects, each with its own options | —  | `objects(...) { ... }`       |

A `pointer` option is a **field of the items** of an array option of the same block — the field of
the category axis of a chart, of the value of a series: a JSON Pointer the block reads in each item,
exactly as the `by` of a transform. It is never a binding: an `$item` binding is resolved once, in
the current item of the block, before the block gets its options.

## Bindings

```json
{"$path": "/projects/0/name"}
{"$item": "/name"}
{"$data": "/byDay/0/key"}
{"$var": "branch"}
{"$path": "/projects", "transforms": [{"type": "count"}], "format": {"type": "number"}}
```

| Field        | Meaning                                                                         |
|--------------|---------------------------------------------------------------------------------|
| `$path`      | JSON Pointer (RFC 6901) into the result of the query: the `data` of the GraphQL response |
| `$item`      | JSON Pointer into the **current item**                                          |
| `$data`      | JSON Pointer into the **datasets** of the view, its first token naming a dataset |
| `$var`       | Name of a **variable** of the definition: its value, as set where the widget is placed — the value the query gets. An entity is its object (`{"project": ..., "branch": ...}`) |
| `transforms` | Optional. Ordered list of transforms applied to the array the pointer leads to  |
| `format`     | Optional. One formatter, applied last                                           |

Rules:

- **Exactly one** of `$path`, `$item`, `$data` and `$var` — the **source** of the binding. No
  other field.
- A pointer is `""` (the whole result, or the item itself) or a sequence of `/token`, with `~0` for
  `~` and `~1` for `/`. Array items are addressed by index: `/projects/0`.
- The value is computed in this order: pointer, then `transforms` in their order, then `format`.
- A pointer leading nowhere gives **no value**: the block shows nothing for that option. It is not
  an error — a query legitimately returns `null`, and `null` itself is no value.
- A pointer reads only what the result holds: never `length`, nor anything an object inherits.
- A binding which is not well-formed — both `$path` and `$item`, a pointer which is not one — gives
  no value as well: the renderer never fails on a view, whatever was stored.

### Repeat and the current item

`repeat` on a block is a binding to an array. The block is displayed once per item, and inside it
`$item` reads the item:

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

- The current item is the one of the **closest** repeat. An outer item cannot be reached from an
  inner repeat; `$path` always can reach the whole result.
- A `repeat` may itself use `$item`, to repeat over an array of the current item.
- A block which displays an array option item by item (a table over its rows) sets the current item
  for the blocks it holds, exactly as a repeat does; its description says so.
- `$item` outside any repeat gives no value.

### Datasets

A **dataset** is a named value computed once, before the blocks, and read by any binding with
`$data`. It is written like a binding, but reads only `$path` or `$data`, never `$item` nor
`$var`:

```json
{
  "version": 1,
  "datasets": {
    "runs": {"$path": "/branches/0/validationRuns"},
    "summary": {"$data": "/runs", "transforms": [
      {"type": "aggregate", "aggregate": {
        "total": {"type": "count"},
        "passed": {"type": "count", "where": {"by": "/status", "op": "eq", "value": "PASSED"}}
      }},
      {"type": "derive", "name": "rate", "op": "percent", "of": ["/passed", "/total"]}
    ]}
  },
  "blocks": [
    {"type": "Stat", "options": {"title": "Pass rate", "value": {"$data": "/summary/rate", "format": {"type": "number", "decimals": 1, "unit": "%"}}}}
  ]
}
```

- A name of a dataset is letters, digits, `_` and `-`, not starting with a digit or `-`.
- The datasets are computed **in their declared order**: a dataset reads the datasets **above** it
  only, never itself nor one below. There is no cycle.
- `{"$data": "/summary/rate"}` is a pointer into the object of all the datasets: `/summary` the
  whole dataset, `/summary/rate` a field of it. `$data` always names a dataset: `""` is no value.
- A dataset which gives no value is `undefined`, as any binding: what reads it gets no value.
- Datasets are what keeps a chain of transforms from being written in every block using it.

### Tones

A `tone` option says how a value is shown: one of `success`, `warning`, `error`, `info` and
`neutral` (`ViewSchema.TONES`) — never a free colour. It is a literal, or a binding, which is where
`threshold` and `lookup` come in:

```json
"tone": {"$data": "/summary/rate", "format": {"type": "threshold", "steps": [{"from": 90, "tone": "success"}, {"from": 70, "tone": "warning"}], "default": "error"}}
```

- A tone is a token of the theme (`colorSuccessText`, ...), so that it follows the dark theme, and
  every tone but `neutral` shows its **icon** too — check, warning, cross, info —, so that the
  colour is never the only signal (WCAG 1.4.1).
- Anything but a tone — a binding giving no value, a typo — is no tone: the value is shown as it is.
- `Stat` and `Text` take a `tone`, and so do a column of a `Table` and a `List`: theirs is read in
  each row, or each line, where `$item` reads its item.

### Formatters

`format` is one object, identified by its `type`. The list is fixed (`ViewFormatter`):

| `type`     | Applies to                    | Options                                                                 |
|------------|-------------------------------|-------------------------------------------------------------------------|
| `date`     | an ISO 8601 timestamp         | `style`: `date`, `time`, `datetime` (default) or `relative` ("3 hours ago") |
| `duration` | a number                      | `unit` of that number: `milliseconds`, `seconds` (default), `minutes`, `hours`, `days` |
| `number`   | a number                      | `decimals`: 0 to 20 (default: as many as the number has); `unit`: text displayed after it |
| `lookup`   | anything                      | `values` (required): an object of texts, by the value as a text; `default`: a text |
| `threshold`| a number                      | `steps` (required, at least one): `{from, tone}`; `default`: a tone      |

```json
{"$path": "/build/creation/time", "format": {"type": "date", "style": "relative"}}
{"$item": "/runInfo/runTime", "format": {"type": "duration"}}
{"$item": "/ratio", "format": {"type": "number", "decimals": 1, "unit": "%"}}
```

A formatter given a value it does not apply to displays that value unchanged, and so does a
formatter whose options are not the ones above. No value stays no value. What is displayed:

- `date` — in the time zone of the reader, as everywhere in the UI: `2026 Mar 09` (`date`), `14:05`
  (`time`), `2026 Mar 09, 14:05` (`datetime`), `3 hours ago` (`relative`). It applies to a text
  starting with an ISO date, never to a number.
- `duration` — the largest unit of the duration and, when it is not zero, the one under it: `2h 5m`,
  `1d`, `1m 5s`, `12s`, `0s`; under one second, `450ms`. It applies to a number which is not
  negative.
- `number` — the separators of the locale of the browser, and the `unit` **as it is written**, with
  no space added: `"unit": "%"` gives `87.3%`, `"unit": " builds"` gives `3 builds`.
- `lookup` — the text under the key equal to the value **as a text** (`1` and `"1"` are the same
  key), else the `default`, else the value unchanged. It gives a label, or a tone:
  `{"type": "lookup", "values": {"FAILED": "error", "WARNING": "warning"}, "default": "neutral"}`.
- `threshold` — the `tone` of the step with the highest `from` which is not above the number, in
  whatever order the steps are written; below every step, and for anything but a number, the
  `default`, or no value without one:
  `{"type": "threshold", "steps": [{"from": 90, "tone": "success"}, {"from": 70, "tone": "warning"}], "default": "error"}`.

A value which is still an object or an array when a block displays it as a text — a path which
stopped too early — is displayed as JSON, so that the author of the view sees what the path leads
to.

### Transforms

`transforms` is an ordered list of objects, each identified by its `type`. The list is fixed
(`ViewTransform`):

| `type`      | Arguments                                        | Result                                                    |
|-------------|--------------------------------------------------|-----------------------------------------------------------|
| `sort`      | `by`: pointer in each item (default `""`); `order`: `asc` (default) or `desc` | The array, sorted. Numbers first and as numbers, then anything else as text; `desc` reverses that. No value last **in both orders**; stable |
| `limit`     | `count` (required, ≥ 0)                          | The first `count` items                                   |
| `filter`    | a [condition](#conditions): `by`, `op` (required), `value` | The items matching it. Several `filter` in a row: the items matching all of them |
| `derive`    | `name`, `op`, `of: [a, b]` (required)            | Each item with the field `name` added — see [derive](#derive) |
| `flatten`   | `by` (required)                                  | The arrays found at `by` in each item, joined into one array; an item without one adds nothing |
| `pluck`     | `by` (required)                                  | The values at `by`, one per item                          |
| `distinct`  | `by` (default `""`)                              | The first item for each value of `by`; the number `1` and the text `"1"` differ |
| `reverse`   | —                                                | The items in reverse order                                |
| `group-by`  | `by` (required); `aggregate`                     | An array of `{"key": <value>, "items": [...]}`, in the order the values are met, with a field per [aggregation](#aggregations) |
| `bucket`    | `by` (required, a timestamp); `unit` (required): `day`, `week` or `month`; `aggregate` | Groups by period: `{"key": <start of the period>, "items": [...]}`, sorted by date, every period from the first to the last included, empty ones too |
| `count`     | `where`                                          | A number: how many items                                  |
| `sum`       | `by` (default `""`); `where`                     | A number: the sum, items without a number counting for 0  |
| `min`, `max`| `by` (default `""`); `where`                     | A number: the lowest, the highest; no value without any number |
| `avg`       | `by` (default `""`); `where`                     | A number: the average of the numbers; no value without any |
| `first`, `last` | —                                            | One item; no value for an empty array                     |
| `aggregate` | `aggregate` (required)                           | **One object**, with a field per [aggregation](#aggregations): `{"total": 412, "passed": 360}` |

```json
{"$path": "/projects", "transforms": [
  {"type": "filter", "by": "/status", "op": "ne", "value": "archived"},
  {"type": "group-by", "by": "/status", "aggregate": {"projects": {"type": "count"}}},
  {"type": "sort", "by": "/projects", "order": "desc"},
  {"type": "limit", "count": 5}
]}
```

- `count`, `sum`, `min`, `max` and `avg` reduce the array to a number: nothing follows them but a
  `format`. `first`, `last` and `aggregate` reduce it to one item or one object: only `derive`
  follows them, and a `format`. The schema does not express that order: the validation of a
  definition refuses it (see below), and a transform placed after them gives no value.
- A transform applied to anything but an array gives no value — but `derive`, which also applies
  to one object —, and so does a transform the renderer does not know, or one without the argument
  it requires (`limit` without a `count`, `filter` without an `op`).
- `group-by` puts the items without a value under the key `null`, and never mixes the number `1`
  and the text `"1"`.
- After a `group-by` or a `bucket`, the items are the groups: the next pointers read `/key`,
  `/items` and the fields of the aggregations. This is how a chart shows a count per group: a
  `group-by` with an `aggregate`, its series reading the field of the aggregation.
- `bucket` reads an ISO 8601 timestamp, and skips an item without one. The `key` of a period is its
  first day, as an ISO date (`2026-12-07`), in the **time zone of the reader**, as the `date`
  formatter is; a week starts on **Monday**, a month on its first day. The empty periods are filled
  in up to 1000 periods (`MAX_PERIODS`): beyond — an outlier timestamp, typically — only the
  periods having items are kept.

#### Conditions

A **condition** is `{"by": <pointer>, "op": <operator>, "value": <value>}`, the `filter` transform
and the `where` of an aggregation being one:

| `op`                       | An item matches when the value at `by`…                                   |
|----------------------------|---------------------------------------------------------------------------|
| `eq`, `ne`                 | is, or is not, the `value` — strictly: `1` is not `"1"`                   |
| `lt`, `le`, `gt`, `ge`     | is below, at most, above, at least the `value`: two numbers, or two texts (an ISO timestamp compares as a text). A number and a text, or no value, are in no order: no match |
| `in`                       | is one of the `value`, a list                                             |
| `contains`                 | is a text containing the `value`                                          |
| `exists`, `missing`        | is a value, or none — they take no `value`                                |

- The `value` is a literal, a list of literals for `in`, or `{"$var": "<name>"}`: the value of a
  variable of the definition, so that a dashboard sets what a widget keeps.
- There is no `or`, no `not` and no nesting: an "or" on one field is an `in`, and several filters
  in a row are an "and".

#### Aggregations

An `aggregate` is an object of **names** to aggregations, each name becoming a field of the group,
or of the one object of the `aggregate` transform:

```json
{"type": "bucket", "by": "/creation/time", "unit": "day", "aggregate": {
  "total":  {"type": "count"},
  "passed": {"type": "count", "where": {"by": "/status", "op": "eq", "value": "PASSED"}},
  "slowest": {"type": "max", "by": "/runInfo/runTime"}
}}
```

- An aggregation is a `count`, a `sum`, a `min`, a `max` or an `avg`, with the arguments of the
  transform of the same name: `by`, and `where`, which **counts only the items matching a
  condition** — the way to a rate.
- `key` and `items` are never names of an aggregation: they are the fields of a group.

#### Derive

`{"type": "derive", "name": "rate", "op": "percent", "of": ["/passed", "/total"]}` adds the field
`name` to each item — a new item, the result of the query being left as it is — or to the one
object a `first`, a `last` or an `aggregate` left:

| `op`         | Field                                                            |
|--------------|------------------------------------------------------------------|
| `ratio`      | a ÷ b                                                            |
| `percent`    | a ÷ b × 100                                                      |
| `difference` | a − b                                                            |
| `between`    | the seconds from the timestamp a to the timestamp b (b − a), which the `duration` formatter reads as it is |

- An operand is a pointer in the item, or a literal number: `["/total", 2]`.
- No value when an operand has none, is not a number (a timestamp for `between`), or b is `0` for
  `ratio` and `percent`.
- **A derive is a fixed operation, not an expression**: an operand is never another operation, and
  nothing a user writes in one is evaluated. A computation it cannot make belongs to the query.

A computation this list cannot do is answered by a better query, or by a new transform in a later
version of Yontrack — never by something a user writes.

## Validation of a definition

Publishing a definition is its validation step: `WidgetDefinitionService.publish` refuses a draft
whose content has problems, with a `WidgetDefinitionInvalidException` carrying all of them. Saving
a draft never validates. The same checks run on their own, on a content which is neither saved nor
published — this is what the designer and the assistant call, and they get the verdict of a
publication:

| Where   | What                                                                                   |
|---------|----------------------------------------------------------------------------------------|
| Backend | `WidgetDefinitionValidationService.validate(content): List<WidgetDefinitionProblem>`   |
| GraphQL | query `widgetDefinitionValidation(input) { valid problems { location code message line column } }` |
| GraphQL | `publishWidgetDefinition(input) { errors problems widgetDefinition }` — `problems` is set when the content is refused |

The widget-designer assistant validates each of its proposals with the same service, the name left
aside, and gets the blocks from `BlockService` in two levels — their index first, then the options
of the ones it uses with the shared definitions of the view schema they need (`widget_list_blocks`, `widget_propose_definition`, `doc/dev-guide/backend/ai-engine.md`).
Publishing or deleting a draft tells the `WidgetDefinitionDraftListener`s, which is how its
conversation with the assistant ends.

A view with bindings is sent as a GraphQL **variable** of type `JSON`: `$path`, `$item`, `$data`
and `$var` are not names a GraphQL literal accepts.

A **problem** has a `location` — a JSON Pointer into the content: `/name`, `/query`,
`/variables/1`, `/view/blocks/0/options/title` —, a `code` (`WidgetDefinitionProblemCode`), a
`message` for the author and, in the text of the query, a `line` and a `column` starting at 1.
Every problem is reported, never only the first, sorted as the content is written.

| Part      | Checked                                                                                   | Codes |
|-----------|-------------------------------------------------------------------------------------------|-------|
| Name      | Not blank                                                                                 | `NAME_REQUIRED` |
| Query     | Present; parses; exactly one operation; a query, never a mutation or a subscription       | `QUERY_REQUIRED`, `QUERY_SYNTAX`, `QUERY_OPERATION_COUNT`, `QUERY_NOT_A_QUERY` |
| Query     | Valid against the running schema                                                          | `QUERY_INVALID` |
| Query     | Within `ontrack.config.graphql.limits.*`: aliases, directives, depth, complexity          | `QUERY_LIMIT` |
| Variables | Every variable of the query is fed by a variable of the definition, with a type which fits | `QUERY_VARIABLE_UNDECLARED`, `QUERY_VARIABLE_TYPE`, `VARIABLE_INVALID` |
| View      | Present; follows the aggregated schema; pointers well-formed; only registered blocks; nothing after a reduction to a number, only `derive` after one to an object | `VIEW_REQUIRED`, `VIEW_INVALID`, `VIEW_POINTER`, `VIEW_UNKNOWN_BLOCK`, `VIEW_TRANSFORM_ORDER` |
| View      | A `$data` names a dataset of the view — from a dataset, one declared above it — and a `$var` a variable of the definition | `VIEW_DATA_REFERENCE`, `VIEW_VARIABLE_REFERENCE` |

- **The limits are measured by the code which measures a query about to run**
  (`GraphQLDocumentLimits`, `GraphQLOperationLimits`), with the same thresholds, and whatever their
  mode: a definition published while the limits only `WARN` would stop working once they are
  enforced. Depth and complexity are measured without the values of the variables: the worst of all
  booleans `true` and all booleans `false`, for `@include` and `@skip`.
- **What feeds a variable of the query**: a variable of the definition under its own name, or one
  part of an entity under the name its `targets` give. `STRING`, `CHOICE` and the parts of an
  entity feed `String` or `ID` — a `CHOICE` also an enumeration having all its choices —, `NUMBER`
  feeds `Int` or `Float`, `BOOLEAN` feeds `Boolean`; never a list. A variable the query requires
  (`String!` without a default) needs a variable of the definition which is `required` or has a
  default. A variable of the definition the query does not use is no problem.
- **Not checked**: whether `$item` has a current item to read — a block displaying an array sets
  it for the blocks it holds, which only its description says.
- The checks are `WidgetDefinitionValidator` components: the view is checked in `ontrack-service`
  (`WidgetDefinitionViewValidator`), the query where the GraphQL schema is, in `ontrack-ui-graphql`
  (`WidgetDefinitionQueryValidator`, over the pure `WidgetDefinitionQueryValidation(schema, limits)`).
- A definition published before a block was removed, or before the schema changed, stays
  published: nothing validates it again until a draft is published over it.

## Adding a block

A block has two halves which share one key: a backend component which declares it, and a frontend
component which draws it. Any extension can contribute one.

### Backend

A Spring component implementing `Block` (`ontrack-model`, package
`net.nemerosa.ontrack.model.dashboards.blocks`) — in the module of the extension, or beside the
core ones. Being a bean is the whole registration, as for a `Widget`:

```kotlin
@Component
class StatBlock : AbstractBlock(
    key = "Stat",
    name = "Stat",
    description = "One value, with an optional title",
    options = blockOptions {
        text("title", "Title above the value")
        value("value", "Value to show", required = true)
    },
)
```

The blocks of Yontrack itself are beside `Block`, one class each: `StatBlock`, `TextBlock`,
`ListBlock`, `TableBlock`, `EntityLinkBlock`, `ChartLineBlock`, `ChartBarBlock`, `ChartPieBlock`,
`PromotionBadgeBlock`, `ValidationBadgeBlock`.

- `key` is the `type` of the block in a view **and** the path of its frontend component. An
  extension prefixes it: `extension/<extension>/<Name>`. Two blocks with the same key stop the
  application at startup. Never change a key once released: views are stored with it.
- `name` and `description` are read by users and by the assistant when choosing a block: say what it
  displays and, for a block holding others, whether it sets the current item.
- `options` is declared with `blockOptions { ... }`, whose functions are the kinds of the table
  above. `objects(...) { ... }` declares a literal list of objects (the columns of a table, the
  series of a chart) — `minItems = 1` when the list cannot be empty —, and
  `schema(name, jsonSchema)` takes any JSON schema when nothing else fits, referring to the shared
  definitions with `ViewSchema.ref(ViewSchema.DEF_...)`.
- An option is optional unless `required = true`. The options are closed: an option which is not
  declared is refused.

A block holding other blocks:

```kotlin
options = blockOptions {
    array("rows", "Rows of the table: each one is the current item of the cells", required = true)
    objects("columns", "Columns of the table", required = true) {
        text("title", "Title of the column", required = true)
        block("cell", "What a cell of the column shows", required = true)
    }
}
```

Nothing else is needed: `BlockService` lists the block, `widgetBlocks` exposes it, and the
aggregated schema gains its definition, under `$defs/block:<key>`.

Test it with a view validated against `ViewSchema.create(id, listOf(block))`, as `ViewSchemaTest`
does, and — once the application context is involved — as `WidgetBlockControllerIT` does with its
test-only block.

### Frontend

The component of the block of key `<key>` is the default export of
`ontrack-web-core/components/framework/widget-block/<key>/Block.js` — `widget-block/Stat/Block.js`,
`widget-block/extension/github/Workflow/Block.js`. Creating the file is the whole registration: the
renderer loads it from the key, through the import of `Dynamic` (`importDynamic`), the way
`DashboardWidgetCellWrapper` loads a widget. A key is a path of plain names (letters, digits, `-`
and `_`): anything else is an unknown block, and never reaches the import.

It gets **`options`**: the options of the block with the bindings already resolved — and
`rawOptions`, the options as they are written, for the rare option a block reads item by item
(the `tone` of the columns of a `Table`, read in each row, with `resolveTone` of
`@components/dashboards/view/tones`). A
block component never reads the result of the query, never resolves a binding and never formats
on its own. The one pointer it reads is a `pointer` option — a field of the items of one of its
arrays — with `readPointer` (`@components/dashboards/view/pointer`), which never throws.

```jsx
import {Statistic} from "antd";
import {displayText} from "@components/dashboards/view/bindings";

export default function StatBlock({options}) {
    const {title, value} = options
    return <Statistic title={displayText(title) || undefined} value={displayText(value)}/>
}
```

What `options` holds:

- a literal, as it is written;
- for a binding, its value — `undefined` when it has none. It is whatever the result holds: a text
  where a number was expected, an object, an array. A block never trusts it, and displays a scalar
  with `displayText(value)`, which gives an empty text for no value;
- a `pointer` option, as it is written: a text;
- a list, or an object of an `objects` option, resolved item by item;
- a **block held by an option** (`block`, `blocks`), exactly as it is written in the view: its
  bindings depend on the current item, which only the holding block knows.

A block holding others renders them with `ViewBlock` (one block) or `ViewBlocks` (a list), and
sets their current item with `ViewItem`:

```jsx
import {ViewBlock} from "@components/dashboards/view/ViewBlocks";
import {ViewItem} from "@components/dashboards/view/ViewScope";

rows.map((row, index) =>
    <ViewItem key={index} value={row}>
        <ViewBlock block={column.cell}/>
    </ViewItem>
)
```

Without a `ViewItem`, the held blocks keep the current item of the holding block.

The renderer has no schema: it tells a held block from any other object **by its shape** — an
object with a text `type`, and no field but `type`, `options` and `repeat`. So never declare, in
an `objects` option, an object which could be made of those three names only.

A link written in a view or read in the result goes through `ViewLink`
(`@components/dashboards/view/ViewLink`): a page of Yontrack (`/project/12`) or an `http(s)`
address is a link, anything else — `javascript:` above all — is displayed without one.

Test the component by rendering a view with `ViewRenderer`, as
`__tests__/components/dashboards/view/ViewRenderer.test.js` does.

## The renderer

```jsx
import ViewRenderer from "@components/dashboards/view/ViewRenderer";

<ViewRenderer view={definition.view} data={data}/>
```

| Prop   | What                                                              |
|--------|-------------------------------------------------------------------|
| `view` | The view, `{"version": 1, "blocks": [...]}`, with its optional `padding` and `datasets` |
| `data` | The result of the query: the `data` of the GraphQL response       |
| `variables` | The values of the variables of the definition, by name: what `$var` reads |

It runs no query and knows nothing of dashboards: the configurable widget and the preview of the
designer give it what they have.

**The renderer owns the padding of the view**: 16px around the blocks (`VIEW_PADDING`), none when
the view says `"padding": false`. Whatever holds it adds none of its own — `ConfigurableWidget`
does not wrap it in a `PaddedContent`, and the card of `WidgetDesignerPreview` has no body padding
— so that the preview shows what the dashboard does. The notices of these two (configuration,
refused query, error) pad themselves, whatever the view says.

It never fails on what it is given:

- no `view` displays nothing, and a `version` it does not know a notice;
- a block is displayed once, or once per item of its `repeat`; a `repeat` which does not lead to
  an array displays nothing;
- an **unknown block** — no component for its key, or a `type` which is not a key — displays a
  placeholder naming the type (`UnknownBlock`), where the block would be, also inside a table or a
  list;
- a **block which fails** is contained by an error boundary of its own: an error notice in its
  place (`BlockError`), the rest of the view being displayed. It is tried again when the view, the
  result or its current item changes.

The bindings are resolved by code of our own — `pointer.js`, `transforms.js`, `formatters.js`,
`bindings.js` — with no expression or template library, no `eval` and no `new Function`: adding a
transform or a formatter is one entry in `ViewTransform` / `ViewFormatter` and one function in
`transforms.js` / `formatters.js`, tested in `bindings.test.js` or `viewData.test.js`. The datasets
are computed by `computeDatasets` (`bindings.js`), once per result, before the blocks.

## The blocks of Yontrack

| Key          | Options                                                                              | Sets the current item |
|--------------|--------------------------------------------------------------------------------------|-----------------------|
| `Stat`       | `value` (required), `title`, `unit`, `link`, `tone`                                  | no                    |
| `Text`       | `content` (required): one value, or a list of values put end to end; `tone`          | no                    |
| `List`       | `items` (required, an array), `content` (required, blocks), `tone`                   | each item, for `content` and `tone` |
| `Table`      | `rows` (required, an array), `columns` (required): `title`, `cell` (one block) and `tone` | each row, for the `cell` and the `tone` of every column |
| `EntityLink` | `kind` (required): `PROJECT`, `BRANCH`, `BUILD`, `PROMOTION_LEVEL` or `VALIDATION_STAMP`; `entity` (required, a binding); `text` | no |
| `ChartLine`  | `data` (required, an array), `category` (required, a pointer), `series` (required, at least one): `field` (a pointer) and `label`; `height` | no |
| `ChartBar`   | The options of `ChartLine`                                                           | no                    |
| `ChartPie`   | `data` (required, an array), `name` (required, a pointer), `value` (required, a pointer), `height` | no      |
| `PromotionBadge` | `promotionLevel` (required, a binding), `promotionRun` (a binding)               | no                    |
| `ValidationBadge` | `validationStamp` (required, a binding), `status` (a binding), `validationRun` (a binding) | no         |

```json
{
  "type": "Table",
  "options": {
    "rows": {"$path": "/projects"},
    "columns": [
      {"title": "Project", "cell": {"type": "EntityLink", "options": {"kind": "PROJECT", "entity": {"$item": ""}}}},
      {"title": "Branches", "cell": {"type": "Text", "options": {"content": [{"$item": "/branches", "transforms": [{"type": "count"}]}, " branch(es)"]}}}
    ]
  }
}
```

- `EntityLink` reads an **object** of the result and hands it to the link component of its kind
  (`ProjectLink`, `BranchLink`, `BuildLink`, `PromotionLevelLink`, `ValidationStampLink`): the query
  must select the `id` of the entity — without it nothing is displayed — and its `name`. A branch
  or a build also shows its `displayName` when selected, a promotion level or a validation stamp its
  image when `image` is selected.
- The title of a column is resolved with the table, outside its rows: `$item` in it reads the
  current item of the table itself.
- `Text` never reads HTML nor markdown, and keeps the line breaks of its content.

### Charts

```json
{
  "type": "ChartBar",
  "options": {
    "data": {"$path": "/builds", "transforms": [{"type": "group-by", "by": "/branch/name"}]},
    "category": "/key",
    "series": [
      {"field": "/items/0/runInfo/runTime", "label": "Duration of the last build (s)"}
    ],
    "height": 320
  }
}
```

```json
{
  "type": "ChartPie",
  "options": {"data": {"$path": "/statuses"}, "name": "/status", "value": "/count"}
}
```

- `ChartLine` and `ChartBar` draw one point per item of `data`, in its order: `category` is the
  field of the category axis, and each series draws the number its `field` leads to — one line, or
  one bar, per series, named by its `label` in the legend and in the tooltip. `ChartPie` draws one
  slice per item, named by its `name` field and sized by its `value` field.
- **A chart computes nothing.** Counting, adding, grouping, sorting and limiting are the transforms
  of the binding of `data`; what they cannot do is the business of the query, which returns the
  numbers to draw.
- A field is read as it is, without any formatter. Only a **number** is drawn: an item whose field
  leads to anything else has no value in the series — a gap in a line, no bar — and, in a pie, an
  item without a number above zero has no slice.
- **Nothing to draw displays the empty state**, never an empty chart: `data` which is not an array
  or has no item, no series, or a pie without any slice.
- `height` is in pixels, 240 by default (`CHART_HEIGHT`); the width is the one the block is given.
- The charts are recharts charts in the `ChartContainer` and with the `chartTheme.js` of every
  other chart of Yontrack, so they follow the theme. The series take the colours of
  `brand.series`, in their order and again from the first one; in a pie, the last slice never has
  the colour of the first one, beside it. They are not animated: a widget draws again each time its
  query is refreshed.
- The code they share is in `components/dashboards/view/charts/`: `chartData.js` (the points, the
  slices, the colours — all pure), `ChartBlockFrame` (the height and the empty state) and
  `CartesianChartBlock` (line and bar). **Each `Line`, `Bar` and `Cell` is a direct, keyed child of
  its chart**: recharts does not find a series under a Fragment, nor behind a component of our own,
  under React 19 (#2175).

### Badges

Two blocks display what Yontrack is about — a promotion, the status of a validation — the way the
rest of the UI does. Like `EntityLink`, they take **objects** of the result, through bindings, and
their description tells the fields the query must select: the assistant reads it.

```graphql
{
  builds(id: 1) {
    promotionRuns(lastPerLevel: true) { id promotionLevel { id name image } }
    validationRuns { id lastStatus { statusID { id name } } validationStamp { id name image } }
  }
}
```

```json
{
  "type": "List",
  "options": {
    "items": {"$path": "/builds/0/promotionRuns"},
    "content": [
      {"type": "PromotionBadge", "options": {"promotionLevel": {"$item": "/promotionLevel"}, "promotionRun": {"$item": ""}}}
    ]
  }
}
```

```json
{
  "type": "Table",
  "options": {
    "rows": {"$path": "/builds/0/validationRuns"},
    "columns": [
      {"title": "Validation", "cell": {"type": "ValidationBadge", "options": {
        "validationStamp": {"$item": "/validationStamp"},
        "status": {"$item": "/lastStatus/statusID"},
        "validationRun": {"$item": ""}
      }}}
    ]
  }
}
```

| Block             | Option            | The query selects                    | Without it                                   |
|-------------------|-------------------|--------------------------------------|----------------------------------------------|
| `PromotionBadge`  | `promotionLevel`  | `id name image`                      | No `id`: nothing is displayed. No `image`: the generated icon, even for a level which has an image |
| `PromotionBadge`  | `promotionRun`    | `id`                                 | The badge is not a link                      |
| `ValidationBadge` | `validationStamp` | `id name image`, and `dataType { descriptor { id } }` for the glyph of a stamp without an image | No `id`: nothing is displayed. No `image`: the glyph, even for a stamp which has an image |
| `ValidationBadge` | `status`          | `statusID { id name }` of a status of the run, usually `lastStatus` | The badge reads "No run"    |
| `ValidationBadge` | `validationRun`   | `id`                                 | The badge is not a link                      |

- **They draw nothing of their own** (ADR 0003: primitives are shared, not compositions).
  `PromotionBadge` is the `PromotionLevel` of the rest of the UI — the image of the level
  (`PromotionLevelImage`) and its name — in a link to the page of the promotion run, as
  `PromotionRun` does. `ValidationBadge` is the `ValidationChip`: the image of the stamp, its name
  and the pill of the status, tinted by it, in a link to the page of the validation run.
- A badge links to a **run**, never to the promotion level or the validation stamp: that link is an
  `EntityLink`.
- `status` leads to the `statusID` object (`/lastStatus/statusID`); a path which stops at the
  status holding it (`/lastStatus`) displays the same. A status whose `id` Yontrack does not know
  is displayed under its `name`.
- All their options are bindings, never literals: a badge shows what the query returned, and a
  level or a stamp cannot be written in a view.
- What a binding leads to is an entity only with its `id` — `entityWithId`
  (`components/dashboards/view/entities.js`): a text, an array or an object queried without its
  `id` is no entity.

## Where things are

| What                                   | Where                                                                  |
|----------------------------------------|------------------------------------------------------------------------|
| `Block`, `AbstractBlock`, `blockOptions` | `ontrack-model/.../model/dashboards/blocks/`                         |
| The schema: `ViewSchema`, `ViewFormatter`, `ViewTransform` | `ontrack-model/.../model/dashboards/blocks/ViewSchema.kt` |
| The blocks of Yontrack: `StatBlock`, `TextBlock`, `ListBlock`, `TableBlock`, `EntityLinkBlock`, `ChartLineBlock`, `ChartBarBlock`, `ChartPieBlock`, `PromotionBadgeBlock`, `ValidationBadgeBlock` | `ontrack-model/.../model/dashboards/blocks/` |
| What the chart blocks share            | `ChartOptions` (backend), `ontrack-web-core/components/dashboards/view/charts/` |
| Their components, and the ones of the extensions | `ontrack-web-core/components/framework/widget-block/<key>/Block.js` |
| Renderer: `ViewRenderer`, `ViewBlocks`, `ViewItem`, the bindings | `ontrack-web-core/components/dashboards/view/` |
| Registry: `BlockService`               | `ontrack-service/.../service/dashboards/BlockServiceImpl.kt`           |
| Aggregated schema: `ViewSchemaService`, Resources entry | `ontrack-service/.../service/dashboards/ViewJsonSchemaProvider.kt` |
| GraphQL                                | `ontrack-ui-graphql/.../graphql/dashboards/WidgetBlockController.kt`   |
| Validation of a definition             | `WidgetDefinitionValidationService` (`ontrack-model`), `WidgetDefinitionViewValidator` (`ontrack-service`), `WidgetDefinitionQueryValidation` (`ontrack-ui-graphql`) |
