# Widget bindings: datasets, transforms, tones and a form editor — grilling session

Grilling session of 2026-12-22 on how the view of a widget definition post-processes the result of
its GraphQL query. The outcome is one issue for 6.1, **#2286**, whose body is the specification.
The layout was reviewed on [`designer-mockup.html`](designer-mockup.html): the *Validation trend*
definition in the designer, with the definition header, the assistant, the Blocks tab and the
preview (which can be expanded).

## The request

Sometimes the raw data returned by GraphQL is not enough for a widget to show what its author
wants. Research and propose how this could be improved.

## Research

- A binding is a JSON Pointer, then transforms (`sort`, `limit`, `count`, `sum`, `group-by`), then
  one formatter (`date`, `duration`, `number`) — `ontrack-web-core/components/dashboards/view/`,
  described and validated by `ViewSchema` and `WidgetDefinitionViewValidator`, contract in
  `doc/dev-guide/ui/widget-blocks.md`.
- The configurable widgets decided that **nothing user-written is evaluated**, and that a missing
  computation is answered "by a new transform in a later version, or by a better query"
  ([2026-12-configurable-widgets](../2026-12-configurable-widgets/README.md), *The view*).
- Gaps: no filter; a `group-by` cannot reach a chart (a series is a pointer, not a binding — the
  demo's findings chart relies on the dedicated `findingsSummary` field); no arithmetic (rate,
  difference, average); no reshaping (flatten, pluck, distinct); no mapping of a value to a label or
  a colour; a chain of transforms is repeated in every block using it.
- No block has a colour option.
- The transforms are reachable only by typing JSON in the *View* tab (Ace, `json` mode, no schema
  completion) — or through the assistant, which is licensed. The new draft's Stat with `count` is
  the only example the UI shows.
- The mobile UI shows no configurable widget and has no designer.

## Proposals considered

| Proposal | Outcome |
|---|---|
| P1 — more fixed transforms and formatters | **Kept**, with conditional aggregations and tones |
| P2 — named datasets in the view | **Kept**, without a version change |
| P3 — the view reads the variables (`$var`) | **Kept** |
| P4 — computed GraphQL fields for domain statistics | Not in this issue: answered case by case |
| P5 — the assistant records what it cannot express | Not in this issue |
| P6 — a sandboxed expression language (CEL, JMESPath) | **Rejected**: reverses a recorded decision, would need an ADR |
| Binding editor in the designer | **Kept**, as a Blocks tab generated from the schema |

## Decisions

1. **One issue** for the three parts, delivered datasets → transforms → editor.
2. The **form sits beside the JSON**, which stays the source of truth; both are kept in sync.
3. The JSON tab gets **completion and inline problems** from `widgetViewSchema`.
4. Transforms run in the **browser only**; the backend describes and validates them.
5. **`derive` is allowed**: a fixed operation on pointers or literals, never nested — not an expression.
6. **`datasets` is optional**, the view stays at `version: 1`.
7. The form is an **outline** of datasets and blocks with **forms generated from the block schemas**;
   blocks are added, removed and moved.
8. A path is **picked from the preview's result**, or typed.
9. A dataset reads `$path` or an earlier `$data`, never `$item`; it is read as
   `{"$data": "/name/…"}`; datasets are computed in their declared order.
10. First transforms: `filter`, `aggregate` on `group-by`, `derive`, `flatten`, `pluck`, `distinct`,
    `reverse`, `first`, `last`, `min`, `max`, `avg`, `bucket`, and the `lookup` formatter. The new
    reducers allow only a `format` after them.
11. **Tones and `threshold` are in the issue** (first deferred, then brought in).
12. `filter` takes `{by, op, value}` with a fixed list of operators; several filters are an AND; no
    `or`, `not` or nesting.
13. `derive` operations: `ratio`, `percent`, `difference`, `between` (seconds).
14. `bucket`: `day`, `week`, `month`; ISO start of period in the reader's time zone; weeks start on
    Monday; empty periods filled in; same `aggregate` as `group-by`.
15. `$var` is in, and is accepted as a `filter` value.
16. A **`tone`** option from `success`, `warning`, `error`, `info`, `neutral`, on Stat, Text, Table
    cells and List items — never a free colour.
17. Every tone but `neutral` has an **icon** and meets the contrast ratio on both themes.
18. `threshold` is a formatter giving a tone from steps `{from, tone}` and a `default`.
19. `lookup` matches the value as text, with a `default`, and gives a label or a tone.
20. The form is a **Blocks** tab before the *View* tab; read-only with a notice while the JSON is invalid.
21. The form shows **the value each binding and dataset resolves to**.
22. The publication checks are extended to the new shapes.
23. The **assistant** learns all of it, within the tool result size (#2267).
24. Demo: a new **Validation trend** definition; docs `views.md`, `examples.md`, `widget-blocks.md`.
25. Tests: JS unit tests, Kotlin tests of the schema and checks, a UI test of the Blocks tab.
26. The form rewrites the view with a 2-space indent, keeping the key order; Ace's undo reverts.
27. Arguments of `flatten`, `pluck`, `distinct`, `min`/`max`/`avg`.
28. `aggregate` names become fields; `key` and `items` are refused.
29. **Conditional counts**, found by drawing the mockup: the demo's rate could not be computed. Every
    aggregation takes an optional `where`; an `aggregate` transform reduces a list to one object;
    `derive` applies to that object.
30. The preview can be **expanded** to the whole width under the definition header; the state is
    never remembered — the designer always opens with its areas as they are today.
