# Automated fixes for the security findings stored in Yontrack — issue breakdown

Breakdown of [README.md](README.md) into agent-sized issues, created on 2026-12-05.

Every issue carries `initiative: security-autofix`, `status:todo`, `ready-for-agent` and
`type: enhancement`, milestone `6.0`, base `main`.

Dependencies are recorded as native GitHub dependencies, and as a *Depends on* line at the top
of each body.

| # | GitHub | Issue | Decisions | Depends on |
|---|--------|-------|-----------|------------|
| S0 | — | **Human setup**, not for an agent. *Done on 2026-12-05*: the `security-fix` environment (restricted to `main`); the Console federation rule, service account `yontrack-security-fix` and workspace `yontrack-ci`, with `ANTHROPIC_FEDERATION_RULE_ID`, `ANTHROPIC_ORGANIZATION_ID` and `ANTHROPIC_SERVICE_ACCOUNT_ID` as environment variables; the GitHub App, with `SECURITY_FIX_APP_CLIENT_ID` and `SECURITY_FIX_APP_PRIVATE_KEY`; the agent `security-fix[agent]` registered in Yontrack, with its read-only token as the `YONTRACK_READ_TOKEN` environment secret. The `security` label already existed. `YONTRACK_URL` is the existing repository variable. *Left for S3*: delete the `ANTHROPIC_API_KEY` repository secret and its Console key once federation works | 4, 4a, 19, 20 | — |
| S1 | [#2192](https://github.com/yontrack/yontrack/issues/2192) | `scripts/security-fix.sh findings` and its stub-based test `scripts/security-fix-test.sh`: query `Project.findings`, apply the `SECURITY_FIX_*` configuration, write the structured findings JSON | 2, 6, 8, 19 | — |
| S2 | [#2193](https://github.com/yontrack/yontrack/issues/2193) | Skill `.claude/skills/security-fix/` and the `CLAUDE.md` exception line: grouping into fix units, fixing, local build, writing the manifest | 9, 10, 12, 13, 14, 16, 17 | S1 |
| S3 | [#2194](https://github.com/yontrack/yontrack/issues/2194) | Workflow `.github/workflows/security-fix.yml`, agent part: schedule, configuration, limits, `claude-code-action` through workload identity federation (environment `security-fix`, `id-token: write`, no `ANTHROPIC_API_KEY` anywhere), restricted tools, read-only token, agent session. Done when a `workflow_dispatch` run has exchanged a federated token; then delete the `ANTHROPIC_API_KEY` secret and the Console key, and check that a scheduled run succeeds | 3, 4, 4a, 5, 6, 7, 19, 21 | S0, S1, S2 |
| S4 | [#2195](https://github.com/yontrack/yontrack/issues/2195) | Publishing step, in the `security-fix` environment: check the manifest, push with the App token, open or update PRs and issues, skip units covered by Dependabot, apply the cap, write the step summary | 4a, 12–16, 19, 20, 22 | S0, S3 |
| S5 | [#2196](https://github.com/yontrack/yontrack/issues/2196) | Closing the loop: merged fix PRs → green CI on `main` + findings no longer `OPEN` → `status:ready`, closed only with a milestone; the fix branch is left to stale-branch handling | 18 | S4 |

S0 is done, so S1 can start at once. S2 touches only `.claude/skills/` and `CLAUDE.md`, so its commit is
`[skip ci]`.
