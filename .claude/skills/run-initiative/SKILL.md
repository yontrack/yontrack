---
name: run-initiative
description: Work through every ready-for-agent issue of a Yontrack initiative, optionally restricted to one milestone, in batches — each issue implemented to one commit, a batch (4 issues by default, `batch:N` to change) landed by one push to the issues' base branch (main, or release/5.5 for a 5.x-only fix, cherry-picking 5.5 fixes from main), one CI run per batch, every issue ready and closed. Presents the issue list and the batches for approval before starting. Use when asked to implement, work through, or batch an initiative's issues, or an initiative's issues for a given milestone.
user-invocable: true
---

# /run-initiative — Implement a Whole Initiative, Batch by Batch

Arguments passed: `$ARGUMENTS`

## Settings

```
BATCH_SIZE = 4
```

`BATCH_SIZE` is the most issues one push to `{base}` carries. This line is the only place the
default lives; `$ARGUMENTS` can override it for one run. `1` lands every issue on its own push,
with its own CI run.

## Arguments

Parse `$ARGUMENTS` for:

- **the initiative name** — the part after `initiative: ` in the label, e.g. `mobile-ui`,
  `delivery-map`, `semantic-changelog-ui`. If not provided, list the available initiative labels
  with `gh label list --limit 200 | grep '^initiative:'` and ask which one.
- **an optional milestone** — a milestone title following the name, bare or prefixed:
  `scorecard 6.0`, `scorecard milestone:6.0`, `scorecard --milestone 6.0`. Without one, the whole
  initiative is in scope, whatever the milestones of its issues.
- **an optional batch size** — always prefixed, so that it is never read as a milestone:
  `scorecard batch:2`, `scorecard 6.0 --batch 1`. A positive integer; it replaces `BATCH_SIZE` for
  this run. Anything else: ask.

This skill runs a **long, mostly unattended** chain: the issues are implemented one after the
other, landed on their base branch a **batch** at a time, and each batch is verified against CI
before the next one starts. There is exactly one attended moment — the approval gate in Step 4.
Everything after it runs without checking in.

A **batch** is up to `BATCH_SIZE` issues landed by one push: one commit per issue, one CI run for
all of them. *Landing a batch* and *A red batch* in `docs/agents/issue-lifecycle.md` are the
procedure; this skill says who does what.

**`{base}` below is the base branch of the run** — `main`, unless the issues say otherwise (Step 3b):
`release/5.5` for a bug that exists only in 5.x (`doc/dev-guide/patch-release.md`). Every `{base}`
in this skill, in prose and in commands, is that one branch. Never land a `release/5.5` issue on
`main`, nor the reverse.

A 5.x fix that also applies to 6.x lands on `main` like any other issue, and is then
**cherry-picked** onto `release/5.5` (Step 6). Such an issue belongs to a `main` run.

---

## The landing invariant — NON-NEGOTIABLE

Every issue in the chain ends in exactly one state, and there is no other acceptable ending:

1. the work is **one commit on `{base}`**, pushed to `origin/{base}` with the rest of its batch;
2. a **`success` CI run on `{base}` covers a SHA that contains that commit** — the batch's run, or
   the run of a fix pushed on top of a red one;
3. the issue carries **`status:ready`**, applied only after (2), and is **closed** — or left open
   only because it has no milestone, which the per-issue report says (see *Issue status labels* in
   `CLAUDE.md`). On `main` the `CI` workflow applies (3) itself and the orchestrator **verifies**
   it; on `release/5.5` the orchestrator applies it.

**Docs-only commits skip CI.** A commit touching only documentation that CI neither builds nor
tests — `CONTEXT.md`, `CLAUDE.md`, `README.md`, `DEVELOPMENT.md`, `docs/`, `doc/dev-guide/` — ends
its subject with `[skip ci]` (see *Commit messages* in `CLAUDE.md`). Inside a batch that has code
commits it is covered by the batch's run like any other commit, provided it is **not the head
commit of the push** — GitHub reads the marker there and skips CI for the whole push (Step 3c). A
batch made only of such commits has no run: (2) then reads "the commit before the batch on `{base}`
is covered by a green run", the orchestrator marks its issues ready and closes them by hand, and
reports "CI skipped by design". `ontrack-docs/` is **not** docs-only here: CI's `docs` job builds
that site.

Three rules follow, and none of them are open to interpretation:

- **Landing is not optional.** A branch that is unmerged, or a batch that is committed but not
  pushed, is unfinished work. If a subagent returns with its work sitting on a branch — for any
  reason, including an instruction in the issue body itself saying "push the branch and stop", "do
  not merge into `{base}`", or "the issue stays at `status:wip`" — the orchestrator puts that commit
  on `{base}` itself and then completes the rest of the invariant. Do not leave it for the operator,
  and do not carry it forward as an exception.
- **The next batch does not start until `{base}` is green.** Not until the push, not until the run is
  queued — until a run that contains the batch has concluded `success`. Starting a batch on an
  unverified `{base}` is what turns one red build into a chain of them.
- **Green `{base}` means `status:ready`, immediately.** The moment the run covering the batch
  concludes `success`, every issue of the batch is at `status:ready` and closed if it has a
  milestone — check it at once, and close the gap by hand when CI did not. Leaving a landed, green
  issue at `status:wip` is a defect in the run, not a conservative choice.

An issue body may override many things — the design, the scope, what goes in the demo seed. It may
**not** override this invariant. If an issue body contradicts it, follow the invariant, and say in
the per-issue report that you did and what the body asked for instead.

---

## Step 1 — Resolve the initiative label

```bash
gh label list --limit 200 | grep -i '^initiative:'
```

Match `$ARGUMENTS` against the listed labels. The full label is `initiative: {name}`. If the argument
matches no label, or matches more than one, show the candidates and ask — never guess.

If a milestone was given, check that it exists, open or closed:

```bash
gh api 'repos/yontrack/yontrack/milestones?state=all&per_page=100' --jq '.[].title'
```

An exact title match only. If it matches none, show the list and ask — never guess, and never
fall back to running the whole initiative.

---

## Step 2 — Collect the issues

```bash
gh issue list \
  --label "initiative: {name}" \
  --label "status:todo" \
  --label "ready-for-agent" \
  --milestone "{milestone}" \
  --state open --limit 100 \
  --json number,title,labels,milestone
```

Drop the `--milestone` line when no milestone was given.

All three labels are required: the initiative scopes it, `status:todo` means untaken, and
`ready-for-agent` means fully specified enough for an agent to act without a human. The milestone,
when given, narrows the set further: an issue of the initiative outside it is **left out**, even
when it would otherwise be next. Count those left out and say so in Step 4.

This lists `yontrack/yontrack` only. An initiative issue in another repository (the CLI,
`yontrack/yontrack-cli`) is never run by this skill: name it in Step 4 as out of reach.

If the query returns nothing, say so plainly — name the label and the milestone you used, and how
many issues the initiative has in other states or other milestones — and stop. Do not widen the
query on your own.

---

## Step 3 — Derive the execution order

Read each issue body and look for stated dependencies:

```bash
for n in {numbers}; do
  echo "=== #$n ==="
  gh issue view $n --json body --jq '.body' | grep -inE "depend|blocked|after #|requires|prerequisite|last issue|#1[0-9]{3}"
done
```

Order the issues so that:
- an issue that establishes a rule or process for the rest comes first
- an issue naming another as a prerequisite comes after it
- an issue that declares itself last in the initiative goes last
- tests-and-documentation issues come after the features they cover
- independent, cheap issues fill the early slots

State the reason for each ordering decision in Step 4 — the operator is approving the order as much as
the list.

An issue depending on one **left out by the milestone** — or on one not yet `status:ready` in
another repository — keeps its place in the order only if that dependency is already closed or
`status:ready`. Otherwise it is blocked: say so in Step 4 and propose dropping it.

---

## Step 3b — Resolve the base branch

Each issue body states where it lands on a `**Base branch:**` line — e.g.
``**Base branch:** `main`, cherry-pick to `release/5.5` ``. Read it for every issue:

```bash
for n in {numbers}; do
  echo "#$n: $(gh issue view $n --json body --jq '.body' | grep -m1 -i 'base branch')"
done
```

- A body with no such line lands on `main`. In milestone `5.5`, it is also cherry-picked to
  `release/5.5`, as if it said so.
- `main, cherry-pick to release/5.5` lands on `main`: `{base}` is `main`, and the issue is flagged
  for the cherry-pick in Step 4 and in its brief.
- **Every issue of the run must share one base.** When they do not, the run cannot go ahead as
  one chain: show the split in Step 4 and let the operator pick one base — typically by narrowing
  to a milestone — rather than guessing.
- A body whose base is conditional (e.g. "`main` — once 6.0 has become `main`") is **not
  runnable** while the condition does not hold: flag it in Step 4 and leave it out.
- Confirm `origin/{base}` exists (`git ls-remote --heads origin {base}`, sandbox disabled).

From here on, `{base}` is that branch.

---

## Step 3c — Plan the batches

Cut the ordered list into consecutive batches, without reordering across a dependency. A batch
closes when any of these holds:

- it holds `BATCH_SIZE` issues;
- the list is exhausted;
- the next issue is **risky** — it then lands as a batch of its own: the batch before it is closed
  first, and nothing is added after it.

An issue is **risky** when a red run would be hard to pin on it among others, or when later issues
would be built on something unproven. Judge from the body, and say why in Step 4:

- it adds a Flyway migration;
- it changes the build — Gradle scripts, `buildSrc/`, `compose/`, a dependency or toolchain version;
- it is wide-reaching — a signature or behaviour change in `ontrack-model`, `ontrack-extension-api`
  or another module many depend on, a refactor across many modules, a shared frontend provider;
- it sets a rule or process that the issues after it must follow.

The judgement is made again on the real change: when a subagent returns a commit that turned out
risky by these criteria, close the batch right after it (Step 6).

**A `[skip ci]` commit never heads a push that carries code commits.** When a docs-only issue would
be the last of a batch that has code commits, move it earlier in that batch if no dependency
forbids it; otherwise close the batch before it, and it opens the next one.

---

## Step 4 — Submit for approval — STOP HERE

Present the work as a table, then **wait**. Do not create a branch, edit a label, or launch anything
until the operator has approved.

| Batch | # | Title | Labels |
|-------|---|-------|--------|
| 1 | 1728 | Process: UI changes must account for the mobile UI | initiative: mobile-ui, status:todo, ready-for-agent |

Alongside the table give:
- the proposed order, with the one-line reason for each position
- the batches — the `BATCH_SIZE` in effect and where it came from (the default or the argument),
  and the reason for every batch closed early: which issue was judged risky and why, or which
  docs-only commit was moved
- the estimated cost — issue count × implementation, plus **batch count** × the current `{base}` CI
  duration, which you can read from
  `gh run list --workflow=ci.yml --branch {base} --limit 5 --json createdAt,updatedAt`
- the milestone used, if any, and the base branch `{base}` every issue will land on, and which
  issues are also cherry-picked to `release/5.5`
- anything that looks off: an issue in the set that is not really part of the initiative's theme, one
  carrying `priority:high`, one whose body is thin despite the `ready-for-agent` label
- the issues left out: outside the milestone, in another repository, blocked, or with a base
  branch that is not `{base}`

Then ask for approval, and accept any of these answers:
- approve the whole list as ordered and batched
- approve a **subset** — drop the issues the operator names, keep the rest in the same relative
  order, and cut the batches again
- approve with a **different order** or a **different batch size** — use theirs, and say so if it
  breaks a stated dependency
- reject — stop, having changed nothing

---

## Step 5 — Pre-flight, once, after approval

- Confirm you are in the main checkout and **not** in a git worktree (`git rev-parse --git-dir`) — the
  project skills this chain depends on only load from the main checkout. Do not create a worktree.
- Confirm the working tree is clean, that the checkout is on `{base}`, and that `{base}` is up to date
  with `origin/{base}`. The main checkout may well sit on `release/5.5` while a run targets `main`, or
  the reverse: switch it only if it is clean and no other session is live in it.
- Confirm `{base}` is green before building on it: the newest `CI` push run on `{base}` that has
  concluded is a `success` (`gh run list --workflow=ci.yml --branch {base} --event push --limit 5
  --json headSha,status,conclusion`). A red `{base}` is reported, not built upon.
- Check with `ListAgents` whether another session is live in this checkout. A chain of commits and
  pushes to `{base}` will collide with concurrent work — report what you found before continuing.

---

## Step 6 — The loop — one batch at a time, one subagent per issue

For each batch, in order:

### 6.1 — Start from a fresh, green `{base}`

`git fetch origin {base}` (sandbox disabled), and confirm `{base}` and `origin/{base}` are the same
SHA and the working tree is clean. That SHA is the **batch base**: keep it — it is what the batch's
commits are listed and bisected against.

### 6.2 — Build the batch, strictly sequentially

For each issue of the batch, in order:

1. Launch **one background subagent** with the brief in Step 7, giving it the current SHA of the
   local `{base}` — the batch base plus the batch's earlier commits. Never two at once: they share
   one working tree and one branch.
2. Wait for its report.
3. **Verify its claims yourself.** A subagent reporting success is not evidence of success:
    - `git log --format='%h %s' {batch-base}..{base}` — exactly one more commit, its subject
      starting with `#{number} `, on top of the batch's earlier ones
    - `git status --short` is empty, and the subagent's branch is gone
    - `gh issue view {number} --json labels` — the issue is at `status:wip`
    - nothing was pushed: `git rev-parse origin/{base}` is unchanged
4. **Close any gap yourself**: work left on a branch is squashed to one commit and fast-forwarded
   onto the local `{base}`; an issue not at `status:wip` is moved there.
5. **Judge the commit again** against the risky criteria of Step 3c (`git show --stat {base}`). If
   it turned out risky, close the batch here: the issues planned after it move to the next batch.

Nothing is pushed between the issues of a batch. `{base}` is deliberately ahead of `origin/{base}`
until the batch is pushed.

### 6.3 — Test the batch, then push it once

*Landing a batch* in `docs/agents/issue-lifecycle.md` has the commands.

1. **Run the tests of the modules the batch touched** — unit and integration for each touched
   Gradle module, the UI tests when `ontrack-web-core/` or `ontrack-web-tests/` changed. A failure
   is fixed now, in a `#{number} …` commit for the issue that caused it, and the tests run again. A
   red run costs a full CI cycle and blocks the whole batch; this step is what keeps it rare.
2. `git fetch origin {base}` (sandbox disabled). If `origin/{base}` moved since the batch base,
   rebase the batch onto it — `git rebase origin/{base}`, never a merge commit — and run the tests
   again. A conflict that is not mechanically resolvable is a halt (Step 8).
3. Check the push: `git log --format='%h %s' origin/{base}..{base}` lists the batch's commits and
   nothing else, the head commit does not carry `[skip ci]` unless the whole batch is docs-only,
   and every issue of the batch is at `status:wip` — on `main`, CI marks ready only what it finds
   there.
4. `git push origin {base}` (sandbox disabled). One push for the batch.

### 6.4 — Wait for the batch's run

```bash
gh run list --workflow=ci.yml --branch {base} --commit "$(git rev-parse {base})" \
  --json databaseId,headSha,status,conclusion,url
gh run watch <run-id> --exit-status
```

Run the watch in the background so the operator can still reach you. Wait it out — about 20
minutes; nothing else starts meanwhile. A batch made only of `[skip ci]` commits has no run: go
straight to 6.5, by hand.

**Red?** Nothing in the batch is ready. Follow *A red batch* in `docs/agents/issue-lifecycle.md`:
read the failed jobs, find the culprit locally — run the failing tests, bisect across
`{batch-base}..{base}` when the failure does not name its issue — fix forward in a commit prefixed
with the **culprit issue's** number, run the 6.3 tests, push, and wait again. The fix's green run
contains the whole batch and covers every issue of it. No new batch starts on a red `{base}`.

### 6.5 — See every issue of the batch ready

On a green run, for each issue of the batch:

- `git merge-base --is-ancestor <issue commit> <run headSha>` — the run really contains the commit
- `gh issue view {number} --json labels,state,milestone` — `status:ready`, and closed unless it has
  no milestone

**On `main`, the last job of the green run has done it** (*Who marks an issue ready* in
`docs/agents/issue-lifecycle.md`): this is a verification. Close a gap by hand, and say in the
issue's line that CI did not act:

- **still `status:wip`?**
  `gh issue edit {number} --add-label "status:ready" --remove-label "status:wip"`
- **ready, with a milestone, but still open?**
  `gh issue close {number} --reason completed --comment "Merged into \`{base}\`, ships with <milestone>."`

**On `release/5.5`, and for a docs-only batch, those two commands are the procedure** — no job does
it for you. An issue with **no milestone** stays open at `status:ready`, on either branch — never
guess a milestone — and its line says so.

### 6.6 — Cherry-pick the flagged issues

For a batch with issues flagged for `release/5.5`, once the `main` run is green: cherry-pick their
commits — and any fix-forward commit of theirs — onto `release/5.5` in batch order, push once, and
wait for a green `release/5.5` run that contains them. `/fix-issue` Step 6 has the commands; use
one `git cherry-pick -x` per commit.

- `release/5.5` takes **no Flyway migration** (`doc/dev-guide/patch-release.md`, rule 5): a fix
  that needs one is not cherry-picked — halt.
- On green, comment each issue: `gh issue comment {number} --body "Cherry-picked to \`release/5.5\`."`
- A cherry-pick that does not apply cleanly, or a red `release/5.5` run, is a halt: reopen the
  issues concerned and move them back to `status:wip` — CI closed them when `main` went green.

### 6.7 — Report, then the next batch

One line per issue to the operator — commit, run URL, status, who applied it — then start the next
batch at 6.1.

Do not check in with the operator between issues or between batches. That is what the Step 4 gate
bought. Closing an invariant gap is not a check-in — do it, report it in the one line, and continue.

**A subagent may still be holding the shared working tree.** The whole chain runs in one checkout, so
never `git checkout`, `git merge` or `git rebase` in the working tree while a subagent is live — you
would yank the tree out from under it. Ref-level operations (`git fetch`, `git update-ref`) touch no
files and are always safe. The rebase of 6.3 happens between subagents, never under one.

---

## Step 7 — The per-issue subagent brief

Give every subagent all of this:

- Work in this checkout. Do **not** create a git worktree.
- **You implement one issue of a batch and stop at one local commit on `{base}`.** You do not
  push, you do not wait for CI, and you do not mark the issue ready: the orchestrator lands the
  batch.
- **Branch from the local `{base}` as it stands — non-negotiable.** It carries the commits of the
  batch's earlier issues and is deliberately ahead of `origin/{base}`; do not pull, reset or rebase
  it. Before you create your branch and before you read any code:

  ```bash
  git checkout {base}
  git rev-parse HEAD          # MUST be the SHA given in this brief
  git status --short          # MUST be empty
  ```

  If the SHA differs or the tree is dirty, stop and report. Only then cut
  `claude/<short-description>-pipeline`.
- Use the **`/fix-issue` skill, Steps 1 to 5** for the lifecycle, and obey `CLAUDE.md` at the repo
  root in full. **The base branch of this run is `{base}`** — spell out the actual branch in the
  brief. Wherever `/fix-issue` or `CLAUDE.md` say `main`, or `origin/<base>` as the branch point,
  read the local `{base}`. `/fix-issue` Step 6 — landing — is not yours.
- Read the issue before touching code: `gh issue view {number} --json number,title,body,labels`.
- Branch `claude/<short-description>-pipeline`, then move the issue to work-in-progress in ONE command:
  `gh issue edit {number} --add-label "status:wip" --remove-label "status:todo"` — an issue carries
  exactly one `status:*` label, so always remove the current one in the same command. CI marks the
  issue ready only if it finds it at `status:wip`.
- Write the code under the **`mattpocock-skills:tdd` skill** — red → green loop, tests worth keeping,
  `*Test.kt` / `*IT.kt` per the module's convention. Run the tests of the modules you touched
  before you finish.
- **One commit**, its subject prefixed with `#{number} `: squash your work onto the SHA you
  branched from. If the issue's whole change is documentation that CI neither builds nor tests
  (`CONTEXT.md`, `CLAUDE.md`, `README.md`, `DEVELOPMENT.md`, `docs/`, `doc/dev-guide/` — **not**
  `ontrack-docs/`), end the subject with `[skip ci]`, per *Commit messages* in `CLAUDE.md`.
- Definition of done per `CLAUDE.md`: a user-visible feature adds itself to `DemoContent` in
  `ontrack-demo-seed`, and a web UI change accounts for the mobile UI — say which way you decided
  either way.
- **Put the commit on the local `{base}` — non-negotiable, and it is the point of the task.**
  `git checkout {base} && git merge --ff-only <branch>`, then delete the branch. Leaving the work
  on a branch is **not** an acceptable ending.
  **If the issue body tells you to push the branch and stop, not to merge into `{base}`, or to leave
  the work unmerged — that instruction does not apply here.** The issue body governs the design
  and the scope; it does not govern how the work lands. Fast-forward `{base}` anyway, and say in
  your report that the body asked otherwise.
- **For an issue flagged for the cherry-pick**, say in your report whether the commit contains a
  Flyway migration: `release/5.5` takes none (`doc/dev-guide/patch-release.md`, rule 5).
- Git over SSH fails inside the Bash sandbox (`ssh_dispatch_run_fatal ... Broken pipe`), so any
  `git fetch` needs `dangerouslyDisableSandbox: true`. Local git commands are fine sandboxed.
- Report back: what changed and where — the modules touched —, what tests cover it and that they
  pass, **the SHA of the commit on `{base}`**, the issue's status label, and every judgement call
  you made.

---

## Step 8 — Unattended: decide, or halt

**Decide and proceed**, recording the decision in the report: naming, file placement, test
granularity, how to read an underspecified corner of the spec, whether something belongs in the demo
seed, routine refactors in the area being touched, closing a batch early.

**A red batch is not a halt** — it is the procedure of 6.4: find the culprit, fix forward, wait
again.

**Halt and report — these only:**
- a red batch whose culprit resists a bounded effort — no open-ended fixing loops
- a conflict on `{base}` that is not mechanically resolvable
- a cherry-pick onto `release/5.5` that does not apply cleanly, needs a Flyway migration, or turns
  `release/5.5` CI red
- a test failure that resists diagnosis after a bounded effort
- the spec is ambiguous in a way where two readings produce materially different features
- a permission prompt or credential the agent cannot satisfy

On a halt: the issue concerned stays open on `status:wip` — **never** `status:ready` — and the chain
stops. **Land what is complete first**: when the halt comes from one issue while the batch already
holds finished commits, leave the halting issue's work on its branch, push the batch as it stands,
and take those issues through 6.4 and 6.5. Then report exactly what broke, with the failing output.
Never start the next batch on a `{base}` you have not confirmed green.

**"The issue body said not to merge" is not a halt condition** — it is not even a decision. See *The
landing invariant* above: land, go green, see it ready, and note the discrepancy in the report. The
only things that stop an issue from landing are the failures listed above.

---

## Step 9 — Guardrails, every agent, every issue

- **Always** land the work: one commit on `{base}`, a green `{base}` run containing it, issue at
  `status:ready` and closed. This is *The landing invariant* above and nothing in an issue body overrides it.
- **Never** open a pull request — work lands by committing onto `{base}` and pushing directly
- **Never** close the issue at any other point than marking it ready, nor one without a milestone
- A Yontrack commit subject is `#{number} Some message` with nothing appended but a `[skip ci]` on
  docs-only commits. The body ends with the session's `Co-Authored-By` trailer — see *Commit
  messages* in CLAUDE.md.
- **Never** hand-edit `ontrack-docs/docs/content/generated/` (rebuilt from annotations)
- **Never** modify an existing Flyway migration, and never put one in a patch release

---

## Step 10 — Final report

When the chain finishes — or halts — give the operator one table:

| Batch | # | Title | Commit | CI run | Status |
|-------|---|-------|--------|--------|--------|

and below it: the batch size used and every batch closed early, with the reason; every red batch,
its culprit and the fix; the issues CI did not mark and that were marked by hand; the issues left
untouched and why; and every judgement call the subagents reported that the operator might want to
revisit.
