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
- `blocks` is displayed in its order. Required, may be empty.
- Nothing else is accepted at this level.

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
| choice    | one of fixed strings      | no               | `choice(...)`                  |
| `block`   | one block                 | —                | `block(...)`                   |
| `blocks`  | a list of blocks          | —                | `blocks(...)`                  |
| objects   | a list of objects, each with its own options | —  | `objects(...) { ... }`       |

## Bindings

```json
{"$path": "/projects/0/name"}
{"$item": "/name"}
{"$path": "/projects", "transforms": [{"type": "count"}], "format": {"type": "number"}}
```

| Field        | Meaning                                                                         |
|--------------|---------------------------------------------------------------------------------|
| `$path`      | JSON Pointer (RFC 6901) into the result of the query: the `data` of the GraphQL response |
| `$item`      | JSON Pointer into the **current item**                                          |
| `transforms` | Optional. Ordered list of transforms applied to the array the pointer leads to  |
| `format`     | Optional. One formatter, applied last                                           |

Rules:

- **Exactly one** of `$path` and `$item`. No other field.
- A pointer is `""` (the whole result, or the item itself) or a sequence of `/token`, with `~0` for
  `~` and `~1` for `/`. Array items are addressed by index: `/projects/0`.
- The value is computed in this order: pointer, then `transforms` in their order, then `format`.
- A pointer leading nowhere gives **no value**: the block shows nothing for that option. It is not
  an error — a query legitimately returns `null`.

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

### Formatters

`format` is one object, identified by its `type`. The list is fixed (`ViewFormatter`):

| `type`     | Applies to                    | Options                                                                 |
|------------|-------------------------------|-------------------------------------------------------------------------|
| `date`     | an ISO 8601 timestamp         | `style`: `date`, `time`, `datetime` (default) or `relative` ("3 hours ago") |
| `duration` | a number                      | `unit` of that number: `milliseconds`, `seconds` (default), `minutes`, `hours`, `days` |
| `number`   | a number                      | `decimals`: 0 to 20 (default: as many as the number has); `unit`: text displayed after it |

```json
{"$path": "/build/creation/time", "format": {"type": "date", "style": "relative"}}
{"$item": "/runInfo/runTime", "format": {"type": "duration"}}
{"$item": "/ratio", "format": {"type": "number", "decimals": 1, "unit": "%"}}
```

A formatter given a value it does not apply to displays that value unchanged.

### Transforms

`transforms` is an ordered list of objects, each identified by its `type`. The list is fixed
(`ViewTransform`):

| `type`     | Arguments                                        | Result                                                    |
|------------|--------------------------------------------------|-----------------------------------------------------------|
| `sort`     | `by`: pointer in each item (default `""`); `order`: `asc` (default) or `desc` | The array, sorted. Numbers as numbers, anything else as text, no value last; stable |
| `limit`    | `count` (required, ≥ 0)                          | The first `count` items                                   |
| `count`    | —                                                | A number: how many items                                  |
| `sum`      | `by`: pointer in each item (default `""`)        | A number: the sum, items without a number counting for 0  |
| `group-by` | `by` (required): pointer in each item            | An array of `{"key": <value>, "items": [...]}`, in the order the values are met |

```json
{"$path": "/projects", "transforms": [
  {"type": "group-by", "by": "/status"},
  {"type": "sort", "by": "/key"},
  {"type": "limit", "count": 5}
]}
```

- `count` and `sum` reduce the array to a number: nothing follows them but a `format`. The schema
  does not express that order: the validation of a definition refuses it (see below), and a
  transform placed after them gives no value.
- A transform applied to anything but an array gives no value.
- After a `group-by`, the items are the groups: the next pointers read `/key` and `/items`.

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

A view with bindings is sent as a GraphQL **variable** of type `JSON`: `$path` and `$item` are not
names a GraphQL literal accepts.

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
| View      | Present; follows the aggregated schema; pointers well-formed; only registered blocks; nothing after `count` or `sum` | `VIEW_REQUIRED`, `VIEW_INVALID`, `VIEW_POINTER`, `VIEW_UNKNOWN_BLOCK`, `VIEW_TRANSFORM_ORDER` |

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

- `key` is the `type` of the block in a view **and** the path of its frontend component. An
  extension prefixes it: `extension/<extension>/<Name>`. Two blocks with the same key stop the
  application at startup. Never change a key once released: views are stored with it.
- `name` and `description` are read by users and by the assistant when choosing a block: say what it
  displays and, for a block holding others, whether it sets the current item.
- `options` is declared with `blockOptions { ... }`, whose functions are the kinds of the table
  above. `objects(...) { ... }` declares a literal list of objects (the columns of a table), and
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

The renderer loads the component of a block from its key, the way `DashboardWidgetCellWrapper`
loads a widget, and gives it its options with the bindings already resolved: a block component
never reads the result of the query, never resolves a pointer and never formats on its own.

The renderer, the directory of the block components and their props come with #2232, which
completes this section.

## Where things are

| What                                   | Where                                                                  |
|----------------------------------------|------------------------------------------------------------------------|
| `Block`, `AbstractBlock`, `blockOptions` | `ontrack-model/.../model/dashboards/blocks/`                         |
| The schema: `ViewSchema`, `ViewFormatter`, `ViewTransform` | `ontrack-model/.../model/dashboards/blocks/ViewSchema.kt` |
| Registry: `BlockService`               | `ontrack-service/.../service/dashboards/BlockServiceImpl.kt`           |
| Aggregated schema: `ViewSchemaService`, Resources entry | `ontrack-service/.../service/dashboards/ViewJsonSchemaProvider.kt` |
| GraphQL                                | `ontrack-ui-graphql/.../graphql/dashboards/WidgetBlockController.kt`   |
| Validation of a definition             | `WidgetDefinitionValidationService` (`ontrack-model`), `WidgetDefinitionViewValidator` (`ontrack-service`), `WidgetDefinitionQueryValidation` (`ontrack-ui-graphql`) |
