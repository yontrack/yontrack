# A popover whose content needs data

A popover whose content queries the API on mount opens small, with a spinner, and grows when the
data arrives. Placed above its trigger, it jumps up by as much. On the branch page, with a medal on
every row, that reads as flicker (#2190).

Load the data when the popover is first asked for, and show it only once the data is there, with
`useLoadedPopover` from `@components/common/useLoadedPopover`:

```js
const popover = useLoadedPopover()
const {conditions, loaded} = usePromotionRunAutoPromotionConditions(run.id, {condition: popover.requested})

<Popover {...popover.props(loaded)} content={<Content conditions={conditions}/>}>
    {trigger}
</Popover>
```

- **The query lives in the trigger's component, not in the content.** The content takes the
  loaded data as props, which is why the loaders are hooks (`usePromotionRunAutoPromotionConditions`,
  `useBuildAutoPromotionConditions`, `useEntityNotificationCounts`) next to the components that
  display what they load.
- **The query's `condition` is `popover.requested`.** Nothing is queried for the popovers nobody
  opens, which matters with one per row. The flag stays set, so the data is kept and the popover
  opens at once the next times.
- **Never hold the popover closed through `open`.** antd does not report the pointer leaving a
  popover it thinks is closed, so a popover left while loading would open later on its own.
  `props(loaded)` keeps antd's own opening and closing, and only keeps the popup invisible until
  `loaded`.
- **Icons need no care.** `ProxyImage`, behind every `EntityIcon`, keeps its box while its image
  loads, and fetches each image once per page.

`ontrack-web-tests/tests/core/branches/branchBuildsLayoutStability.spec.js` measures a popover
frame by frame. Copy it to check a new one.
