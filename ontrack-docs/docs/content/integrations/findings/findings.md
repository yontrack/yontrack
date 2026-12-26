# Security findings

Yontrack records the **findings** of the security scans run by your pipelines — image scans, code
analysis, secret detection, DAST — and follows each of them over time, on every branch: when it
appeared, where it is still exposed, when it was fixed.

A scan is sent as the report of a [validation](../../concepts/model/index.md#validation-runs):
the validation run gets its status from the counts by severity, as a
[CHML](../../concepts/model/index.md#chml) run would, and the findings themselves are kept.

!!! note

    The findings, their pages, their events and the neutral format are available to everyone. Only
    the reading of native scanner formats — SARIF and Trivy JSON — is under license. See
    [License](#license).

## The model

**Finding**
:   One known weakness — a vulnerability, a code issue, a secret, a DAST alert — at one location of
    one project. A finding is identified by its **scanner**, its **external ID** (a CVE, a rule ID…)
    and its **location** (a package, a file, a URL…). The same CVE in two packages makes two
    findings.

**Observation**
:   One sighting of a finding by one scan of one build. The observation carries what the scan saw
    at that time: the severity, the installed and fixed versions, the acceptance, and the
    [component](#component-of-a-scan) the scan covered, if any.

**Component**
:   The part of a project a scan covered — `frontend`, `backend`… — as named by the scanning job.
    It is an attribute of the scan, never of the identity of a finding, and most scans have none.

**Exposure**
:   A finding is **exposed** on a branch while the latest scan of the same validation stamp on that
    branch reports it.

**Acceptance**
:   A decision, recorded outside Yontrack and read by it, that a finding is tolerated, possibly
    until an expiry date.

**Resolution**
:   A finding exposed on a branch is **resolved** there when the latest scan of the same validation
    stamp on that branch no longer reports it. The reason of the resolution is recorded as `ABSENT`.

The **kind** of a finding says what was scanned: `IMAGE`, `CODE`, `SECRETS`, `DAST`,
`DEPENDENCIES` or `OTHER` — see [Kinds of scan](#kinds-of-scan).

Its **severity** is one of `CRITICAL`, `HIGH`, `MEDIUM`, `LOW` or `UNKNOWN`, the severity the
scanner used being kept beside it as the _raw severity_.

### Kinds of scan

Every report is sent with the **kind** of the scan which produced it — `--kind` on the
[CLI](#the-cli), `kind` in [GraphQL](#graphql) or in the [neutral format](#neutral-format). The
validation run records it, and every finding of the report gets it.

| Kind           | What was scanned                                                                     | Typical scanners                     |
|----------------|--------------------------------------------------------------------------------------|--------------------------------------|
| `IMAGE`        | A built container image: its OS packages and the libraries it carries               | Trivy, Grype on an image             |
| `CODE`         | The source code itself, by static analysis                                           | CodeQL, Semgrep, SonarQube           |
| `SECRETS`      | Credentials, keys and tokens committed in the sources or their history              | Gitleaks, GitHub secret scanning     |
| `DAST`         | A running application, probed from the outside                                       | OWASP ZAP, Nuclei                    |
| `DEPENDENCIES` | The dependencies the project declares, read from its manifests and lockfiles        | OSV-Scanner, Trivy on a file system, OWASP Dependency-Check |
| `OTHER`        | Anything else                                                                        |                                      |

The kind says **how** something was scanned, not what the finding is. A Trivy scan of an image
reports vulnerable libraries, but it is an `IMAGE` scan: it sees only what ended in the image, and
never counts as a `DEPENDENCIES` scan. To have both, run both scans.

The kind belongs to the run, not to its validation stamp. A stamp has no kind and its name plays
no part: the same stamp may receive scans of different kinds, and what the
[scorecard](../../scorecard/scorecard.md#security-readings) and the
[estates](../../scorecard/estates.md#security-scans-and-remediation-targets) count as a scan of a
kind is any run sent with this kind, whatever its stamp. A run sent before Yontrack 6 recorded the
kind has the kinds of the findings it reported, and none when it reported none.

### Exposure on a branch

Exposure is followed per branch and per validation stamp: a scan only speaks for its own stamp on
its own branch. A scan of `SECURITY.IMAGE` on `main` never resolves what `SECURITY.CODE` reported,
nor what `SECURITY.IMAGE` reported on `release/1.0`.

On a branch, a finding is in one of three states:

| State      | Meaning                                                                       |
|------------|-------------------------------------------------------------------------------|
| `EXPOSED`  | The latest scan reports it, without acceptance                                |
| `ACCEPTED` | The latest scan reports it, with an acceptance which has not expired          |
| `RESOLVED` | The latest scan no longer reports it                                          |

When the finding comes back on a branch where it was resolved, it is exposed again, and flagged as
_reopened_.

#### Exposure periods

The exposure of a finding on a branch, for a stamp, is made of one or more **periods**: each runs
from the first scan which reported the finding to the first scan which no longer did. A reopening
starts a new period; the earlier ones are kept.

Each end of a period records its validation run and the display name of its build — the release
label when there is one — so that the page of a finding says not only _when_ it was discovered and
fixed, but _in which build_. When the builds are purged, their runs go with them, but the names of
the builds stay.

The duration of a period runs until it ends, or until now while it is open. **An accepted stretch
counts as exposed**: the vulnerable code still ships, and an acceptance is a decision about the
risk, not a fix. Durations are given in minutes under an hour, in hours under 48 hours, and in
days above.

#### Exposure episodes

Across branches and stamps, the periods of a finding make up its **exposure episodes**: an episode
is the union of its periods on a set of branches, periods which overlap or touch — one ends at the
instant the next one starts — merging, with no gap tolerance. A reopening starts a new episode; the
time the finding stayed resolved belongs to no episode. As for the periods, an accepted stretch
counts as exposed.

The *Exposed for* column of the findings page and the
[remediation readings](../../scorecard/scorecard.md#security-readings) of the scorecard measure
episodes.

!!! note

    The expiry of an acceptance is evaluated when the finding is read, not by a background job. An
    acceptance past its expiry stops counting from that day on, and the finding is shown as
    exposed. The [new finding event](#events) fires at the next scan reporting the finding without
    a valid acceptance.

### Project roll-up

At the level of the project, a finding is:

* `OPEN` when it is exposed on at least one branch
* `ACCEPTED` when it is not open, but accepted on at least one branch
* `RESOLVED` otherwise

Only some branches count for this roll-up:

* when the project has a branching model, only the branches matching it count. A finding exposed
  only outside of it has no state, as one exposed only on disabled branches: nothing was fixed, so
  it does not read as `RESOLVED`. It is in neither the counts of the project, its findings page
  unfiltered, the search nor the estates — only in the views of its branches, such as the findings
  page filtered on one of them, and the page of the finding itself, with no state.
* a [disabled branch](#disabled-branches) is not taken into account at all.
* a **deleted branch** takes its exposure with it. Nothing was fixed, so no
  [resolution event](#events) is sent.

### Disabled branches

A disabled branch is retired: wherever the findings are read — the findings pages, the estates, the
scorecards, the widgets, the search — it is not taken into account.

* The branch is not listed among the ones exposing a finding, in the branches of a project nor in
  the branches to filter its findings on.
* A finding exposed only on disabled branches disappears from the lists, the search, the estates and
  the counts, rather than counting as resolved: nothing was fixed. Its page still opens from a direct
  link, with no state and no branches.
* No [event](#events) is sent for a disabled branch.

The maximum severity of a finding and when it was first and last seen are kept across all its
observations, whatever their branch: a scan of a branch since disabled still counts for them.

The scans of a build of a disabled branch are still stored, and enabling the branch again brings
everything back, without any event for what happened in the meantime. A new build enables its
disabled branch by itself.

The views which ask about a disabled branch by its name keep working: its
[widget](#dashboard-widgets) and its hint, the findings of its project filtered on its name, and the command
leading to its findings.

### Versions and locations

For a package, the location is its [package URL](https://github.com/package-url/purl-spec)
**without its version and its qualifiers**: `pkg:maven/org.yaml/snakeyaml`, not
`pkg:maven/org.yaml/snakeyaml@1.33?type=jar`. The installed version is recorded on the observation.

This way, bumping a package to a version which is still vulnerable keeps the same finding open: a
finding is resolved when it is fixed, not when its package is bumped.

Yontrack strips the version and the qualifiers itself, in every format: a report giving a versioned
package URL as location is accepted, and the version is then used as the installed version if none
is given.

### The validation stamp type

The findings of a scan are sent to a validation stamp whose type is **Security findings**. In the
[CI configuration](../../configuration/ci-config.md), its alias is `security-findings`, and its
configuration is the one of the [CHML](../../concepts/model/index.md#chml) type:

```yaml
version: v1
configuration:
  defaults:
    branch:
      validations:
        SECURITY.IMAGE:
          security-findings:
            warningLevel: HIGH
            warningValue: 1
            failedLevel: CRITICAL
            failedValue: 1
```

The status of the run is computed from the number of findings the scan reports at each severity:

* `FAILED` when the number of findings of severity `failedLevel` is at least `failedValue`
* else, `WARNING` when the number of findings of severity `warningLevel` is at least `warningValue`
* else, `PASSED`

A value of `0` disables its threshold.

As for CHML, the stamp can also let a warning through to the
[auto promotion](../../concepts/model/auto-promotion.md), with `warningPassesAutoPromotion` — optional,
`false` by default:

```yaml
        SECURITY.IMAGE:
          security-findings:
            warningLevel: HIGH
            warningValue: 1
            failedLevel: CRITICAL
            failedValue: 1
            warningPassesAutoPromotion: true
```

A run whose last status is `WARNING` then counts as passed for the auto promotion, and only for it: it
still shows as a warning everywhere else. A warning later moved to another status, `EXPLAINED` for
example, does not count.

!!! warning

    As for CHML, a threshold counts the findings of **exactly** its severity, not of this severity
    and above. With `failedLevel: HIGH`, a report with only `CRITICAL` findings does not fail.
    Set the failure on `CRITICAL` and the warning on `HIGH`, as above, to be warned from the first
    `HIGH` and to fail from the first `CRITICAL`.

The counts ignore two kinds of findings:

* the **accepted** findings, which are counted apart, as _accepted_
* the findings of `UNKNOWN` severity, which are counted and displayed, but never trip a threshold

A stamp switched from the CHML type to the Security findings type keeps the history of its chart:
both store their counts the same way. A stamp switched from another type, such as a number of
findings, has no counts by severity to carry over, and its chart starts again.

!!! note

    The findings only come with a report, as described below. A run created from the validation
    dialog of the UI carries no findings, and its status is the one chosen in the dialog.

## Sending a report

A report is sent with the `validateBuildWithFindings` GraphQL mutation, usually through the
[CLI](#the-cli). It is read, and its findings stored, in one go: when the mutation returns, the
validation run, its findings and their exposure are all written, and the [events](#events) have
been sent. A report which cannot be read creates no validation run and fails the call, and with
it the step of your pipeline.

Three formats are accepted:

| Format     | What                                   | License required |
|------------|----------------------------------------|------------------|
| `findings` | The [neutral format](#neutral-format) of Yontrack | No      |
| `sarif`    | [SARIF 2.1](#sarif-21)                 | Yes              |
| `trivy`    | [Trivy JSON](#trivy-json), vulnerabilities only | Yes     |

### The CLI

The [Yontrack CLI](https://github.com/yontrack/yontrack-cli), from version 5.8.0, sends a report
with `yontrack validate … findings`:

```bash
yontrack validate --project <project> --branch <branch> --build <build> --validation <validation> \
    findings \
        --format trivy \
        --kind IMAGE \
        --report trivy.json
```

* `--format` (required) - `findings`, `sarif` or `trivy`
* `--kind` (required) - what was scanned: `IMAGE`, `CODE`, `SECRETS`, `DAST`, `DEPENDENCIES` or
  `OTHER`
* `--scanner` - name of the scanner, overriding the one Yontrack reads from the report
* `--report` (required) - path to the report, a JSON file

The CLI does not read the report: it sends it as it is, and Yontrack parses it. The other options
of `yontrack validate` — the description, the run info — apply as for any validation. In a pipeline
configured as described in [Feeding Yontrack](../../start/feeding.md), `--project`, `--branch`
and `--build` can be left out.

### GraphQL

The mutation takes the same information:

```graphql
mutation ($report: JSON!) {
  validateBuildWithFindings(input: {
    project: "my-project"
    branch: "main"
    build: "42"
    validation: "SECURITY.IMAGE"
    format: "trivy"
    kind: IMAGE
    report: $report
  }) {
    validationRun { id runOrder }
    errors { message }
  }
}
```

where the `report` variable is the content of the report, as JSON — not as a string.

* `scanner` and `kind` are optional here, and override those given by the report. The SARIF and
  Trivy formats cannot give the kind, which must then be passed.
* `component` is optional, and overrides the one given by the report — see
  [Component of a scan](#component-of-a-scan).
* `description`, `runInfo` and `dateTime` (the time of the scan, now by default) are optional.
* the caller needs to be allowed to validate builds of the project.

A report which cannot be read, or needs a license the instance does not have, comes back in
`errors`, listing up to 20 of its problems by field — never by value.

### Component of a scan

A project scanned in parts — a monorepo, an application and its front end — can say **which part**
each scan covered, so that its findings can be [filtered](#reading-the-findings) and
[exported](#exporting-findings) by component. The **component** is a free name, chosen by the
scanning job: `frontend`, `backend`, `api`… There is no list of components to declare.

A scan has at most one component, taken from, in this order:

1. the `component` argument of `validateBuildWithFindings`;
2. else the report: the top-level `component` of the [neutral format](#neutral-format), or the
   `run.properties.yontrack.component` of a [SARIF](#sarif-21) file. A [Trivy](#trivy-json) report
   has none: its `Target` is the scanned image or lockfile, not a part of your project;
3. else none: the scan is **untagged**, which is not an error. Nothing changes for a project which
   never sends a component.

The component is trimmed, keeps its case, and has at most 100 characters; a blank one is the same as
none.

The component is **not** part of the identity of a finding, which stays its scanner, its external ID
and its location: it is recorded on each [observation](#the-model). A job which starts sending a
component, or changes it, keeps its findings — none is resolved and opened again — and the same CVE
reported by the scans of two components is one finding, carrying both components. The scans of two
components are usually two validation stamps, and the exposure of a finding is per branch and stamp
anyway.

A report covering several components is posted once per component: one scan, one component.

### Neutral format

The `findings` format is Yontrack's own. It is the one to use when writing a converter for a scanner
Yontrack does not read natively — or for anything else, such as the alerts of a code hosting
service.

```json
{
  "scanner": "zap",
  "kind": "DAST",
  "findings": [
    {
      "externalId": "10038",
      "location": "",
      "severity": "MEDIUM",
      "rawSeverity": "Medium",
      "title": "Content Security Policy (CSP) Header Not Set",
      "url": "https://www.zaproxy.org/docs/alerts/10038/",
      "fixedVersion": null,
      "installedVersion": null,
      "acceptance": {
        "statement": "Served behind a proxy setting the header",
        "expiresAt": "2026-12-31",
        "source": "security/dast/suppressions.yaml"
      }
    }
  ]
}
```

| Field                                 | Required | Description                                                        |
|---------------------------------------|----------|--------------------------------------------------------------------|
| `scanner`                             | (1)      | Name of the scanner                                                |
| `kind`                                | (1)      | `IMAGE`, `CODE`, `SECRETS`, `DAST`, `DEPENDENCIES` or `OTHER`      |
| `component`                           | No       | [Component](#component-of-a-scan) of the project the scan covered. The argument wins |
| `findings`                            | Yes      | List of findings, possibly empty                                   |
| `findings[].externalId`               | Yes      | ID given by the scanner: a CVE, a rule ID…                         |
| `findings[].location`                 | Yes      | Where the finding is, possibly empty. See the conventions below    |
| `findings[].severity`                 | Yes      | `CRITICAL`, `HIGH`, `MEDIUM`, `LOW` or `UNKNOWN`                   |
| `findings[].title`                    | Yes      | Short description                                                  |
| `findings[].rawSeverity`              | No       | Severity as given by the scanner                                   |
| `findings[].url`                      | No       | Link to the description of the finding                             |
| `findings[].installedVersion`         | No       | Version of the package found by the scan                           |
| `findings[].fixedVersion`             | No       | Version of the package fixing the finding                          |
| `findings[].acceptance`               | No       | The finding is [accepted](#acceptance)                             |
| `findings[].acceptance.statement`     | Yes      | Why the finding is accepted, possibly empty                        |
| `findings[].acceptance.source`        | Yes      | Where the acceptance is recorded, for example a file of your repository |
| `findings[].acceptance.expiresAt`     | No       | Date the acceptance expires, as `yyyy-MM-dd`                       |

The component applies to the whole report: a finding has no component of its own.

(1) Required either in the report or as an argument of the call. The argument wins. The CLI always
passes `--kind`, which is mandatory there, and passes `--scanner` when given.

The values of `kind` and `severity` are case-sensitive, and **unknown fields are rejected**: the
format has no place for a secret value, and a converter cannot add one by mistake.

The JSON schema of this format, with the key `findings`, can be downloaded from the _Resources_ page
of the user menu — see [JSON schemas](../../appendix/json-schemas.md).

#### Location conventions

The location is part of the identity of a finding: a scan reporting another location for the same
issue makes another finding. For a converter to produce stable findings, follow these conventions:

| Kind of finding            | Location                                               | Example                        |
|----------------------------|--------------------------------------------------------|--------------------------------|
| A dependency, a package    | Its package URL, without version nor qualifiers        | `pkg:npm/lodash`               |
| A code issue               | The path of the file, without line nor column          | `src/main/java/App.java`       |
| A DAST rule                | Empty: the rule is the finding                         | `""`                           |
| A secret                   | The number of the alert in the provider, never the value | `42`                         |

Several entries with the same external ID and location in one report are merged into one finding,
keeping an unaccepted entry before an accepted one, then the most severe one.

### SARIF 2.1

`sarif` reads the [SARIF 2.1](https://docs.oasis-open.org/sarif/sarif/v2.1.0/sarif-v2.1.0.html)
format, written by CodeQL, Semgrep, Trivy and many others.

The `kind` must be given with the call: a SARIF file cannot say whether it comes from the scan of an
image, of a file system or of dependencies. It applies to all the runs of the file.

| Finding          | Read from                                                                                                   |
|------------------|-------------------------------------------------------------------------------------------------------------|
| scanner          | `runs[].tool.driver.name`, lowercased — `CodeQL` gives `codeql`. Required as argument when the file has no run, a run has no name, or the runs have different names |
| external ID      | `result.ruleId`, else the ID of its rule                                                                   |
| location         | The `artifactLocation.uri` of the first location of the result, **without its region**: no line, no column. Empty when there is none |
| title            | `shortDescription` of the rule, else its `name`, else its ID                                                |
| URL              | `helpUri` of the rule                                                                                       |
| severity         | See [below](#sarif-severity)                                                                                |
| acceptance       | See [below](#sarif-acceptance)                                                                              |

The [component](#component-of-a-scan), when not given with the call, is read from the
`yontrack.component` property of the runs:

```json
{
  "version": "2.1.0",
  "runs": [
    {
      "tool": { "driver": { "name": "CodeQL" } },
      "properties": {
        "yontrack": { "component": "frontend" }
      },
      "results": []
    }
  ]
}
```

All the runs giving one must give the same; when they disagree, the report is rejected, and the
component must be passed with the call. The `run.automationDetails.id` is **not** read: GitHub code
scanning reads everything before its last `/` as the _category_ of the analysis, a convention which
also carries other things — CodeQL's `/language:java` — and is no name of a part of your project.

Because the location has no line, several results of one rule in one file make **one** finding:
moving code around does not open new findings.

Results whose `kind` is `pass` or `notApplicable`, and results whose `baselineState` is `absent`,
are skipped.

!!! note

    Yontrack **never reads** the `message` of a result, nor the `snippet` or `contextRegion` of its
    locations. That is where a secret scanner puts the secret.

#### SARIF severity

The severity follows what GitHub code scanning shows:

1. a `security-severity` score in the `properties` of the result, else of its rule:

    | Score        | Severity   |
    |--------------|------------|
    | 9.0 and more | `CRITICAL` |
    | 7.0 to 8.9   | `HIGH`     |
    | 4.0 to 6.9   | `MEDIUM`   |
    | above 0      | `LOW`      |

2. else, the `level` of the result, else the default level of its rule:

    | Level              | Severity  |
    |--------------------|-----------|
    | `error`            | `HIGH`    |
    | `warning`          | `MEDIUM`  |
    | `note`             | `LOW`     |
    | `none`, or absent  | `UNKNOWN` |

The raw severity records what was read: `security-severity=7.5` or `level=error`.

#### SARIF acceptance

A result is accepted when one of its `suppressions` has the status `accepted`, or no status, and
none of them is `underReview` or `rejected`.

* the statement is the `justification` of the suppression
* the source is the file of the suppression when it has a location, else `SARIF suppression (<kind>)`,
  for example `SARIF suppression (inSource)`
* there is no expiry: SARIF has no field for it

### Trivy JSON

`trivy` reads the JSON report of [Trivy](https://trivy.dev/) (`--format json`, schema version 2).

**Only the vulnerabilities are read** (`Results[].Vulnerabilities[]`). The secrets, the
misconfigurations and the licenses are ignored — Trivy's secret results carry the matched text.

The `kind` must be given with the call, since the same report is written for an image, a file system
or a repository. The scanner is `trivy`, unless given with the call. The
[component](#component-of-a-scan) can only be given with the call: `Results[].Target` is not read
as one.

| Finding           | Read from                                                                                 |
|-------------------|-------------------------------------------------------------------------------------------|
| external ID       | `VulnerabilityID`                                                                         |
| location          | `PkgIdentifier.PURL`, without version nor qualifiers. When there is no package URL, `PkgName` — which is **not** a package URL |
| installed version | `InstalledVersion`                                                                        |
| fixed version     | `FixedVersion`                                                                            |
| severity          | `Severity`, whose values are Yontrack's — including `UNKNOWN`                              |
| raw severity      | `Severity (SeveritySource)`, for example `HIGH (nvd)`                                      |
| title             | `Title`, else the external ID                                                             |
| URL               | `PrimaryURL`                                                                              |

**Acceptance** is read from the `ExperimentalModifiedFindings` of a result — which Trivy writes only
when run with `--show-suppressed` — for the vulnerabilities whose `Status` is `ignored` (from an
ignore file) or `not_affected` (from a VEX document):

* the statement is the `Statement` of the modified finding
* the source is its `Source`, for example `.trivyignore.yaml`
* there is no expiry: Trivy does not report it. Trivy itself stops honouring an expired entry, and
  the finding then comes back as exposed at the next scan.

!!! note "Why Trivy JSON rather than Trivy's SARIF"

    Trivy's SARIF output gives as location the path of the package or the scanned target, never the
    package URL, and the CVE as rule. One CVE in two packages of the same image would then collapse
    into one finding, and the installed version would be lost. Trivy JSON keeps them apart.

## Acceptance

Yontrack does not decide which findings are acceptable: the decision stays with the files your
scanners read — a `.trivyignore.yaml`, a VEX document, a SARIF suppression, the dismissals of your
code hosting service — and Yontrack reads it from the report.

An accepted finding:

* is counted apart, as _accepted_, and never trips a threshold of its validation stamp
* is shown with its statement, its source and its expiry
* fires no event when it is first seen already accepted
* is shown as exposed once its acceptance has expired, and counts again in the thresholds from the
  next scan

## License

The reading of **native scanner formats** — SARIF and Trivy JSON, and any native format to come — is
under license, as the feature `extension.findings.native-formats` ("Native scanner formats").

Without it:

* a report in the `sarif` or `trivy` format is rejected, naming the feature, and no validation run is
  created: the step of your pipeline fails
* everything else keeps working: the neutral `findings` format, the findings pages, the search, the
  events, the GraphQL API

A license which lapses stops the new native reports only. The findings already stored stay
readable, and keep being resolved by scans sent in the neutral format.

## Worked examples

### Trivy image scan

Scan the image into a JSON report, including the accepted vulnerabilities:

```bash
trivy image \
    --format json \
    --output trivy.json \
    --show-suppressed \
    --ignorefile .trivyignore.yaml \
    my-registry/my-app:1.2.3
```

To accept a vulnerability, record it in an ignore file, passed to the scan with
`--ignorefile .trivyignore.yaml`:

```yaml
vulnerabilities:
  - id: CVE-2022-1471
    statement: SnakeYAML is only used to read our own configuration files
    expired_at: 2026-12-31
```

Then send the report:

```bash
yontrack validate --validation SECURITY.IMAGE \
    findings \
        --format trivy \
        --kind IMAGE \
        --report trivy.json
```

The `SECURITY.IMAGE` run is then `FAILED` if the image has a `CRITICAL` vulnerability, `WARNING` if
it has a `HIGH` one, with the thresholds of the [configuration above](#the-validation-stamp-type).
`CVE-2022-1471` is counted as accepted until the end of 2026 — after which Trivy stops ignoring
it, and the next scan reports it as exposed.

!!! tip

    Without `--show-suppressed`, the accepted vulnerabilities are simply not in the report, and
    Yontrack sees them as absent: they are resolved rather than accepted.

### CodeQL

In a GitHub workflow, let CodeQL write its SARIF files to a directory, and send the one of each
language:

```yaml
- name: CodeQL analysis
  uses: github/codeql-action/analyze@v4
  with:
    output: codeql-results

- name: Findings
  run: |
    yontrack validate --validation SECURITY.CODE \
      findings \
        --format sarif \
        --kind CODE \
        --report codeql-results/java.sarif
```

CodeQL's security queries give a `security-severity` to their rules, so the severities are the ones
GitHub code scanning shows. The scanner is `codeql`, the external ID the ID of the query, such as
`java/sql-injection`, and the location the file.

!!! note

    The alerts dismissed in GitHub code scanning are **not** in the SARIF file: CodeQL does not know
    about them. Sent as SARIF, they come back as exposed. When the dismissals must count, read the
    open and dismissed alerts from the code scanning API instead, and send them in the
    [neutral format](#neutral-format), a dismissal becoming an acceptance.

## Reading the findings

Seeing the findings of a project requires the `ProjectFindingsView` function on this project, on top
of seeing the project itself.

By default, every built-in role which can see a project can see its findings. The function is kept
apart so that it can be withheld from a role — for example, when the DAST findings of a live
deployment are sensitive.

In the UI:

* the **Security** section of the project page shows the open findings by severity, the number of
  accepted and resolved ones, and the branches with open findings. Each figure opens the findings
  page, filtered. The branches outside the [branching model](#project-roll-up) of the project come
  last, greyed, under *Outside the branch model, not counted in the totals*: their findings are
  not in the counts above, so that no branch which counts ever shows more findings of a severity
  than the project.

    ![Security section of a project](findings-project-security.png)

* the **findings page** of the project lists them, filtered by severity, state (open, accepted,
  resolved), branch, scanner, kind and [component](#filtering-by-component). Its **Components**
  column gives the components of the scans which observed each finding, `—` when none. Its
  **Exposed for** column says how long each finding has
  been exposed:
    * for a finding still exposed, the duration of its longest ongoing period on one branch for one
      stamp — the figure the finding page gives per row — over the branches which count for the
      project, or over the filtered branch only. An age bar comes before it, on a log scale from an
      hour to a year, so that the bars of every page compare; it is amber when that exposure is
      accepted. Hovering it gives the branch, the stamp, the start, and whether it is accepted or
      reopened;
    * for a fixed finding, `fixed after X`, X being the length of its last
      [exposure episode](#exposure-episodes) — what it contributed to the remediation time.

    Clicking the header of the column sorts the findings by it, the longest exposed first, across
    all the pages, and goes back to the first page; findings exposed for as long keep the default
    order. The findings without any ongoing period — the fixed ones, or the ones not exposed on the
    filtered branch any more — come last, in the default order. The sort goes in the URL, with the
    filter, and clicking the header again goes back to the default order: the most severe first,
    then the most recently seen.

    ![Findings of a project](findings-project-findings.png)

* the **finding page** shows a finding, where and when it was first seen — branch and build — its
  acceptance with statement and expiry, and the link to its description, then:
    * its **exposure timeline**: one lane per branch and stamp, a bar per period, red while exposed,
      amber while accepted, ending on a green dot when fixed, with the builds at its ends. A
      [build filter](#reading-a-fix-against-a-build-filter) can say when a fix counts;
    * its **exposure per branch**: for the current period of each branch and stamp, the build it
      was discovered in, the build it was fixed in, and how long it has been exposed, with the
      earlier periods of a reopened finding. Its header links to the remediation time of the project
      on its [scorecard](../../scorecard/scorecard.md#security-readings). In the timeline as in this
      table, the branches outside the [branching model](#project-roll-up) of the project come last,
      greyed, under *Outside the branch model, not counted*: the finding is still exposed there, but
      they do not count toward its state in the project. A project without a branch model has every
      branch counting, and nothing set apart;
    * its **history**, the most recent first: its discovery, its exposure on other branches, its
      fixes and reopenings with their builds, the changes of its acceptance — accepted, withdrawn,
      expired — and, between them, its observations, grouped, which expand into the scans, each
      with its component. The exposure per branch gives the component of the latest scan of each
      branch and stamp.

    Below, a vulnerability fixed on `main` and still exposed on `release-2.3`:

    ![A finding](findings-finding.png)

* the **Findings** command of a branch page leads to the findings open on this branch. Its badge
  gives their number, in the colour of the most severe one, and hovering it spells them out —
  `3 open findings: 1 critical, 2 high`. The command appears once a finding has been reported on the
  branch; with nothing open, it carries no badge.

    ![Findings command of a branch](findings-branch-command.png)

* the **findings page of a build** lists the findings of the latest scan of each of its stamps, one
  row per finding, with the new ones since the previous scans, and the components of these scans.
* the page of a **validation run** lists the findings of this scan, and names its component:
  `trivy · IMAGE · frontend`.
* both findings pages [export](#exporting-findings) their filtered findings as SARIF, HTML or CSV.
* the **search** finds a finding by its external ID: searching `CVE-2021-44228` lists the projects and
  branches where it is exposed or accepted, and leads to the finding page, or to the
  [finding across projects](#finding-across-projects).
* the [**Finding across projects**](#finding-across-projects) page follows an external ID across all
  the projects.
* the **findings fan-out** of an [estate](../../scorecard/estate-view.md#findings-fan-out) lists the
  projects of the estate reporting an external ID, with the state of the finding in each and the
  branches exposing it.
* the [security readings](../../scorecard/scorecard.md#security-readings) of the delivery scorecard
  read the scans and findings of a project: its security maturity, how long its `CRITICAL` and
  `HIGH` findings stay open, and how many are open past the targets of its estates.

### Filtering by component

On a project whose scans name [components](#component-of-a-scan), the findings page of the project
and the findings page of a build have a **Component** filter, listing the components of the project
and *No component*:

* a component lists the findings observed at least once by a scan of this component — for a build,
  by one of the scans of this build;
* *No component* lists the findings never observed by a scan having a component — for a build, in
  the scans of this build. A finding reported by an untagged scan and by a tagged one is not in it.

The components of a finding are read from its observations, which go with their builds: once the
builds of its tagged scans are purged, a finding no longer has their components, and a finding
which only had those reads as having no component. The scans of a disabled branch do not count either.

On a project which never sent a component, the filter is hidden. The
[finding across projects](#finding-across-projects) page has no such filter: the names of the
components are those of each project.

In GraphQL, the `findings` of a project and of a build take `component` and `noComponent: true` in
their filter — one or the other — and `Project.findingComponents` lists the components of the
project.

Everywhere a number of findings is given by severity, it is a tag in the colour of the severity —
red for critical, orange for high, gold for medium, blue for low, grey for unknown — which names the
severity as well: `Critical 3`, or `C 3` where space is short. A severity without any finding is
shown muted.

### Exporting findings

The findings page of a project and the findings page of a build both have an **Export** button,
next to their filters, which says how many findings it exports: `Export 123 findings`. It exports
**every finding matching the filter of the page** — not only the page shown — in the order of the
page, as one of:

| Format          | For                                                              | File      |
|-----------------|------------------------------------------------------------------|-----------|
| **SARIF**       | code scanning tools: GitHub, Azure DevOps, DefectDojo, SonarQube | `.sarif`  |
| **HTML report** | reading, sharing, and printing as a PDF                          | `.html`   |
| **CSV**         | spreadsheets, one row per finding                                | `.csv`    |

The file is named after what it exports and when, in UTC:
`findings-<project>-<yyyyMMdd-HHmmss>.<ext>` for a project,
`findings-<project>-<branch>-<build>-<yyyyMMdd-HHmmss>.<ext>` for a build.

Exporting needs the same right as reading the findings: `ProjectFindingsView` on the project.
Without it, the export is refused.

#### Maximum number of findings

An export holds at most **5 000** findings, the first ones of the page — the number of results per
run GitHub code scanning keeps of a SARIF file. The administrators can change this maximum with the
`ontrack.config.extension.findings.export.max-rows` setting (see the
[configuration properties of the findings](../../generated/configurations/net.nemerosa.ontrack.extension.findings.export.FindingsConfigProperties.md)).

When more findings match the filter, the export is **truncated**:

* the button warns about it before anything is downloaded;
* the HTML report says so above its table, the SARIF file in the `truncated` property of its runs;
* the response carries the `X-Yontrack-Export-Truncated: true` header.

The counts of the HTML report, and the `total` of the SARIF runs, are those of all the matching
findings, beyond the maximum included.

#### SARIF

The export is a SARIF 2.1.0 file which validates against the OASIS schema, and which Yontrack itself
can [read back](#sarif-21):

| SARIF                                        | From                                                                                       |
|----------------------------------------------|--------------------------------------------------------------------------------------------|
| one `run` per scanner                        | `tool.driver.name` is the scanner; without any finding, one run of the `yontrack` tool, without results |
| `run.automationDetails.id`                   | `yontrack/<project>/<scanner>/`, or `yontrack/<project>/<branch>/<build>/<scanner>/`       |
| one `rule` per external ID                   | `id` the external ID, `shortDescription` the title, `helpUri` the link when it is `http(s)` |
| `result.ruleId`                              | the external ID                                                                            |
| `result.message.text`                        | built from the title, the location and the versions: `<title> in <location> (installed X, fixed Y)` |
| `result.level`                               | `error` for critical and high, `warning` for medium, `note` for low, `none` for unknown    |
| `properties.security-severity`               | the score of the scanner when it matches the severity, else 9.5, 8.0, 5.5 or 2.0           |
| `locations[].physicalLocation.artifactLocation.uri` | the location, percent-encoded when it is no URI — the location as it is then in `properties.yontrack.location`; a purl is also a `logicalLocation` of kind `package`; no region |
| `partialFingerprints.yontrackFinding/v1`     | a hash of the scanner, the external ID and the location: stable across exports             |
| `suppressions`                               | an accepted finding, its acceptance holding: `external`, `accepted`, its statement as `justification`, its expiry and source in its `properties` |
| `baselineState`                              | for a build, `new` for a new finding, `unchanged` otherwise; for a project, `absent` for a resolved finding |
| `properties.yontrack`                        | on a result: its page, state, versions, raw severity, stamps; on a run: the scope, the filters, when, by whom, and whether it is truncated |
| `result.properties.yontrack.components`      | the components of the finding, as in the *Components* column of the page: of all its observations for a project, of the scans of the build for a build. An array, possibly empty |

A finding is accepted, or resolved, in the project — or on the branch, when the findings page of a
project is filtered on one, as its filter reads the state there; on the branch of the build, for a
build. A finding open in the project is never suppressed, even when an acceptance holds for it on
another branch.

The components are on each result only: a project export spans many scans, so the export never
writes a `run.properties.yontrack.component` which would tag the scans of a file read back.

The message of a scanner is never in the export: Yontrack does not store it, since that is where a
secret scanner puts the secret.

#### HTML report

The HTML report is a single file, which opens without Yontrack: the scope, when and by whom it was
generated, the filters, the counts by severity and state — on the branch of the build, or of the
filter of a project — and the table of the findings with the
columns of the page, *Components* included, `—` for a finding without any. It holds no script and loads nothing — no font, no image — and its links go to
`http` and `https` addresses only.

It is laid out to print: A4 landscape, the header of the table on every page, no finding cut across
two pages, and the scope and the page number at the bottom. *Print → Save as PDF* in the browser
gives the PDF of the findings.

#### CSV

The CSV file has one row per finding. Its `components` column gives the components of the finding,
sorted and joined with `; ` — `backend; frontend` —, empty when it has none.

#### From a pipeline

The exports are REST end points, with the parameters of the query of the pages:

* `GET /rest/extension/findings/project/<id>/export?format=sarif|html|csv`, with `severity`,
  `state`, `branch`, `scanner`, `kind`, `component` or `noComponent=true`, and `sort` (`DEFAULT` or
  `EXPOSED_FOR`);
* `GET /rest/extension/findings/build/<id>/export?format=sarif|html|csv`, with `severity`, `kind`,
  `scanner`, `validationStamp`, `newOnly`, and `component` or `noComponent=true`.

Authenticated with a [token](../../security/tokens.md) — for example, the SARIF file of the new
findings of a build:

```bash
curl --fail-with-body \
  -H "X-Ontrack-Token: $YONTRACK_TOKEN" \
  --output findings.sarif \
  "$YONTRACK_URL/rest/extension/findings/build/$BUILD_ID/export?format=sarif&newOnly=true"
```

### Finding across projects

*Finding across projects*, in the **Information** group of the user menu, follows one external ID —
a CVE, a rule ID, any other — across all the projects of the instance: which ones report it, on
which branches, since when. **In all projects →** leads to it from the finding page, beside the
external ID, and from each finding in the search results. It requires no license.

It opens on a search box and an explanation. Search with a part of the external ID, ignoring case:

* when only one external ID contains the text, its fan-out opens right away;
* when several do, up to 20 of them are listed, the one open in the most projects first, each with
  the number of projects where it is open, accepted and resolved. Each opens its fan-out, from which
  *Findings containing "…"* goes back to the list.

The fan-out has one row per finding — a project has one per scanner and location — grouped by
project, the projects where it is open first, then the ones where it is accepted, then the ones
where it is resolved. All of them are listed, without pagination. **Branches** gives the branches of
each finding:

* the ones exposing it, each since the start of its exposure, and *accepted until* the expiry of its
  acceptance — or *accepted without expiry*. A branch exposed on any of its stamps stays exposed;
* then the ones where it is resolved, once all their stamps are, with the latest date of their
  resolutions.

The page is shared by its address: `/extension/findings/fan-out?finding=CVE-2024-38816` opens the
fan-out of `CVE-2024-38816`, `?search=cve-2024` the findings whose external ID contains `cve-2024`.
In the demo, `CVE-2024-38816` is reported in several projects, and is fixed on the `main` branch of
`petclinic-billing` while it is still exposed on its `release-2.3` branch.

What the page does not list:

* the projects whose findings you are not granted the view of (`ProjectFindingsView`). They are left
  out silently: no count says that some are hidden;
* the [disabled branches](#disabled-branches), and the findings exposed only on them;
* the deleted branches and projects: their exposures are deleted with them. A finding whose branches
  have all been deleted stays in its project, which reads as resolved, without any branch to list.

The same table is the [findings fan-out of an estate](../../scorecard/estate-view.md#findings-fan-out),
over the projects of the estate.

The API is the root `searchedFindings(text, size)` query, then `findings(externalId)`.

### Reading a fix against a build filter

The finding page says which build fixed a finding on each branch, but this build may never have been
promoted anywhere. *A fix counts once a build matches*, above the exposure timeline, reads the end of
each period against the builds which count for you, using the
[build filters](../../concepts/branch-views/index.md) you know from the branch page. Pick *New filter*, or copy
the criteria of a filter saved on one of the branches of the finding.

The **boundary** of a period is the first build, in build order, at or after the build which ended the
period, which matches the filter and comes before the next period starts. Dates do not decide this: an
older build promoted after the fix still contains the finding, and does not count. A matching build
which was never scanned does count. Its time is when the build started to match: its first promotion
to the level, its first run of the stamp with the status, or its creation for any other criterion, the
latest when there are several, and never before the end of the period.

Only the criteria which test a single build can be used. The number of builds is ignored, as a limit
would lose the matching build. The *since* criteria cannot be used, as their result moves with the head
of the branch: a saved filter using them is listed, but cannot be selected.

A period which ended has one of four outcomes, each said in words as well as on the bar:

| Outcome | When | Timeline | *In a matching build* |
|---|---|---|---|
| Matched | A build matches | Red to the scan fix (hollow dot), hatched to the matching build (solid dot) | The build, and when it started to match |
| None yet | No build matches, and the finding has not come back | Hatched to now, with no solid dot | *None yet* |
| Not reached | The finding came back before any build matched | Hatched to the reopening | *Not reached*, and where it was reopened |
| Doesn't apply | The promotion level or the stamp does not exist on this branch, or the regular expression is not valid | Red to the scan fix, with no hatching | *Doesn't apply*, and why |

When the matching build is the fixing build itself, there is no hatched stretch: one solid dot at the
fix. While a filter is active, a solid dot only ever means a fix in a matching build.

*Exposed for* keeps the duration given by the scans, and adds the filtered one as a second line.

One filter applies to all the lanes, by name. It is a personal view setting: it is kept in your browser
for all the findings of the project, apart from the filters of the branch page, and *Permalink* gives a
link to it. Nothing is stored on the server.

!!! note

    The filter is a way of reading the page. It changes the *Exposure timeline* and *Exposure per branch*
    sections only. The state of the finding and its resolution, its history, the findings of the project,
    the remediation time and the scorecard stay on what the scans say, whatever the filter.

### Dashboard widgets

Two [dashboard](../../dashboards/index.md) widgets show the findings on the home page — see
[their reference](../../dashboards/widgets/findings.md) for their keys and configuration:

| Widget               | Configuration                                  | Shows                                                                                       |
|----------------------|------------------------------------------------|---------------------------------------------------------------------------------------------|
| **Project findings** | A project, and whether to show its branches    | The open findings of the project by severity, the accepted and resolved ones and, optionally, the branches with open findings among those which count for the project |
| **Branch findings**  | A branch                                       | The findings open on the branch by severity, and the ones accepted and resolved on it. A disabled branch, which does not count for the project, still shows its own findings |

![Findings widgets](findings-widgets.png)

Each figure opens the findings page, filtered. A widget tells a user who cannot see the findings of
the project so, rather than showing zeros, and says when no finding has been reported at all.

!!! note

    The [mobile UI](../../mobile/index.md) does not show findings, nor dashboards.

Through the [GraphQL API](../../api/graphql.md):

* `Project.findings(filter, sort)` lists the findings of a project, paginated, most severe first, with
  the same filters as the findings page; `sort: EXPOSED_FOR` sorts them the longest exposed first
* `Finding.exposedFor(branch)` says how long a finding has been exposed: its longest ongoing period,
  with its branch, stamp, start, and whether it is accepted or reopened, and the length of its last
  exposure episode — over the branches which count for the project, or over the given branch
* `Project.findingsSummary` gives the counts the Security section shows
* `Branch.findingsSummary` gives the counts of one branch: its open findings by severity, the number
  of its accepted and resolved ones, and whether a finding has ever been reported on it
* `ValidationRun.findings` lists the observations of a scan
* `Finding.firstSeenIn` and `Finding.resolvedIn` give where and when a finding was first seen, and
  resolved in its project: branch, stamp, run and build
* `FindingExposure.periods` lists the periods of an exposure, with their builds, their duration and
  their accepted stretches
* `FindingExposurePeriod.boundary(filter)` reads a period which ended against a build filter: its
  `status`, and its `build`, `time`, `durationSeconds` or `reason`. See
  [Reading a fix against a build filter](#reading-a-fix-against-a-build-filter)
* `Finding.history` lists the history of a finding, paginated, and `Finding.observations` takes a
  branch, a stamp and a time range to expand a group of it
* `findings(externalId)` lists the findings with this external ID, across all the projects you can
  see the findings of
* `finding(id)` gets one finding

## Events

Two [events](../../generated/events/index.md) follow the exposure of findings on branches:

* [`security_finding_new`](../../generated/events/event-security_finding_new.md) - a finding becomes
  exposed on a branch where it was not. When it was there before — resolved, or accepted — its
  `REOPENED` field is `true`.
* [`security_finding_resolved`](../../generated/events/event-security_finding_resolved.md) - a finding
  exposed on a branch is no longer reported by the latest scan of its validation stamp there.

The events speak for the branch, all its validation stamps together: a finding reported by two
stamps of a branch is new when the first one reports it, and resolved when neither does any more.

A [disabled branch](#disabled-branches) sends none of them, and enabling it sends nothing for what
happened in the meantime.

Their entity is the branch. A [subscription](../notifications/index.md) on the `main` branch
answers "tell me of any new finding on `main`", and one on the project sees all its branches.

The keywords of a subscription are matched against the values of the event, so they can narrow it
down: `critical` keeps the `CRITICAL` findings only, `codeql` the findings of CodeQL. All the
keywords of a subscription must match, so one subscription follows one severity.

There is no event per observation: scanning a build which reports the same findings as the previous
one sends nothing.

## Metrics

The time taken to read and store a report, and its number of findings, are published as
[metrics](../../generated/metrics/net.nemerosa.ontrack.extension.findings.metrics.FindingsMetrics.md),
tagged by format.
