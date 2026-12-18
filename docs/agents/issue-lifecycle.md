# Issue lifecycle

The `status:*` labels an issue goes through, the `gh` commands that move it, how to check that a
green build covers an issue before calling it ready, and how several issues land as one batch.
`CLAUDE.md` carries the summary and the hard rules; this is the detail behind them.

These labels are the issue *lifecycle*; they are distinct from the triage labels in
[`triage-labels.md`](triage-labels.md) and must never be substituted for them.

## Status labels

Issues carry exactly one `status:*` label at a time. The five the agent workflow drives are:

| Label             | When to apply                                                              | Issue  |
|-------------------|----------------------------------------------------------------------------|--------|
| `status:tospec`   | The issue is being specified — a grilling session has started on it        | open   |
| `status:todo`     | The spec is settled and the issue is ready to be picked up                 | open   |
| `status:wip`      | Work has started on the issue (right after creating the branch)            | open   |
| `status:ready`    | On the base branch **and** covered by a green CI run there — not released  | closed |
| `status:released` | The milestone has shipped — applied by `/release-milestone`, not by hand   | closed |

Apply them with `gh`, always removing the previous status label in the same command:

```bash
# Starting to specify an issue (see *Specifying an issue* below)
gh issue edit <number> --add-label "status:tospec" --remove-label "status:todo"

# The spec is settled
gh issue edit <number> --add-label "status:todo" --remove-label "status:tospec" --add-label "ready-for-agent"

# Starting work (check the issue's actual label first)
gh issue edit <number> --add-label "status:wip" --remove-label "status:todo"

# Marking ready by hand, once a green run covers the commit (see *Who marks an issue ready*):
# check the milestone, then mark ready and close
gh issue view <number> --json milestone --jq '.milestone.title'
gh issue edit <number> --add-label "status:ready" --remove-label "status:wip"
gh issue close <number> --reason completed --comment "Merged into \`<base>\`, ships with <milestone>."
```

An issue must be at `status:wip` **before its commit is pushed**: on `main` it is CI that marks it
ready, and CI only touches an open issue carrying `status:wip`.

`ready-for-agent` is **not** a status label and is not exclusive with them: it says the issue
is specified well enough to be handed to an agent, and it travels with the issue from
`status:todo` onwards rather than being swapped out.

## A ready issue is closed

Open means there is still work to do; a change waiting for its release is not work, and keeping it
open buried the real backlog under finished issues. What says it has not shipped yet is the
`status:ready` label **and the milestone** — `/release-milestone` finds it by both, swaps
`status:ready` for `status:released` and comments the version it shipped in. So:

- **Check the milestone before closing.** A closed `status:ready` issue with no milestone drops out of
  every release query and is never marked released. If the issue has none, apply `status:ready`,
  leave it **open**, and say so — Damien sets the milestone and closes it. Never guess a milestone.
- Close with the default reason (`completed`), never `not planned`, and name the base branch
  (`main`, or `release/5.5` for a 5.x-only fix) and the milestone in the comment. A cherry-pick to
  `release/5.5` gets a comment of its own, once it is green there.
- A ready issue that turns out not to work is **reopened** and moved back to `status:wip`, in the
  same step: `gh issue reopen <number>`, then the `status:wip` edit.

## Checking the build

**The rule: an issue is ready when a `success` run of the `CI` workflow
(`.github/workflows/ci.yml`) on the base branch covers a SHA that contains the issue's commit.**
That is the run of the pushed SHA, or of any later one — which is how one run covers every issue of
a batch, and how a later green run covers a `[skip ci]` commit or the commits of a red run.
"Contains" is checked, never assumed: a green run at the top of the list proves nothing about a
commit it does not contain.

After a push, wait for the run of the pushed SHA:

```bash
# Match on the SHA, never on "the latest run": runs on main go in parallel (ADR 0014), so another
# session's newer run can finish first.
gh run list --workflow=ci.yml --branch <base> --commit "$(git rev-parse HEAD)" \
  --json databaseId,headSha,status,conclusion,url

# Block until it finishes; a non-zero exit is a red run
gh run watch <run-id> --exit-status
```

To find the green run that contains a commit — an earlier commit of a batch, a `[skip ci]` commit,
or a commit whose own run was red:

```bash
git fetch origin            # outside the sandbox: the runs' SHAs must be known locally
commit=<sha of the issue's commit on the base branch>
gh run list --workflow=ci.yml --branch <base> --event push --status success --limit 20 \
  --json databaseId,headSha,url --jq '.[] | "\(.databaseId) \(.headSha) \(.url)"' |
  while read -r id sha url; do
    git merge-base --is-ancestor "$commit" "$sha" 2>/dev/null && echo "$id $sha $url"
  done | tail -1
```

It prints the first green run to have covered the commit — id, head SHA, URL — and nothing when no
green run contains it yet. `git merge-base --is-ancestor <commit> <headSha>` alone (exit `0` =
contained) answers the question for one run.

If the run is red, every issue it covers stays at `status:wip`: report the failure and fix it
before moving on (*A red batch* below). If the build is still running and waiting is impractical,
say so explicitly — never apply `status:ready` on an unverified build.

## Who marks an issue ready

**On `main`, CI does.** The last job of a fully green push run of `CI` on `main` — `issues-ready`,
"Issues ready", described in `doc/dev-guide/ci-issues-ready.md` — walks the
commits since the previous green run, reads the `#<number>` at the start of each subject, and for
each of those issues that is open at `status:wip` swaps the label for `status:ready` — closing the
issue when it has a milestone, leaving it open with a comment when it has none. The agent's part:

1. the issue is at `status:wip` before the push, and every commit subject starts with `#<number> `;
2. wait for the green run that contains the commit (*Checking the build*);
3. **verify** the job acted — `status:ready`, and `CLOSED` unless there is no milestone:

   ```bash
   gh issue view <number> --json state,milestone,labels \
     --jq '[.state, .milestone.title, (.labels[].name | select(startswith("status:")))]'
   ```

4. only if it did not act, run the by-hand commands of *Status labels* — and say in the report
   that the job did not act, with the run URL.

**By hand** — the same commands, with the milestone check — in three cases:

- **`release/5.5`**: its `ci.yml` has no such job. The rule is the same — a green `release/5.5` run
  that contains the commit.
- **A docs-only `[skip ci]` push** (see *Commit messages* in `CLAUDE.md`): it has no run of its
  own, and the next green run on `main` picks its commits up. When no such run is about to follow
  — nothing else is being pushed — mark it by hand once its commit is on the base branch and the
  commit before it there is covered by a green run, and say that CI was skipped by design.
- **The fallback** of step 4.

**A fix cherry-picked to `release/5.5`** is marked ready and closed by CI when its `main` run is
green, before the cherry-pick: the cherry-pick follows at once (`/fix-issue` Step 6), and its
result goes on the issue as a comment — "Cherry-picked to `release/5.5`." If it does not apply, or
turns `release/5.5` red, reopen the issue and move it back to `status:wip` (*A ready issue is
closed*).

## Landing a batch

A **batch** is several issues landed by one push: one commit per issue, each subject starting with
its own `#<number>`, in the order the issues were implemented, and **one CI run** — that of the
last commit — for all of them. The commits before it get no run and no Yontrack build of their
own; that is accepted. `/run-initiative` lands this way; `/fix-issue` lands one issue per push,
which is a batch of one.

1. **Build the batch locally.** Each issue follows the usual lifecycle — branch, `status:wip`,
   tests first, demo and mobile decisions — up to a single commit on the local base branch. Nothing
   is pushed between issues.
2. **Test before the push.** Run the unit and integration tests of every module the batch touched,
   and the UI tests when the frontend changed:

   ```bash
   git diff --name-only origin/<base>..HEAD | cut -d/ -f1 | sort -u    # the touched modules
   ./gradlew :<module>:test :<module>:integrationTest                  # for each Gradle module
   ./gradlew uiTest                                # when ontrack-web-core/ or ontrack-web-tests/ changed
   ```

   A failure is fixed before anything is pushed, in a `#<number> …` commit of the issue that
   caused it.
3. **Push once**, `git push origin <base>`, with every issue of the batch at `status:wip`. The head
   commit of the push must not carry `[skip ci]` when the batch has code commits: GitHub reads the
   marker on the head commit and skips CI for the whole push.
4. **Wait for that one run**, then check each issue of the batch (*Who marks an issue ready*).
5. **Cherry-picks to `release/5.5`** come after the batch's `main` run is green: cherry-pick the
   flagged commits in batch order, push `release/5.5` once, and wait for its run.

No batch starts on a base that is not green: the next issue is branched only once the run of the
previous batch has concluded `success`.

## A red batch

A red run means **nothing in the batch is ready**, whichever commit broke it.

1. **Read the failure**: `gh run view <run-id> --log-failed` (and `--json jobs` for the list of
   failed jobs).
2. **Find the culprit locally.** Run the failing tests on the batch's head. When the failure does
   not name its issue, bisect across the batch's commits — the last green SHA is the base the batch
   was built on:

   ```bash
   git log --reverse --format='%h %s' <last green sha>..origin/<base>     # the batch's commits
   git bisect start origin/<base> <last green sha>
   git bisect run ./gradlew :<module>:test --tests '<failing test>'
   git bisect reset
   ```

3. **Fix forward**, in a new commit whose subject starts with the **culprit issue's** number
   (`#<culprit> Fix …`), run the pre-push tests again, push, and wait for the new run. The pushed
   commits stay as they are.
4. **That green run covers the whole batch** — it contains every commit of it — so each issue
   becomes ready by the usual path. A fix-forward commit of an issue flagged for `release/5.5` is
   cherry-picked along with the issue's commit.

A failure that is not the batch's doing (a flaky job, an outage) is re-run with
`gh run rerun <run-id> --failed`, and said so in the report. A culprit that resists a bounded
effort is reported and left at `status:wip` with the rest of the batch — the next batch waits for
a green base.

## Specifying an issue

An issue whose body is a placeholder — "to be specified", an open question, a scope left
undecided — is specified through a **grilling session** (`/grilling`, or `/grill-me`), not by
writing a plausible spec in one pass. The session interviews Damien round by round until every
branch of the decision tree has been visited, and the outcome is a rewritten issue body.

Two label moves bracket it, and they are the agent's job, not Damien's:

1. **At the start**, before the first round of questions, set `status:tospec` if the issue does
   not already carry it. It is what tells anyone else looking at the board that the issue is
   being decided right now and is not free to pick up.
2. **When the rewritten body is published**, move `status:tospec` → `status:todo` and add
   `ready-for-agent`, in one command.

Neither move happens for a grilling session that is not about a GitHub issue — grilling a
design, a migration plan or an approach touches no labels.

Two rules carry over from the rest of the workflow and are worth repeating because a spec session
is where they are easiest to forget:

- **Never** close the issue, and never start implementing during the session. Specifying and
  building are separate; the session ends at a published body.
- A decision that depends on another issue is recorded as a **native GitHub dependency**, not
  only as prose — [`issue-tracker.md`](issue-tracker.md) has the incantation, including that it
  takes the blocker's numeric database id. Keep the prose line too: the relationship is the
  machine-readable half, and the sentence is the one an agent picking up the issue reads.
