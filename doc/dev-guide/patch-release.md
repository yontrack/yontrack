# Patch releases

Once `main` has moved to 5.4, a defect in 5.3 is fixed on a `release/5.3` branch and published as
5.3.2. This page is the whole procedure.

The version machinery needed nothing: `VersionCalculator.computeReleaseVersion` derives the version
from the branch name — `release/5.3` scans `git tag -l` for `5.3.<n>` and answers `5.3.2` — and
every build on `release/*` is a candidate exactly as on `main`. What was main-only was the
*release path*, and #1702 is what made it work from a release branch.

The examples on this page are 5.x, whose candidates kept the legacy `-rc-<run>` shape: `release/5.5`
had its own `ci.yml` and was not touched by #2068. A `release/6.*` build is a SemVer candidate,
`6.0.11-rc.<run>` — see [Versions](release.md#versions) and
[ADR 0020](../../docs/adr/0020-every-build-version-is-semantic.md).

## The rules

These were settled in a design review. The rationale matters as much as the choice.

| # | Rule | Why |
|---|------|-----|
| 1 | **Patch the previous minor only**, until the next minor ships. One live release branch at a time. | Bounds the work: no N-branch fan-out whose `.yontrack/ci.yaml` drifts from main's. |
| 2 | **`SILVER` means "green" on a release branch**, not "verified on the demo" — except on `release/6.0`, which is verified on v60.dev.yontrack.com (#2227), as `release/5.5` was on v5.dev until its retirement (#2119, #2120). | Keeps `GOLD` meaningful — a human still decides — without a manual `DEMO.SMOKE` stamp asserting something that never happened. |
| 3 | **Release branches are cut lazily**, from the released tag, when a defect appears. | An always-on release branch pays a full CI run per push for a branch that may ship nothing. |
| 4 | **Fixes land on `main` first, then are cherry-picked** to the release branch. | A fix living only on the patch branch is a regression in the next minor waiting to happen. |
| 5 | **A patch must not contain a Flyway migration.** | If 5.3.2 adds `V82` and `main` independently adds `V82`, a user upgrading 5.3.2 → 5.4.0 hits a checksum conflict. If a fix needs a schema change, it is not a patch. |
| 6 | **Retire the release branch at the next minor cutover** — delete the git branch, keep the Yontrack branch. | The Yontrack branch holds the build and validation history for what shipped; deleting it destroys the audit trail. See [Minor cutover](minor-cutover.md). |

### The exceptions: maintenance lines

**`release/6.0`** (#2227) is the maintained line while `main` builds 6.1. Two rules bend for it:

* **Rule 3:** it was cut eagerly, at the 6.1 preparation, from `main` just before `VERSION` moved
  to `6.1` — 6.0.10 plus the CI fixes landed since — rather than from the tag when a defect
  appeared. It therefore carries `main`'s `ci.yml`, `.yontrack/ci.yaml` and `demo-smoke.yml`, and
  builds `6.0.11-rc.<run>`.
* **Rule 2:** it has an environment of its own, v60.dev.yontrack.com, where a `BRONZE` build of
  the branch is deployed on demand and smoke-tested, so `SILVER` there requires `DEMO.SMOKE` — see
  [step 4](#4-push-and-let-ci-run).

An issue in milestone `6.0` lands on `main` and is cherry-picked (rule 4), unless the bug exists
only in 6.0, in code 6.1 changed or removed: that one lands on `release/6.0` directly, and its
issue says so on its `**Base branch:**` line. The nightly security rescan covers its last release:
`SECURITY_RESCAN_OLDEST_MINOR` in `.github/workflows/security-rescan.yml` is `6.0`, so it scans 6.0
alone until 6.1.0 ships, then 6.1 and 6.0. Retiring `release/6.0` — Damien's call — raises it.

**`release/5.5`**, the last minor of 5.x, was the maintenance branch of the previous major, cut from
`5.5.7` at the [major cutover](major-branch.md#the-cutover) and verified by hand on v5.dev
(#2119, #2120). It was retired at the 6.1 preparation (#2227): the `release-5.5` Yontrack branch
disabled, v5.dev removed, the rescan floor raised to 6.0. The git branch and the tags are kept, so
the line can be revived; the Yontrack branch keeps the audit trail of what 5.5 shipped. Nothing
lands on `release/5.5` any more, and milestone `5.5` takes no new issue: should a 5.5 patch ever
be needed, re-enable the Yontrack branch before pushing to it.

Rule 5 holds in full on every release branch: no Flyway migration, whatever the fix.

## Two names for one branch

Both appear below, and using the wrong one is the likeliest way to get this subtly wrong.

| | Name | Where it is used |
|---|------|------------------|
| **SCM branch** | `release/5.3` | `git`, the `branch` condition in `.yontrack/ci.yaml` (which matches `GITHUB_REF_NAME`), `ci.yml`, and — as observed — `release.yml`'s `branch` input |
| **Yontrack branch** | `release-5.3` | The Yontrack UI, the `branchPattern` admission rule of a slot |

Yontrack escapes the name: `NameDescription` allows only `A-Za-z0-9._-`, so the slash becomes a dash.

The `GOLD` workflow passes `${branch}`, and the comment beside it in `.yontrack/ci.yaml` says that
renders the **Yontrack** name. The first patch release did not bear that out: 5.4.2
([run 35091659678](https://github.com/yontrack/yontrack/actions/runs/35091659678)) received
`RELEASE_BRANCH: release/5.4`, the **SCM** name, and `resolve` still found `5.4.2-rc-196`. So in
practice `yontrack build search --branch` accepted the SCM name. Why has not been established, and
nothing tests it: do not rely on either spelling being the only one that works, and check the
`RELEASE_BRANCH` line of the release run when a lookup fails.

## The procedure

### 1. Fix on `main` first

Land the fix on `main` through the normal workflow. Rule 4: a fix that exists only on the patch
branch is a regression in 5.4 waiting to happen.

### 2. Create the release branch if it does not exist

```bash
git fetch --tags
git checkout -b release/5.3 5.3.1
```

Cut from the **released tag**, not from a commit on `main`: the point of a patch is that it is 5.3.1
plus one fix and nothing else.

Then take `main`'s `.yontrack/ci.yaml` if the branch predates #1702. A branch cut from an older tag
carries a config that knows nothing about patches — `SILVER` still requires `DEMO.SMOKE`, which no
patch can ever produce — and the release will be blocked exactly as it was before:

```bash
git checkout main -- .yontrack/ci.yaml
git commit -m "#<issue> Take main's CI configuration"
```

### 3. Cherry-pick the fix

```bash
git cherry-pick <sha from main>
```

No Flyway migrations (rule 5). If the fix needs one, it is not a patch.

### 4. Push, and let CI run

```bash
git push -u origin release/5.3
```

CI computes `5.3.2-rc-<run>` from the branch name and the tags, pushes the durable GHCR tags,
archives the docs artefact, and grants `BRONZE`. `SILVER` then auto-promotes on `BRONZE` alone, and
announces itself in `#notifications` with the release-branch message: *"… is green on `release-5.3`.
Verify the fix, then decide on GOLD."*

On `release/6.0` it does not (#2227). `SILVER` there also requires `DEMO.SMOKE`, so a 6.0 patch
cannot reach `GOLD` until it has been deployed to v60.dev.yontrack.com and smoke-tested there.
`BRONZE` only makes the build eligible for the v60 slot: nothing deploys it on its own, not even
the nightly `demo-deploy.yml`, which serves the demo alone. To deploy it, in Yontrack:
**Environments** page → `v60.dev.yontrack.com` → the `yontrack` slot → deploy the eligible
`release-6.0` build carrying the fix. Its `CANDIDATE` workflow starts the deployment at once, with
no "Start the deployment" click. The slot then opens and merges a PR in
`yontrack/yontrack-infra-gitops` setting the build's rc version in
`values/yontrack-v60/yontrack.yaml`, ArgoCD rolls v60.dev to it, the slot dispatches
`release/6.0`'s `demo-smoke.yml` with `target: v60`, and Slack `#notifications` says the deployment
is finished. `DEMO.SMOKE` landing green grants `SILVER`, whose message names v60.

(`release/5.5` worked the same way on v5.dev until its retirement, except that its pipeline also
had to be started by hand.)

A freshly cut release branch produces a `-rc-1` build with **no fix in it** — the branch is the tag
until the cherry-pick lands. It reaches `SILVER` and announces itself all the same. That is expected,
not a bug: leave it, and grant `GOLD` on the build that carries the fix.

### 5. Write the release notes

Same as any release, and **before** `GOLD`: `rel_notes` hard-fails when
`https://docs.yontrack.com/yontrack/release-notes/5.3.2.html` is not published, or the published index
does not link it, before anything is published. The notes of a 5.x patch are written in
`yontrack/doc.yontrack.com` too, like any other.

### 6. Grant `GOLD`

The `GOLD` workflow dispatches `release.yml` with `version: 5.3.2-rc-<run>` **and a `branch`**
naming the release branch — `release/5.3` as observed on 5.4.2, see
[Two names for one branch](#two-names-for-one-branch). Without that second input the build would be
looked up on `main` and the release would fail with `No build named 5.3.2-rc-<run> in yontrack/main`.

Two things then differ from a release off `main`:

* **The GitHub release may not be marked Latest.** `resolve` compares the patch against every
  released tag and passes `--latest=true` only when it is the highest. A 5.3.2 published after
  5.4.0 gets `--latest=false`, so 5.4.0 keeps the badge and the README's shields.io version does not
  flip back to the previous minor. A patch of the **newest** released minor is the highest version,
  and does take the badge: 5.4.2, released while `main` was on an unreleased 5.5, logged
  `Latest release: true.` That is correct, not a regression of the rule.
* **The changelog comes from git.** There is no previously `RELEASE`-promoted build on the branch —
  5.3.1 was released from a build on `main` — so `--from-promotion RELEASE` returns nothing and the
  body falls back to `git log 5.3.1..<sha>`. For a patch that range *is* the changelog: it is the
  cherry-picks.

Everything else is the ordinary release: four validations, `RELEASE` as the receipt, the
`#internal-releases` message, and the `doc.yontrack.com` rebuild, both on `RELEASE`.

## Why `SILVER` is declared the way it is

`.yontrack/ci.yaml` declares `SILVER` as `BRONZE` alone, and a `custom.configs` block conditioned on
`^main$` adds `DEMO.SMOKE` back. That looks backwards, and it is deliberate.

`PromotionLevelConfiguration.merge` is **additive only** —
`validations = (validations + other.validations).distinct()` — so a `custom.configs` block can *add*
a validation to a promotion but can never remove one. "Declare `DEMO.SMOKE` in the defaults and
override it away on `release/*`" is not expressible. The only way round it is to invert: the defaults
declare the weakest form, and each branch kind adds what it can actually satisfy.

Deploying a patch to the demo is not the alternative — it would roll the demo back off 5.4 — and
stamping `DEMO.SMOKE` by hand would assert a verification that never happened. So `SILVER` means
"green" on a release branch, and `GOLD` stays the human gate either way. The one release branch with
an instance of its own, `release/6.0`, adds `DEMO.SMOKE` back in a `^release/6\.0$` block, last in
the file, exactly as `^main$` does (#2227, after #2119 for `release/5.5`). The block is on `main`
too, so that the branch, cut from `main`, carries it.

`CoreConfigurationServiceIT.The demo verification is added to SILVER on main and not on a release
branch` pins that behaviour of the merge engine, in the shape this config uses it. Note what it
cannot do: it does not read `.yontrack/ci.yaml`, so nothing mechanically catches someone moving the
`^main$` block's `SILVER` back into the defaults. (`RepositoryCIConfigurationIT` does read the file,
for the environments and slots only — see below.) The comment in the file is what has to hold that line — and
the IT is what shows the tidied version could never have worked.

Notifications behave differently, and that is what makes the message swap possible:
`NotificationsCIConfigExtension` merges them **by name with override**, so a same-named `On SILVER`
in the `^release/.*$` block *replaces* the default's rather than adding a second subscription.

Environments and slots are declared from `main` only, in its `^main$` block (#2120): slots are
synced forward, so a release branch declaring any would resync them from its own, older copy of the
file — deleting the slots it does not know and rewriting the rules of the others.
`RepositoryCIConfigurationIT` computes `main`'s `.yontrack/ci.yaml` for `main`, `release/6.0` and a
feature branch, and fails if `release/6.0` or the feature branch declares them. It checks no other
branch: a `^v7$` or `^release/6\..*$` block declaring environments would pass it.

## See also

* [Releasing](release.md) — the release train on `main`
* [Minor cutover](minor-cutover.md) — retiring a release branch when the next minor ships
* [ADR 0006](../../docs/adr/0006-build-identity-through-the-release.md) — why the released build is an rc build
