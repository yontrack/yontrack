# Automated fixes for the security findings stored in Yontrack — grilling session

Grilling session of 2026-12-05. Issues: [issues.md](issues.md), initiative
`initiative: security-autofix`.

## The request

The CRITICAL and HIGH security findings of Yontrack's own pipelines are already stored in Yontrack,
on the `SECURITY.*` validation stamps of the `yontrack` project (for example on `main`,
https://self.dev.yontrack.com/branch/3474). We want a process that regularly reads those findings
from Yontrack and **proposes fixes as one or several pull requests**.

It applies to Yontrack itself first. It is an internal process for now, but it is designed so that
it can later become a Yontrack feature ("Yontrack proposes fixes for the findings it holds").

## Research

### Findings in Yontrack (`ontrack-extension-findings`)

- A **finding** is scoped to a project and keyed by `(scanner, externalId, location)`. It has a kind
  (`IMAGE`, `CODE`, `SECRETS`, `DAST`, `DEPENDENCIES`, `OTHER`), a title, a URL, `firstSeen`,
  `lastSeen`, `resolvedAt` and `maxSeverity`. For a dependency, the location is a purl. See
  `model/Finding.kt`.
- An **observation** (`FindingObservation`) records one finding seen by one validation run. It
  carries the severity, `installedVersion`, `fixedVersion` and the acceptance.
- An **exposure** (`FindingExposure`) is a `(finding, branch, stamp)` triple: what the latest scan of
  that stamp on that branch reports. It has `since`, `accepted`, `acceptanceExpiresAt` and
  `resolvedAt`.
- The project-level state (`OPEN`, `ACCEPTED`, `RESOLVED`) is computed when read. Disabled branches
  are ignored.
- The query surface is GraphQL only. `Project.findings(filter: {severity, state, branch, scanner,
  kind}, sort)` returns each open finding once, together with its `exposures` and `observations`.
  `Branch.findingsSummary`, `ValidationRun.findings`, `finding(id)` and `findings(externalId)` are
  also available. The service is `query/FindingQueryService.kt`.
- **Acceptance is recorded outside Yontrack, and Yontrack only reads it.** It comes from
  `.trivyignore.yaml` (read with `--show-suppressed`; `scripts/security-image-scan.sh
  check-ignorefile` requires a statement and an expiry on each entry), from dismissed CodeQL alerts,
  from secret-scanning alerts resolved as false positives, and from suppressed ZAP rules.
  `CONTEXT.md` (*Findings*) defines the vocabulary and says to avoid the word "suppression".
- Events `security_finding_new` and `security_finding_resolved` exist. Nothing subscribes to them yet.

### Stamps and scanners (`.yontrack/ci.yaml`)

None of these stamps is part of a promotion.

| Stamp | Scanner | When | Fixable by a PR |
|---|---|---|---|
| `SECURITY.IMAGE.BACKEND`, `SECURITY.IMAGE.UI` | Trivy (`security-images` job of `ci.yml`, `.github/actions/security-image-scan`), plus the nightly `security-rescan.yml` on released builds | Every full run | Yes: Gradle, npm and base-image bumps |
| `SECURITY.CODE` | CodeQL (`codeql.yml`, `scripts/security-code-scan.sh`) | Push, PR, weekly | Yes: code changes |
| `SECURITY.SECRETS` | Secret scanning (`security-rescan.yml`) | Nightly, newest released build | No: the fix is rotating the secret |
| `SECURITY.DAST`, `SECURITY.DAST.ACTIVE` | ZAP passive and active | After the demo smoke test, and weekly | Rarely: needs a human to judge |

### Neighbouring automation

- **Dependabot** (`.github/dependabot.yml`) runs weekly on Gradle (grouped) and GitHub Actions only,
  with no npm and no Docker. Its alerts are not reported to Yontrack.
- **CI** (`ci.yml`): a branch pushed by anyone other than Dependabot gets `full_run=true`. That
  registers a Yontrack build for the branch and runs `security-images` on it. A `pull_request` event
  alone gets neither.
- **A push made with `GITHUB_TOKEN` triggers no workflow.**
- No Claude workflow exists in `.github/workflows`.

### Claude in GitHub Actions

- `anthropics/claude-code-action` authenticates with `anthropic_api_key`, which is pay-as-you-go
  billing on the Claude Console organisation, separate from any subscription. It also accepts
  `claude_code_oauth_token`, which draws on a personal subscription; the docs recommend an API key
  for an org-wide secret.
- It also supports **workload identity federation**. The job's GitHub OIDC token (`id-token: write`)
  is exchanged for a short-lived Anthropic token under a federation rule (`fdrl_…`), set up in the
  Console under *Workload identity* by an Admin. The rule matches the token's `sub` and its claims,
  and targets one workspace, "the same as an API key" for billing, rate limits and spend limits.
  The action takes `anthropic_federation_rule_id`, `anthropic_organization_id`, and optionally
  `anthropic_service_account_id` and `anthropic_workspace_id`.
- Some limits of federation:
  - `ANTHROPIC_API_KEY` takes precedence over federation, so it must not be set anywhere in the job.
  - The documented claims include `workflow` (the workflow's name) but not `job_workflow_ref`, so a
    rule can't pin a workflow file.
  - Token exchange for `schedule` and `workflow_dispatch` runs isn't documented specifically.
  - Sources: https://code.claude.com/docs/en/github-actions,
    https://platform.claude.com/docs/en/manage-claude/wif-providers/github-actions.
- `/install-github-app` installs its own `@claude` workflows and opens a PR for them. It is not used
  here.

## Decisions

### Shape

1. **An internal process, built to be promoted later.** Everything specific to Yontrack (the
   project, branches, kinds, limits) is configuration, so that each setting maps one-to-one to a
   setting of the future feature.
2. **Source of the findings**: `Project.findings` with state `OPEN`, filtered to the configured
   severities. A finding counts only when one of its exposures is on a configured branch. The
   configuration is **`main` only** for now. The released builds rescanned by
   `security-rescan.yml` are left out.
3. **Cadence**: nightly cron, off the hour, plus `workflow_dispatch`. It is not chained to
   `security-rescan`: that workflow scans released builds only, so it brings nothing for `main`.

### Runtime and configuration

4. **Runtime**: a GitHub Actions workflow, `.github/workflows/security-fix.yml`, using
   `anthropics/claude-code-action` pinned by commit SHA like the other security workflows. It
   authenticates through **workload identity federation**, with no static API key:
   - The federation rule targets the `yontrack-ci` Console workspace, capped at **$20/month**.
     Revise the cap after checking the first month's actual usage.
   - The rule ID, organisation ID and service-account ID are variables of the `security-fix`
     environment (decision 4a): `ANTHROPIC_FEDERATION_RULE_ID`, `ANTHROPIC_ORGANIZATION_ID`,
     `ANTHROPIC_SERVICE_ACCOUNT_ID`.
   - The token lifetime is about 3600 s, to cover the 60-minute job.
   - **Transition**: an `ANTHROPIC_API_KEY` repository secret was created during the session. Once
     the first `workflow_dispatch` run has exchanged a federated token, the secret is deleted from
     the repository and the key is deleted in the Console. Deleting the secret alone does not revoke
     the key, and while the secret is still set it takes precedence over federation.
4a. **A GitHub environment, `security-fix`, restricted to the `main` branch.** The federation rule
    trusts its subject, `repo:yontrack/yontrack:environment:security-fix`, with audience
    `https://api.anthropic.com`, so only a job that declares this environment can mint a token. The
    GitHub App secrets of decision 20 live in the same environment, so all of the process's
    credentials sit behind one gate. A subject on `refs/heads/main` plus the `workflow` claim was
    rejected: any workflow on `main` with the same name could match it.
5. **Model**: `claude-sonnet-5-5` by default, set through the workflow `env`. Switch to Opus if
   CodeQL fixes turn out to need it.
6. **Configuration** is workflow `env`, following the `security-rescan.yml` convention:

   | Variable | Value |
   |---|---|
   | `SECURITY_FIX_PROJECT` | `yontrack` |
   | `SECURITY_FIX_BRANCHES` | `main` |
   | `SECURITY_FIX_SEVERITIES` | `CRITICAL,HIGH` |
   | `SECURITY_FIX_PR_KINDS` | `IMAGE,CODE` |
   | `SECURITY_FIX_ISSUE_KINDS` | `SECRETS,DAST` |
   | `SECURITY_FIX_MAX_OPEN_PRS` | `5` |
   | `SECURITY_FIX_MAX_NEW_UNITS` | `3` |
   | `SECURITY_FIX_MODEL` | `claude-sonnet-5-5` |

7. **Per-run limits**: at most `SECURITY_FIX_MAX_NEW_UNITS` new fix units per night, a job
   `timeout-minutes: 60`, and the action's `max_turns`.

### Split between script and agent

8. **A deterministic script**, `scripts/security-fix.sh`, queries Yontrack, applies the
   configuration, and writes the open findings as JSON. Like `security-rescan.sh`, it is tested
   against stubs by a `scripts/security-fix-test.sh`. **The agent** groups the findings into fix
   units and implements each fix. This split is also the seam where the future Yontrack feature
   replaces the script.
9. **Agent instructions** are a project skill, `.claude/skills/security-fix/`. `CLAUDE.md` gains one
   line naming this skill's PR-only flow as the sanctioned exception to *Workflow* step 5 and to
   "never create a pull request". Without that line, an agent that loads `CLAUDE.md` is told to merge
   to `main`.

### What gets proposed

10. **One PR per fix unit.** A fix unit is one dependency bump, one base-image bump or one code
    change, and the PR lists every finding it closes. There is no PR per CVE and no single PR per
    run.
11. **PRs target `main` only.** Release branches are out of scope until the configuration says
    otherwise (decision 2).
12. **Kinds**: `IMAGE` and `CODE` get fix PRs. `SECRETS` and `DAST` only get a GitHub issue, never a
    PR.
13. **Unfixable findings** (no `fixedVersion`, or a fix too invasive, such as a framework major)
    get one GitHub issue per finding, labelled `security`. The process **never** proposes a
    `.trivyignore.yaml` acceptance: accepting a risk is a human decision, with a statement and an
    expiry. The agent may draft a proposed statement in the issue.
14. **Idempotency**:
    - each fix unit gets a deterministic branch, `security/<ecosystem>-<package>-<target-version>`;
    - an existing open PR is updated, not duplicated;
    - a unit already covered by an open Dependabot PR is skipped;
    - issues are found again by finding id and updated, not re-created.
15. **Flood cap**: at most `SECURITY_FIX_MAX_OPEN_PRS` open security-fix PRs. When the cap is
    reached, a run only refreshes the existing PRs and reports what is waiting, ordered by severity
    and then by `firstSeen`.
16. **Issues and commits**: each fix unit gets a GitHub issue, created by the process with the label
    `security` and `status:wip`, and **no milestone** (never guessed; Damien sets it). The PR's
    commit is `#N Bump X to Y (CVE-…, CVE-…)`, with the `Co-Authored-By` trailer. This puts the fix
    into the milestone and release-notes flow.

### Verification and closing the loop

17. **The fix branch's own CI run verifies the fix, without credentials; Yontrack verifies it
    after the merge** (amended by #2200, 2026-12-05). The fix branch is pushed (decision 20), and
    its CI run is not a full one (decision 19): it is not registered in Yontrack. `build` and
    `build-ui` scan the images they built with Trivy, from the local Docker daemon, through
    `.github/actions/security-image-scan` without its SARIF upload. The `security-fix-check` job
    then lists, for each finding the fix targets, whether it is still present in an image, gone,
    accepted by `.trivyignore.yaml`, or unknown because a scan did not complete, and fails unless
    every targeted image finding is gone (`scripts/security-fix.sh verify`). The targets are read
    from the head commit: the publishing job writes one `Security-Fix-Finding: <KIND> <id>` trailer
    per finding, so the run needs neither the PR, which may not exist yet when it starts, nor a
    token to read it. A `CODE` finding is left to CodeQL, which analyses the branch as it does a
    pull request. The PR body links the CI runs of its branch, whose summary holds that table.
    Once the fix is merged, the full run of `main` and the closing step (decision 18) verify the
    findings in Yontrack. Before pushing, the agent runs the relevant local build
    (`./gradlew build`, or the web build).

    *Superseded*: the fix branch got a full CI run that registered it in Yontrack with its own
    `SECURITY.*` stamps, and the PR body linked that branch in Yontrack. That ran the CI secrets
    on agent-edited code (decision 19).
18. **Closing**: the next nightly run looks at fix PRs merged since the last run. For each one whose
    merge commit has a green CI run on `main`, and whose findings are no longer `OPEN` in Yontrack,
    it moves the issue to `status:ready`. It closes the issue only if the issue has a milestone.
    **The process never disables the fix branch in Yontrack**, so that it never needs a Yontrack
    write token. Since #2200 a fix branch is not registered there at all (decision 17); one that
    was, before, is left to the following rule. The stale-branch handling of the `yontrack` project does it instead: disabled after
    90 days without a build, deleted after 240. This has no effect on the figures. The finding state
    and the scorecard's security readings count only the enabled branches that match the project's
    **branching model** (`FindingStateServiceImpl.getCountingBranchIds`, `ReadingSubjectResolver`).
    `yontrack` has a GitHub configuration and no branching-model property, so the default model
    applies (`main|master|develop` and `release/.*`), and a `security/*` branch never counts.

### Security of the process itself

19. **Least privilege, and scanner output treated as untrusted input**:
    - The agent receives only the structured fields of each finding: id, kind, severity,
      package/purl, installed and fixed versions, location, URL. Free text (titles, descriptions,
      ZAP evidence) is left out.
    - The agent holds **neither the GitHub App token nor a Yontrack write token**. It edits and
      commits in the checkout, then writes a manifest of its fix units.
    - A separate step, run after the agent finishes, checks the manifest against deterministic
      rules (branch name pattern, files touched, caps). Only then does it push, open or update the
      PRs and issues, and write the step summary.
    - The check **refuses any ref other than `security/*`** and **any change under
      `.github/workflows/`**. The App's `contents:write` can't be scoped to branches, so this check
      is what keeps the App off `main`. Workflow files are covered by Dependabot, and the App
      deliberately lacks the `workflows` permission, so a push touching them would fail anyway.
    - Yontrack is read with a separate read-only token, `YONTRACK_READ_TOKEN` (a secret of the
      `security-fix` environment, belonging to the registered agent `security-fix[agent]`), not the CI's
      `YONTRACK_TOKEN`.
    - The agent's tools are limited to editing, building, and package-manager version lookups.
    - **A fix branch runs CI without secrets, like a pull request** (#2200, 2026-12-05). `ci.yml`'s
      `setup` sets `full_run=false` for `refs/heads/security/*`, whatever the event and the actor,
      exactly as for `pull_request` and Dependabot: compile, unit tests, the Docker images, the
      credential-free integration tests. No Yontrack build, no GHCR push, no job reading a
      secret, and `codeql.yml` does not report `SECURITY.CODE` for such a ref.

    A prompt injection planted in a scanner report then reaches at most a diff in a PR that a human
    reviews, and code run without any credential before that review.

    *Amended* (#2200): until then a pushed fix branch got a full CI run, so the agent's edits - Gradle
    build files, npm scripts, sources, tests - ran with `YONTRACK_TOKEN`, the licence keys and the
    test credentials before any human had read them. The nightly schedule was disabled until this
    was fixed.

    **Note on the CI of a fix branch** (#2200). What protects the secrets is where the decision is
    made. The `full_run` gate is inline in `ci.yml`, and the publishing check refuses any change
    under `.github/`, so a fix branch cannot change it; a script under `scripts/` would not do, as
    a fix branch may change those. The same holds for the test credentials of `integration`, which
    are empty unless `full_run`, and for the GITHUB_TOKEN: the jobs that still run leave it out of
    `.git/config` (`persist-credentials`), since the workflow grants it `packages: write`, which
    could overwrite the GHCR images `release.yml` re-tags. What a fix branch *can* change is the
    scripts the check runs (`scripts/security-fix.sh`, `scripts/security-image-scan.sh`): the table
    of `security-fix-check` is a convenience for the reviewer, not a proof. A diff touching them is
    a reason to reject the PR, and the real verification is Yontrack's, on `main`, after the
    merge.
20. **Pushing**: the publishing step pushes with a **GitHub App** token (`contents:write`,
    `pull-requests:write`, `issues:write`), so that CI runs on the fix branches. A push with
    `GITHUB_TOKEN` would trigger no CI. *Done*: the App `yontrack-security-fix` is owned by the
    `yontrack` org and installed on `yontrack/yontrack` only. It has Contents, Pull requests and
    Issues read-write, Metadata read, no Workflows, and no webhook. The workflow mints its token
    with `actions/create-github-app-token` (pinned by SHA) from two items of the `security-fix`
    environment: the variable `SECURITY_FIX_APP_CLIENT_ID` and the secret
    `SECURITY_FIX_APP_PRIVATE_KEY`.
21. **Traceability**: the workflow sets `YONTRACK_AGENT_SESSION` and `YONTRACK_AGENT_SESSION_LINK`
    to the Actions run, so that Yontrack records the agent's activity.
22. **Notifications**: GitHub's own PR and issue notifications plus the job's step summary. No
    Slack in v1. A digest would later come from Yontrack subscribing to `security_finding_new`,
    which is part of the promotion path.

### Demo, mobile, delivery

23. **Demo seed and mobile UI**: neither is needed, because the process adds no Yontrack feature,
    only a workflow, a script and a skill in the repository. Both are revisited when the process is
    promoted to a feature.
24. **Delivery**: initiative `initiative: security-autofix`, milestone **6.0**, base `main`. The issues in
    [issues.md](issues.md) are published as `status:todo` + `ready-for-agent` (#2192–#2196).

## Towards a Yontrack feature

These are not decided, and are recorded here so that v1 does not close the door on them:

- the script's query becomes a server-side selection of open findings per project, configured by
  the settings of decision 6;
- the nightly cron becomes a Yontrack job, or a subscription on `security_finding_new`;
- the agent run goes through `ontrack-extension-agents`;
- the PR creation reuses the SCM extensions (GitHub, GitLab, Bitbucket), as auto-versioning already
  does;
- a finding links to the PR proposed for it.
