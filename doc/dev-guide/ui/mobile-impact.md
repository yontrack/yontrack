# Judging mobile impact

Yontrack serves **two** user interfaces from one instance: the desktop UI at the root, and a
phone-sized one under `/mobile`. The Definition of done in `CLAUDE.md` therefore asks every
change to the web UI to say whether it affects the mobile UI, and to say which way it decided.

This page is what makes that question answerable rather than a ritual. It is for the person
who has just finished a **desktop** change and has to answer it; `mobile-ui.md` is the
reference for building the mobile UI itself, and this page points into it wherever the detail
lives there.

**Most desktop changes have no mobile impact, and that is the expected answer.** The point of
the checklist item is not to manufacture mobile work. It is that the mobile UI is small,
young and easy to forget: the failure mode is a desktop change that quietly breaks or
outgrows it and nobody noticing until a user does. An assertion of "no impact" that somebody
actually made is the whole deliverable. Silence is not that assertion.

## Why the question exists at all

The desktop UI has no responsive design — no `useBreakpoint`, no antd responsive grid props,
and exactly one layout media query — across roughly 1260 components. That one query is
`.ot-navbar` in `styles/globals.css`: the desktop header's avatar opens the user menu, and
the user menu holds the only way back to `/mobile`, so it has to be tappable on a phone
(#1729). It is a bounded exception, not the start of a retrofit. A phone-shaped app for the four
things people actually do from a phone (check a build, promote it, deploy it, find the branch
they are on) is a smaller and safer thing to build and maintain than a retrofit of all of
that.

The price of that trade is exactly this page. Two UIs means two things to keep working, and
the second one is not the one you are looking at.

## What the two share

| Shared | Not shared, on purpose |
|---|---|
| Services, GraphQL fragments and mutations | **Every layout component** |
| The promotion level field mapping (`promotionLevelFields`) | The promote dialog and the promote sheet around it |
| `SelectLabel`, and the `LabelChip` it draws its options with — the project list's label filter is the same control on both UIs (#1806) | Every other label affordance: no chip on a mobile row, no assignment dialog, no label page |
| Authorization helpers (`isAuthorized`, the `authorizations` field) | `MainLayout`, `MainPage`, `MainPageBar`, `NavBar`, `UserMenu` |
| Theme tokens (`styles/globals.css`) and the pre-paint theme script | The mobile shell: `MobileLayout`, `MobileHeader`, `MobileBottomNav` |
| A handful of display primitives — `ValidationChip`, `PromotionLevelImage`, `TimestampText`, `DurationMs`, `EntityIcon`, `CheckIcon`, `SlotPipelineStatusLabel`, `SlotWorkflowTrigger`, `WorkflowInstanceStatus`, `WorkflowInstanceNodeStatus`, the `workflowNodeDepths` ordering function, the agent actions' `AgentActionsBadge`, `AgentActionArguments`, `useAgentActionDecision` and their GraphQL and model (`components/extension/ai/actions/`, #2305), the deploy dialog's `notDeployableWarning` / `pipelineOnlyNote` wording (`deployDialogModel`), and the badges of agents, `ActorBadge` and `AssistedBadge` (#2032) | The provider stack: `/mobile` is its own App Router root and assembles its own |
| The admission rule components under `components/framework/environments-slot-admission-rule/` | `Dynamic` itself — its bundler context belongs to the Pages Router layer, so a `/mobile` screen gets a second React and renders "Error". Mobile screens name their components statically |
| The next-auth session and the `/api/protected/graphql` proxy | Every screen, and the lists and cards they are built from |

The boundary is deliberately sharp, and the layout half of it is the load-bearing one:
sharing a layout component between the two UIs means a change made for one silently deforms
the other, in a viewport whoever made the change is not looking at. See
[The mobile UI](mobile-ui.md) for the full picture.

That table is also the shape of the impact question. The left column is where a desktop
change reaches the mobile UI; the right column is where it cannot.

## Changes that usually **do** have mobile impact

- **A GraphQL field the mobile UI reads is changed, renamed or removed.** This is the big
  one, and the only category where a desktop change can break a mobile screen outright. The
  inventory is short enough to check by eye — see below.
- **A new promotion level field type**, or any change to how a promotion level is drawn. The
  mobile build screen and every build card render the level's medal beside its name, through
  the shared `PromotionLevelImage`. A field *type* is the one place where the two UIs share
  logic rather than a primitive: both the desktop promote dialog and the mobile promote sheet
  render a level's declared fields through
  `components/promotionLevels/promotionLevelFields.js`, so adding a type there covers both.
  Adding one to the desktop dialog alone would leave a required field unfillable on a phone,
  and so a promotion level unusable from one.
- **A new admission rule, or a change to how one is drawn.** This is the deployment twin of
  the promotion level field type above. The mobile deploy sheet phrases a rule that refuses a
  build, and the mobile deployment screen draws the rule's own input, using the very components
  under `components/framework/environments-slot-admission-rule/` that the desktop pipeline page
  uses — but named **statically**, in `components/mobile/deployments/admissionRuleComponents.js`,
  because `Dynamic` resolves into the wrong bundler layer under `/mobile`. Adding a rule there
  without adding it to that table is caught by `admissionRuleComponents.test.js`, which reads
  the directory off disk; a rule with a `Check` and no `Summary` still leaves a phone unable to
  say why an environment refuses.
- **A new deployment surface.** The build screen's deploy entry point is gated on
  `slotPipeline/create`; both the build screen and the branch screen read
  `Build.currentDeployments`, and the build screen also reads
  `Build.slotPipelines(status: CANDIDATE)` and `eligibleSlotsForBuild`.
- **A new authorization**, or a change to an existing one, on anything the mobile UI acts on.
  `MobileBuildActions` gates its two entry points off `build/promote` and
  `slotPipeline/create`, read exactly as the desktop UI reads them. A new right gating an
  action the mobile UI already offers is a mobile change too.
- **A new or changed desktop route.** The route map decides what a phone following a link to
  it sees — see [Routes](#routes-adding-a-desktop-page-is-a-mobile-decision) below.
- **A change to a shared display primitive.** `ValidationChip`, `PromotionLevelImage`,
  `TimestampText`, `EntityIcon` and — since #1737 — `WorkflowInstanceStatus`,
  `WorkflowInstanceNodeStatus` and `SlotWorkflowTrigger` all render inside `/mobile` at phone
  width — and, since #1806, `LabelChip`, as the options of the project list's label filter.
  A primitive that grew a desktop-sized affordance, or that started reaching for a
  provider the mobile stack does not have, breaks a mobile screen and not a desktop one.

  `LabelChip` is also the one of them that carries a **desktop link**: it wraps itself in a
  link to `/project-labels/[id]` unless given `link={false}`, which `SelectLabel` does. A chip
  shown on a mobile screen with the link left on would take a phone out of `/mobile` — and,
  once the app is installed as a PWA scoped to that prefix, out of the app.

  That last one has already happened once: `useEventForRefresh` read a context with an empty
  default, and the mobile provider stack has no `EventsContextProvider` — so every promotion
  medal would have thrown and taken a whole mobile screen with it.

## Changes that usually **do not**

- Desktop-only layout, page-bar and table work — including everything in the right-hand
  column above.
- Admin, settings, configuration and reference pages. The mobile UI serves none of them, and
  a phone following a link to one gets the interstitial by design.
- Dashboards and widgets. There is no mobile dashboard.
- The delivery map, the pipeline views and the environments pages.
- Change logs, search and the extension pages. Global search is desktop-only for 5.4.
- Anything under `ontrack-web-core/components/dashboards/`, `.../widgets/`, `.../layouts/`,
  `.../grid/`, `.../charts/`, `.../links/` or `.../views/`. The mobile UI imports from
  `@components/` sparingly, and the table above is the whole list of what it imports —
  a tree that is not in it cannot reach a mobile screen.

"Usually" is doing real work in both lists. They are a starting point for the judgement, not
a decision procedure — a rule that mechanically decided which desktop changes need a mobile
counterpart would be wrong in both directions, exactly as the demo-seed rule says of itself.

## The GraphQL the mobile UI reads

The mobile UI adds **no GraphQL of its own**: every screen reads fields the desktop UI
already had. That is what makes a backend or schema change the most likely way to break it,
and it is also what makes the check cheap — this is the whole list.

| Screen | Reads |
|---|---|
| Home | `projects(favourites: true)`, `branches(favourite: true)` |
| Projects | `paginatedProjects(offset:, size:, name:, labels:)` — `pageItems` and `pageInfo.totalSize`, the latter being the *filtered* total |
| Project | `project(id:)`, `Project.branches(name:, count:, order:)` |
| Branch | `branch(id:)`, `Branch.builds(filter: StandardBuildFilter, size:)` with `withDisplayName` and `withPromotionLevel`, `Branch.promotionLevels` |
| Build | `build(id:)` — `displayName`, `description`, `creation`, `assistedChange`, `branch`, `authorizations`, `promotionRuns(lastPerLevel: true)` with `creation.actor` and `workflowInstances`, `validations(size:)` with its runs' `lastStatus` |
| Build and branch | `Build.currentDeployments` and `Build.slotPipelines(status:)` — asked for twice, aliased, for `CANDIDATE` and for `RUNNING` — in a query of their own |
| Build, deploying | `eligibleSlotsForBuild(buildId:)` — `eligible`, `nonEligibleRules`, `deployable`, `nonDeployableRules`, `pipelineOnlyRules`, `slot`; `startSlotPipeline` |
| Deployment | `slotPipelineById(id:)` — `status`, `slot` with its `authorizations` and its `workflows(trigger:)` (three aliases) each with `slotWorkflowInstanceForPipeline(pipelineId:)`, `admissionRules`, `requiredInputs`, `runAction`, `finishAction`, `errorMessage`, `lastChange`; `updatePipelineData`, `overridePipelineRule`, `startSlotPipelineDeployment`, `finishSlotPipelineDeployment`, `cancelSlotPipeline` |
| Workflow run | `workflowInstance(id:)` — `status`, `finished`, `startTime`, `durationMs`, `triggerData`, `workflow { name nodes }`, `nodesExecutions`; and a narrow second query of the same field while the run is unfinished |
| Account | `user { account { name fullName email } }` and `info { version { display } }`, both through the shared providers rather than a query of its own |
| Favourites | the four `favourite`/`unfavourite` mutations |
| Agent actions (#2305) | `pendingAgentActions`, `approveAgentAction`, `rejectAgentAction`; and, in the header of every screen, `agentActionsSummary` for the badge |

Two things about that list are worth knowing before changing anything on it:

- **`Build.currentDeployments` is asked for separately, deliberately.** It is contributed by
  the environments extension and is *absent from the schema* on an instance without the
  licence, so naming it in the main query would fail validation and take the whole screen
  down. `Build.slotPipelines` comes from the same contributor and rides in the same query, for
  the same reason and with the same isolation. Any future field an extension contributes
  conditionally needs the same treatment — see `useMobileDeployments`.
- **The filter goes to the deployments query too.** Asked for under different terms, the two
  queries are pages of two different lists and the badges silently vanish.
- **`Slot.workflows` and `slotWorkflowInstanceForPipeline` need no split of their own.** The
  environments licence gates field *contributors* like `Build.slotPipelines`, not these types,
  so they ride in the deployment screen's own query. `workflowInstances` is contributed by the
  workflows extension to every project entity and is not licence-gated either.

If your change touches a row of that table, it has mobile impact. If it does not, it very
probably has none — say so and move on.

## Routes: adding a desktop page is a mobile decision

`components/mobile/mobileRoutes.js` is the single source of truth for the split. The
proxy reads it to decide, for a phone, between a mobile screen and the interstitial:

- `mobileEquivalent(pathname)` — the desktop routes that have a mobile screen. Deliberately
  short; a route earns an entry only once the screen behind it exists and does the job.
- `isRedirectExempt(pathname)` — the paths the redirect must not touch at all.
- `describeDesktopRoute(pathname)` — what to call a desktop route in the interstitial, so it
  can name where the user was going.

**A dot in an id is not a file extension.** `LOOKS_LIKE_A_FILE` here and the `matcher` in
`proxy.js` both keep static files out of the redirect, and both ask for a real *extension*
rather than for a dot anywhere: a workflow instance id carries the fractional seconds of its
timestamp, and reading that as a file would have exempted the whole route (#1737). A new id
shape with a dot in it is a change to both.

**Adding a desktop route means deciding what a phone following a link to it should see.** A
route added without an entry silently gets the interstitial. That may well be the right
answer — it usually is — but it should be a choice, and adding a `describeDesktopRoute`
description is what turns a raw path into a sentence the user can read. That is frequently
the entire mobile half of a desktop change, and it takes one line.

## Answering the checklist item

Say it in the same place you say the demo-seed decision — the commit, the issue, the report.
One or two sentences is the expected size:

> *No mobile impact: the change is to the dashboard widget layout, which the mobile UI does
> not serve.*

> *Mobile impact: `Build.validations` grew a required argument, so the mobile build screen's
> query was updated alongside the desktop one.*

> *Mobile impact: the new `/core/config/retention` route has no mobile screen and should not
> have one; it is described in `mobileRoutes.js` so the interstitial names it.*

When there is impact, cover it in `ontrack-web-tests/tests/core/mobile.spec.js`, whose tests
run in a phone browser context.

## See also

- [The mobile UI](mobile-ui.md) — the shell, the redirect, the route map and the screens
- `ontrack-docs/docs/content/mobile/index.md` — the user-facing page, published as *Mobile
  UI*. A change that alters what a user can do from a phone alters that page too
- [Demo seed and reset](../demo-seed.md) — the other half of the Definition of done
