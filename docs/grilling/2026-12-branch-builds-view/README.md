# Branch builds view — proposals and their grilling

Proposals for the branch builds view (the build matrix of the branch page: promotions and validation stamps per
build), from a review of the page. Initiative `initiative: branch-builds-view`. Each issue started as the proposal as it
stood; its grilling session rewrote it into a spec, which overrides its mockup where they differ. The *Status* column
says where each one is (as of 2026-12-23): **done** (merged), **specified** (grilled, ready for an agent) or **to
grill**.

## Proposals and mockups

Each mockup is static HTML: download it and open it in a browser. Only its own proposal is drawn; the rest of the page
is as it was in the screenshot underneath, taken on an older version of the branch page (before the not-granted
medals of #2113). All data is illustrative. `?shot=<state>` renders a fixed state at full size, for screenshots; the
states are listed at the top of each file.

| #  | Issue | Status    | Proposal                                                     | Mockup                                                                         |
|----|-------|-----------|--------------------------------------------------------------|--------------------------------------------------------------------------------|
| 0  | #2277 | done      | One hover card per validation cell, built from sections      | [`00-validation-cell-card.html`](00-validation-cell-card.html)                 |
| 1  | #2278 | done      | Continuous validation stamps: history badges and run history | [`01-continuous-validation-stamp.html`](01-continuous-validation-stamp.html)   |
| 3  | #2279 | done      | The data of a validation run summarised on hover             | [`03-run-data-hover.html`](03-run-data-hover.html)                             |
| 3  | #2279 | done      | Run data types: inline and card forms, the reference design  | [`03-run-data-types.html`](03-run-data-types.html)                             |
| 4  | #2280 | done      | Failed vs missing promotions                                 | [`04-failed-vs-missing-promotions.html`](04-failed-vs-missing-promotions.html) |
| 5  | #2281 | done      | Change log of one build since a reference build              | [`05-change-log-single-build.html`](05-change-log-single-build.html)           |
| 6  | #2282 | done      | Select a build by clicking its row                           | [`06-row-click-selection.html`](06-row-click-selection.html)                   |
| 7  | #2283 | done      | In-flight, stuck and superseded validations                  | [`07-in-flight-stuck-superseded.html`](07-in-flight-stuck-superseded.html)     |
| 8  | #2284 | done      | Validations that only run on a schedule, such as nightly     | [`08-nightly-only-validations.html`](08-nightly-only-validations.html)         |

There is no proposal 2: the run history card was first proposed apart, then merged into proposal 1, and the other
numbers were kept.

## How the proposals overlap

- **The hover card of a validation cell.** #2278 (History), #2279 (Run data), #2283 and #2284 (State) all put content
  in it, and they can apply to the same cell. #2277 defines one card built from sections and blocks the four of them.
- **The popover of a promotion that is not granted.** It exists since #2113. #2280 (failed or missing), #2283 (pending,
  blocked, superseded) and #2284 (scheduled, superseded) add states to it; one state is shown by precedence (failed >
  superseded > blocked > scheduled > pending > missing), owned by #2280.
- **#2283 and #2284.** Both say what a validation that has not reported means for a build. Settled in #2283's
  grilling: #2283 owns the list of expected validations (promotion requirements and history), in flight and stuck,
  and the `PENDING` and `BLOCKED` promotion states. There, superseded is only the rule that ends tracking, with no
  visible state. #2284 owns the visible superseded state and its `SUPERSEDED` value, as well as the rule that a
  scheduled-only stamp is never in flight or stuck by #2283's rules. The promotion precedence (failed >
  superseded > blocked > scheduled > pending > missing) is owned by #2280. Settled in #2284's grilling: "nightly" is
  the generic **scheduled** (`runsOn = LATEST_BUILD` on #2278's validation schedule property), and #2284 extends
  #2283's service, so it is blocked by #2283 (#2283's grilling had it independent). Its own "late" state, for a
  scheduled run that never reports, is `STUCK` with a reason of its own.
- **Follow-ups of #2283**: #2291 (a "started" signal from pipelines) is done — its in-flight state became `RUNNING`
  (started) and `WAITING` (not started). #2292 (an explicit timeout on a stamp) is specified: a property of its own
  (alias `timeout`), always overriding the learned limits, also the late limit of #2284, without the 15 min floor. #2293
  (a `validation_stuck` event) is specified: one CLUSTER job every 5 min reusing #2283's computation on branches
  active in the last 7 days, one event type for the three stuck reasons (#2284's missed scheduled run included), fired
  once per build × stamp and re-armed by a newer run or start, only within 24 h of becoming stuck, no recovery event.
- **Follow-up of #2284**: #2294 (a visible superseded state for #2283's other expected validations) is specified:
  a stamp expected by promotion or by history, with no run on the build and a run on a newer build (whatever its
  status, a start notwithstanding), is `SUPERSEDED` with #2284's glyph, naming the nearest newer build with a run,
  and makes a promotion requiring it `SUPERSEDED` rather than `MISSING`. Same reach as #2284: the 40 tracked builds.
- **#2281 and #2282.** The change log of one build starts from a selected build; clicking the row makes selecting it
  easier. Independent otherwise.
