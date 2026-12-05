# Automated fixes for the security findings stored in Yontrack — issue breakdown

Proposed breakdown of [README.md](README.md) into agent-sized issues, not yet published.

Every issue will carry `initiative: security-autofix`, `status:todo`, `ready-for-agent` and
`type: enhancement`, base `main`. None gets a milestone: Damien sets it.

Dependencies will be recorded as native GitHub dependencies, and as a *Depends on* line at the top
of each body.

| # | GitHub | Issue | Decisions | Depends on |
|---|--------|-------|-----------|------------|
| S0 | — | **Human setup**: create the GitHub App and store its secrets, create `YONTRACK_READ_TOKEN`, create the `security` label. Not for an agent: done through a `/wizard`. | 4, 19, 20 | — |
| S1 | — | `scripts/security-fix.sh findings` and its stub-based test `scripts/security-fix-test.sh`: query `Project.findings`, apply the `SECURITY_FIX_*` configuration, write the structured findings JSON | 2, 6, 8, 19 | — |
| S2 | — | Skill `.claude/skills/security-fix/` and the `CLAUDE.md` exception line: grouping into fix units, fixing, local build, writing the manifest | 9, 10, 12, 13, 14, 16, 17 | S1 |
| S3 | — | Workflow `.github/workflows/security-fix.yml`, agent part: schedule, configuration, limits, `claude-code-action` with restricted tools, read-only token, agent session | 3, 4, 5, 6, 7, 19, 21 | S0, S1, S2 |
| S4 | — | Publishing step: check the manifest, push with the App token, open or update PRs and issues, skip units covered by Dependabot, apply the cap, write the step summary | 12–16, 19, 20, 22 | S0, S3 |
| S5 | — | Closing the loop: merged fix PRs → green CI on `main` + findings no longer `OPEN` → `status:ready`, closed only with a milestone, fix branch disabled in Yontrack | 18 | S4 |

S0 and S1 can start at once. S2 touches only `.claude/skills/` and `CLAUDE.md`, so its commit is
`[skip ci]`.
