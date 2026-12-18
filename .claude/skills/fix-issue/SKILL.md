---
name: fix-issue
description: Pick a GitHub issue, create a correctly-named branch (claude/<short-description>-pipeline), implement the fix, and summarise the changes. Use when asked to fix or work on a GitHub issue.
user-invocable: true
allowed-tools:
  - Bash(gh issue view:*)
  - Bash(gh issue list:*)
  - Bash(gh issue edit:*)
  - Bash(gh run list:*)
  - Bash(gh run view:*)
  - Bash(gh run watch:*)
  - Bash(git checkout:*)
  - Bash(git branch:*)
---

# /fix-issue — Fix a GitHub Issue

Arguments passed: `$ARGUMENTS`

Parse `$ARGUMENTS` for an issue number. If not provided, ask the user for one, or offer to list open issues with `gh issue list`.

---

## Step 1 — Fetch issue details

```bash
gh issue view {number} --json number,title,body,labels
```

Read the issue title, description, and any linked context. Understand what needs to be fixed before touching any code.

---

## Step 2 — Derive branch name

From the issue title, create a short kebab-case description (2–5 words). The branch name must follow this pattern exactly:

```
claude/{short-description}-pipeline
```

Examples:
- Issue "Fix null pointer in build validation" → `claude/fix-null-build-validation-pipeline`
- Issue "Add keepLast support for DISABLE mode" → `claude/add-keeplast-disable-mode-pipeline`

---

## Step 3 — Create the branch

The base follows the milestone:

- **Any milestone but `5.5`**, or none: the base is `main`.
- **Milestone `5.5`** — a fix for the 5.x line, maintained on `release/5.5`. The body's
  `**Base branch:**` line says which of the two it is:
  - `main, cherry-pick to release/5.5` — the base is `main`, and Step 6 cherry-picks the commit onto
    `release/5.5` once it has landed. This is the default for a 5.5 issue: a fix living only on the
    5.x branch is a regression in 6.x waiting to happen.
  - `release/5.5` — the bug exists only in 5.x, in code that 6.0 removed. The base is `release/5.5`,
    and there is nothing to cherry-pick.

  A `5.5` issue with no `**Base branch:**` line takes the first form.
  `doc/dev-guide/patch-release.md` has the rules, among them **no Flyway migration** on `release/5.5`.

Branch from the freshly fetched remote ref, never from wherever the worktree happens to stand:

```bash
git fetch origin            # outside the sandbox - a sandboxed fetch fails and leaves the ref stale
git checkout -b claude/{short-description}-pipeline origin/<base>
```

Confirm the branch was created and `git merge-base HEAD origin/<base>` equals
`git rev-parse origin/<base>` before proceeding.

---

## Step 4 — Mark the issue as in progress

As soon as the branch exists, move the issue to the work-in-progress status. An issue carries exactly
one `status:*` label at a time, so **always remove the current one in the same command** — never add
`status:wip` on its own.

Most issues start on `status:todo`, which is the usual label to drop:

```bash
gh issue edit {number} --add-label "status:wip" --remove-label "status:todo"
```

If Step 1 showed a different `status:*` label (`status:ready`, `status:tomerge`,
`status:waiting-feedback`, `status:released`), remove that one instead:

```bash
gh issue edit {number} --add-label "status:wip" --remove-label "status:<previous>"
```

The `--json ...,labels` output from Step 1 already tells you which one is set — use it rather than
guessing.

---

## Step 5 — Implement the fix

Explore the codebase to understand the affected area. Follow all patterns in CLAUDE.md:
- Use the existing service/repository layer, don't bypass it
- Apply security checks where needed
- Add or update unit tests (`*Test.kt`) and/or integration tests (`*IT.kt`) as appropriate
- Follow naming conventions for the module being changed

Commit on the branch, prefixing every subject with the issue number — one `#<number>` at the very
start, then a space:

```
#{number} Some message
```

See *Commit messages* in CLAUDE.md for what that prefix costs in the semantic change log.

---

## Step 6 — Land on the base, and see the issue ready and closed

Follow the workflow lifecycle in `CLAUDE.md`: merge the branch into `<base>`, push, and delete the
local branch — one issue, one push. The issue is at `status:wip` when you push (Step 4): on `main`,
CI marks ready only an issue it finds there.

Then wait for the CI run of the pushed commit:

```bash
gh run list --workflow=ci.yml --branch <base> --commit "$(git rev-parse HEAD)" \
  --json databaseId,headSha,status,conclusion,url
gh run watch <run-id> --exit-status
```

**The run that counts is a `success` run on `<base>` whose SHA contains your commit** — this one,
or a later one when this one was red and you fixed forward. *Checking the build* in
`docs/agents/issue-lifecycle.md` has the command that finds it.

**On `main`, CI marks the issue ready and closes it** — the last job of that green run. Verify it:

```bash
gh issue view {number} --json state,milestone,labels \
  --jq '[.state, .milestone.title, (.labels[].name | select(startswith("status:")))]'
```

Expect `status:ready`, and `CLOSED` — or `OPEN` with a comment when the issue has no milestone:
Damien sets the milestone and closes it, never guess one. If the job did not act, do it by hand
with the commands below, and say in the summary that it did not.

**On `release/5.5`, you do it by hand** — that branch's CI has no such job:

```bash
gh issue view {number} --json milestone --jq '.milestone.title'
gh issue edit {number} --add-label "status:ready" --remove-label "status:wip"
gh issue close {number} --reason completed --comment "Merged into \`<base>\`, ships with <milestone>."
```

With no milestone, apply `status:ready` but leave the issue **open** and say so. *Issue status
labels* in `CLAUDE.md` says why.

**A docs-only `[skip ci]` push has no run.** On `main` the next green run marks it; when none is
about to follow, mark it by hand once the commit is on `<base>` on top of a green commit, and say
that CI was skipped by design.

**For `main, cherry-pick to release/5.5`**, once the `main` run is green — CI has by then marked
the issue ready and closed it — cherry-pick the commit onto `release/5.5` and wait for that
branch's build as well:

```bash
git fetch origin            # outside the sandbox
git checkout -b claude/{short-description}-5.5-pipeline origin/release/5.5
git cherry-pick -x <sha on main>
git push origin HEAD:release/5.5
gh run list --workflow=ci.yml --branch release/5.5 --commit "$(git rev-parse HEAD)" \
  --json databaseId,headSha,status,conclusion,url
git checkout - && git branch -D claude/{short-description}-5.5-pipeline
gh run watch <run-id> --exit-status
```

On a green `release/5.5` run, record it on the issue:
`gh issue comment {number} --body "Cherry-picked to \`release/5.5\`."`

A cherry-pick that does not apply cleanly is not resolved by guessing, and a red `release/5.5` run
means the fix is not on 5.x: either way, reopen the issue and move it back to `status:wip`
(`gh issue reopen {number}`, then the `status:wip` edit), stop and report.

A green `release/5.5` build reaches `BRONZE` and becomes eligible on the v5.dev.yontrack.com slot,
which is how a 5.x fix is checked by hand before `GOLD` (`doc/dev-guide/patch-release.md`). The
deployment is Damien's to start, not yours: `status:ready` waits for CI only. Say in the summary
that the build is ready to deploy to v5.dev.

If the build fails, the issue stays on `status:wip`: report the failure, fix forward in a new
`#{number} …` commit, push, and wait for the run that contains it. If the build is still running
and waiting is impractical, leave `status:wip` and say so — on `main` CI will move the issue when
the run goes green; never apply `status:ready` on an unverified build.

**Never close the issue at any other point** — closing belongs to marking it ready, and nowhere else.

---

## Step 7 — Summarise

After implementing, provide a concise summary:
- What was changed and in which files
- What tests cover the fix
- The branch name, whether it landed on `<base>` (and was cherry-picked to `release/5.5`), the CI
  run that covers it, and the resulting issue status label — and who applied it, CI or you
- For a fix on `release/5.5`, that its build is ready to deploy to v5.dev by hand

**Never open a pull request** — leave that to the user.