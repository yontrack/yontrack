# Issues marked ready by CI

The last job of the `CI` workflow, `issues-ready` (`.github/workflows/ci.yml`), moves the issues of
a green run on `main` from `status:wip` to `status:ready` and closes them (#2221). Nobody has to
wait for the run to do it by hand any more.

The logic is in `scripts/ci-issues-ready.sh`; `scripts/ci-issues-ready-test.sh` exercises it
against a stubbed `gh` and a throwaway git repository.

## When it runs

On a `push` run on `main` in which every other job succeeded. Nowhere else: not on `release/6.0`
(whose copy of `ci.yml` carries the job, gated on `refs/heads/main`), not on a working branch, not
on a run started by hand.

- The job `needs` every other job of the workflow. **A job added to `ci.yml` is added to that
  list** - the test suite fails otherwise.
- Its `if:` keeps it out of a run where a job failed or was cancelled.
- A skipped job is not a success either. The script reads the result of each job
  (`CI_ISSUES_READY_NEEDS`) and fails unless each one succeeded, the exception being the jobs
  listed in `CI_ISSUES_READY_OPTIONAL_JOBS` - today `security-fix-check`, which only runs on
  `security/*` branches. A job that becomes optional on `main` is added there.

## Which commits

From the head commit of the **previous green run** - the most recent successful push run of `CI` on
`main` whose commit is an ancestor of this one - to the commit of the run.

Starting at the previous green run, and not at the commit before the push, is what covers:

- the commits pushed with `[skip ci]`, which have no run of their own;
- the commits of a run that failed, picked up by the next green one.

The job is part of the run. If it fails - an issue could not be read or edited - the run is not
green, so the next green run starts from the same place and tries the same commits again.

With no previous green run among the last 50, the range starts at the commit before the push
(`github.event.before`); if that is unusable too, the commit of the run is the only one covered.

## Which issues

Only the number at the very start of a commit **subject**: `#1234 Some message` (see *Commit
messages* in `CLAUDE.md`). Never a body, never a trailer such as `Refs: #1236`.

An issue is left alone when it:

- does not exist, or is a pull request;
- is closed;
- does not carry `status:wip` - so a re-run changes nothing, and an issue in another state stays
  where somebody put it;
- belongs to the nightly security-fix workflow (the `<!-- security-fix:unit=` marker in its
  body): `scripts/security-fix.sh close-loop` moves it, once Yontrack no longer reports its
  findings - which a green run does not prove.

Any other issue gets `status:ready` in place of `status:wip`, then:

| Milestone | Outcome                                                                              |
|-----------|--------------------------------------------------------------------------------------|
| Set       | Closed as completed. The comment names `main`, the commits, the milestone, the run.  |
| None      | Left open. The comment says it is ready, and open because it has no milestone.       |

The job never sets a milestone.

Reopening an issue that turns out not to work, and moving it back to `status:wip`, stays a manual
step. So does an issue whose work spans several pushes: its **first** green run closes it. Keep
such an issue out of the subject of the intermediate commits, or reopen it.

## When it goes wrong

One issue failing does not stop the others; the job fails at the end, and its summary lists what
happened to each issue.

The label moves before the close. If the close (or the comment) fails after it, the issue is
already `status:ready` and no later run touches it: the log names the issue, close it by hand.

## Running it by hand

`--dry-run` reads everything and prints the `gh` commands it would run instead of running them:

```bash
# A range of your choosing
GITHUB_REPOSITORY=yontrack/yontrack scripts/ci-issues-ready.sh --dry-run --range 284fc156df~5..284fc156df

# What the run of a commit works out by itself
GITHUB_REPOSITORY=yontrack/yontrack GITHUB_SHA=$(git rev-parse origin/main) \
  scripts/ci-issues-ready.sh --dry-run

# The tests
scripts/ci-issues-ready-test.sh
```

Without `--dry-run` it edits the issues, with the token `gh` is logged in with.
