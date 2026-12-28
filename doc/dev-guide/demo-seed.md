# Demo seed and reset

The demo environment's state is a function of the build, not an accumulation. An
accumulating demo drifts until nobody knows what state it is in, so every deployment resets
it: the seed program deletes everything and recreates the dataset.

The reset goes **through the Yontrack API**, not the database. No Postgres hooks, no PVC
churn, and no dependency on ArgoCD sync timing — a Helm pre-upgrade hook would fire on
*every* sync, so an unrelated values tweak would silently destroy the demo.

Settings stay covered by CasC and users live in Keycloak, so projects, environments, labels,
estates, dashboards, widget definitions and the dataset's two registered agents are the only things
the seed has to reset. What they have in common is that
they outlive a project deletion: a label is global and carried by several projects, so
deleting every project leaves every label behind. The one HTTP configuration of the dataset,
`demo-deployments`, outlives them too; rather than deleted, it is overwritten - see
[The HTTP call](#the-http-call).

The token it runs with needs admin-level rights: it deletes projects, manages environments
and labels (`LabelManagement`), shares dashboards and widget definitions (`DashboardSharing`),
deletes the shared definitions of anybody (`DashboardGlobal`), and creates an account
group (`AccountGroupManagement`) which it grants project roles to. It also generates a
second token for its own account, `ci-demo`, which the audit trail demo is created through, and
revokes it at the end of the reset - see [The audit trail](#the-audit-trail) below.

## Running it

```bash
export YONTRACK_URL=https://demo.dev.yontrack.com
export YONTRACK_TOKEN=<a token on that instance>
./gradlew :ontrack-demo-seed:run
```

Against the local dev stack, read the port out of `.yontrack-dev/instance.env` (see
[DEVELOPMENT.md](../../DEVELOPMENT.md)) and point `YONTRACK_URL` at it.

`installDist` produces a standalone launcher, which is what a workflow uses so it does not
carry a Gradle build with it:

```bash
./gradlew :ontrack-demo-seed:installDist
ontrack-demo-seed/build/install/ontrack-demo-seed/bin/ontrack-demo-seed
```

The launcher runs on whatever `java` it finds, so it needs a JDK 25 on the `PATH` or a
`JAVA_HOME` pointing at one — the same JDK the rest of the build requires.

| Variable                  | Default              | Meaning                                            |
|---------------------------|----------------------|----------------------------------------------------|
| `YONTRACK_URL`            | _required_           | Instance to reset                                  |
| `YONTRACK_TOKEN`          | _required_           | API token on that instance                         |
| `DEMO_SEED_REPOSITORY`    | `.`                  | Checkout the changelog is read from                |
| `DEMO_SEED_CHANGELOG_MAX` | `25`                 | How many commits the changelog project shows       |
| `DEMO_SEED_URL_PATTERN`   | demo or local hosts  | Which instances the program is allowed to wipe     |

### The URL guard

The program deletes **every** project on whatever it is pointed at, and a production URL
differs from the demo's by a few characters. It therefore refuses to run against anything
that is not a `demo.` host or a local instance. Naming another instance is possible through
`DEMO_SEED_URL_PATTERN`, which is the difference between a decision and an accident.

### What the target instance must have

The dataset is not self-contained: it can only reference features the target instance
actually runs. Four of them are off by default, are on automatically in the `dev` profile —
so the local dev stack needs nothing — and must be switched on explicitly anywhere else,
which for the demo means an environment variable in its Helm values:

| Feature | Property | Helm value |
|---------|----------|------------|
| **Simulated gate** node executor (`executorId: mock`), which the two staging slot workflows are built on | `ontrack.config.extension.workflows.mock.enabled` | `ONTRACK_CONFIG_EXTENSION_WORKFLOWS_MOCK_ENABLED` |
| **Mock Jenkins** notification channel (`mock-jenkins`), which the two Jenkins jobs of the CANARY promotion workflow run on | `ontrack.config.extension.jenkins.mock.enabled` | `ONTRACK_CONFIG_EXTENSION_JENKINS_MOCK_ENABLED` |
| **Mock SCM**, which the change logs of `petclinic`, `petclinic-vets` and `audit-trail-demo` are read from, and which gives `petclinic-billing` its branch model | `ontrack.config.extension.scm.mock.enabled` | `ONTRACK_CONFIG_EXTENSION_SCM_MOCK_ENABLED` |
| **Mock deployment API**, which the GOLD promotions of `petclinic`'s `main` start their deployments on, through the `http` channel | `ontrack.config.extension.notifications.http.mock.enabled` | `ONTRACK_CONFIG_EXTENSION_NOTIFICATIONS_HTTP_MOCK_ENABLED` |

The mock Jenkins needs no Jenkins configuration: a `mock-jenkins` node naming a configuration the
instance does not have runs on a mock Jenkins of that name (`demo-jenkins` for the demo), because
the connection test of a real Jenkins configuration would refuse any URL the demo could give it.
Its jobs live in the memory of each backend; only their build numbers suffer from a restart or from
several replicas, since what a workflow makes of a run is recorded in the database.

A licensed feature is needed as well, for the same reason:

| Feature | Licensed feature | Where it comes from |
|---------|------------------|---------------------|
| **Native scanner formats**, which the SARIF code scan of `petclinic-billing` is posted in | `extension.findings.native-formats` | The development licence enables it when the stack has the development key; a production licence has to include it |
| **Delivery scorecard**, which the two estates are | `extension.scorecard` | Same |
| **Environments**, which the "Demo production" estate reads up to, and which the deployment nodes of the CANARY workflow (`slot-pipeline-*`) need | `extension.environments` | Same |

Unlike the two properties, a missing licence is caught before the reset: the seed reads the
licence of the instance through `licenseInfo` and stops with "Nothing was deleted" when a
feature is not enabled, as it does when the mock SCM is off. On the development stack, that is
what happens without the development key (#2107): the `dev` profile then enables no licensed
feature. `DEVELOPMENT.md`, *The development key*, says where the stack looks for it.

The agent governance (`extension.agents`) is not checked: what it gates - *Assisted builds
require*, *Evidence from non-agents only*, the agent activity views - is configured whatever the
licence says, does nothing without it, and the views show their licence notice. The development
licence enables it, given the development key; the demo's needs yontrack/yontrack-infra-gitops#208. See [The agents](#the-agents).

The audit trail is the exception: what it needs does **not** stop the reset. Each piece is asked
before anything is deleted, and when the instance cannot offer it the part of the demo needing it
is left out, with a `Leaving out ...` line in the log saying why:

| What | Needed by | Without it |
|------|-----------|------------|
| The licensed feature `extension.audit-trail` | `audit-trail-demo` and `audit-trail-tampered` | Both projects are left out, with their slots and deployments |
| An evidence storage in state `OK` (`auditTrailStorageState`) - the `ontrack.extension.audit-trail.storage.*` properties, `auditTrail.storage.*` in the chart | The evidence of both projects | The evidence is left out; the rest of both projects is seeded |
| The demonstration tampering switch, `ontrack.extension.audit-trail.demo-tampering.enabled` (`ONTRACK_EXTENSION_AUDITTRAIL_DEMOTAMPERING_ENABLED`) | `audit-trail-tampered` | The project is left out |
| `/rest/extension/audit-trail/` routed to the backend | The evidence, which is uploaded as `multipart/form-data`, and the tampering, which is a REST end point | Both are left out, as above |

The switch is seen from outside through the permanent error message it raises, and the REST route
by asking `GET /rest/extension/audit-trail/keys` for the public keys: anything but a JSON array is
an ingress sending the call to the Next UI.

**The deployed instances do not route it yet.** The chart's ingress
(`charts/yontrack/templates/ingress.yaml` in `yontrack/yontrack-chart`) sends `/graphql` and
`/hook` to the backend and everything else to the Next UI, so on demo.dev the seed leaves out the
evidence and `audit-trail-tampered` whatever the storage and the switch say. What is missing is a
`/rest/extension/audit-trail` path to the backend service in that template - which is also what a
pipeline posting evidence from outside the cluster needs, demo or not. It is a change of the chart,
not of this repository.

Never turn the switch on for an instance tracking real deliveries: while it is on, every trail of
the instance proves nothing, and every page says so. The local dev stack leaves it off too; to see
the tampered project locally, restart the backend with it:

```bash
ONTRACK_EXTENSION_AUDITTRAIL_DEMOTAMPERING_ENABLED=true scripts/dev-stack.sh restart backend
```

`scripts/dev-stack.sh` passes its environment on to the backend, and the dev stack has its MinIO,
so the whole audit trail demo is then seeded.

A third one is for a long-lived instance, and **required** on one with several backend
replicas:

| Feature | Property | Helm value |
|---------|----------|------------|
| **Persistent mock SCM**, which keeps the seeded commits across a backend restart and shares them between the backend replicas | `ontrack.config.extension.scm.mock.persistent` | `ONTRACK_CONFIG_EXTENSION_SCM_MOCK_PERSISTENT` |

Without it the reset still works on a single backend; what is lost is everything between one
reset and the next restart — see [the change log](#the-change-log) below. With several
replicas, each one has a mock SCM of its own, and the reset fails as soon as it registers a
commit through one replica and points a build at it through another (#2099).

Without the simulated gate or the mock Jenkins, the reset stops before anything is deleted: the
seed asks the instance for its enabled workflow node executors and notification channels, and
names what is missing, ending with "Nothing was deleted". Without the mock SCM it stops the same
way, on a probe repository, and without the mock deployment API on the query `httpMockDeploymentsUrl`,
which exists only where it is enabled. The dataset validation cannot catch any of them, because it
checks the dataset against Yontrack's rules, not against the target's configuration.

None belongs on an instance tracking real deliveries: the first two let a workflow report a gate
or a pipeline as passed without anything having been verified, the mock SCM lets a project claim an
SCM that answers with whatever anyone posted to it, and the mock deployment API answers anyone
reaching the backend, without authentication, about deployments which never happened.

### The HTTP call

`petclinic`'s `main` shows the HTTP call channel (#2156): GOLD - a human approving the build for
release - starts its deployment. The level carries an `http` subscription (`PromotionLevelSpec.httpCalls`)
which POSTs a deployment of the build to `/deployments`, with the project, the build and the promotion
in a templated body, and polls the `Location` it is answered with (`response.headers['location']`) every
five seconds until `response.body.status` is `SUCCEEDED` - or `FAILED`, its failure condition. The API is
the instance's own **mock deployment API**, through the HTTP configuration `demo-deployments`, without
authentication. A mock deployment runs twelve seconds, so the notification record of every GOLD
promotion of the branch shows the POST and three polls.

- **The base URL is the instance's to tell.** The backend calls itself, so the URL has to reach the
  backend *from inside it*, and `YONTRACK_URL` is no answer: on a deployed instance it is the ingress,
  which routes `/graphql` and `/hook` to the backend and everything else to the Next UI, and the backend
  may not even resolve it. The seed asks the instance instead, through the GraphQL query
  `httpMockDeploymentsUrl`, which answers where the backend reaches itself - on `localhost`, on the port
  it is listening on, under its context path - and exists only where the mock deployment API is
  enabled: the same call is the check of [What the target instance must have](#what-the-target-instance-must-have).
  Nothing is configured on the seed's side for it, which is why there is no `DEMO_SEED_*` variable for
  it. It assumes a backend listening on its loopback in plain HTTP, which the demo's and the local ones do.
- **No authentication.** The mock deployment API answers anonymous calls where it is enabled, and only
  its own paths (`WebSecurityConfig.mockDeploymentWebSecurity`). It reads and writes nothing, and the
  demo's ingress does not route it from outside anyway.
- **The configuration is overwritten, not reset.** An HTTP configuration belongs to the instance, like
  a label, and outlives the projects: the seed saves `demo-deployments` before the projects - their
  subscriptions name it, and the server refuses one naming a configuration it does not have - deleting
  the one the previous reset left behind.
- **The seed waits for the calls**, once every promotion has been made, the ones held for the CANARY
  workflows included: it polls the `http` notification records of each GOLD build until they are over,
  and stops if one did not succeed. A call runs in the background, holding a notification queue
  consumer while it polls, and a reset leaving calls running - or failing unnoticed - is not the same
  demo twice.

`DemoHttpCallSeedTest` pins all of it. On the main branch only: the maintenance branch's GOLD builds
are not deployed any more, and every call is a few seconds more of the reset.

### The changelog project

One project is seeded from the real changelog since the last release — every commit between
the last release tag and `HEAD`, one build each — so the demo does not go stale between the
times someone remembers to extend the curated dataset.

That needs tags and history, so a workflow running the seed has to check out with
`fetch-depth: 0`. When git cannot answer — no tags, no history, no git — the seed prints a
warning and carries on with an empty changelog project. That is deliberate: a demo one
project poorer beats a reset that refuses to run. The cost is that it degrades quietly, so
a smoke test asserting the demo is fresh will not catch a checkout misconfigured this way;
the warning in the log is the only signal.

### The change log

`petclinic`, `petclinic-vets` and `audit-trail-demo` are the projects with an SCM, and it is the
**mock** one: the seed registers the commits behind the demo's change logs itself, rather than
pointing the projects at a real repository. A real Git configuration would trade a self-contained
reset for one depending on credentials and network egress.

`petclinic-billing` is on the mock SCM as well, without any commit, for its **branch model** alone
(`ScmSpec.branchingModel`): a project on the mock SCM has one only when its branching model
property says which, and its feature branch, outside of it, shows on the finding page as not
counted (#2301).

**A commit has an author.** A `CommitSpec` takes its message and a `DemoPerson`, and the author is
required because the mock SCM otherwise shows `unknown`. The people are fictional, on `example.com`,
and always people: the server reads the author of a commit to recognise assistants, so a bot or an
agent as an author would change the assisted reading of a build. An assistant is a co-author, in a
trailer of the message. Authors need no account on the instance: they are only text on the commit.

The commit subjects are conventional-commit ones on purpose. The semantic change log groups
commits by their type and `SemanticChangelogRenderingServiceImpl` drops every commit carrying
none, so a project writing subjects any other way demonstrates an empty semantic view — which
is why the change log is not on the `yontrack` project, whose subjects come from this
repository's own history and are overwhelmingly `#1234 Some message`.

**The demo's change log survives a backend restart only where the mock SCM is persistent.**
Unless `ontrack.config.extension.scm.mock.persistent` is set, the mock SCM keeps its
repositories in the memory of the backend (`InMemoryMockSCMStore`): a pod restart between two
resets then leaves the project pointing at a repository the mock SCM no longer has, and
another replica never had it. The build commit properties are in the database and survive, so
the change log is not empty — it **fails**, with `Repository petclinic not found`, and so do
the commit and issue info panels, until the next reset. Setting the property makes the mock
SCM keep each repository in the generic storage only (`StorageMockSCMStore`): every read goes
to the database and every change is written back, so every replica sees the same repositories
(#2099). That is what a demonstration instance wants; the local dev stack sets it already, so
`scripts/dev-stack.sh restart backend` keeps whatever the seed registered. What it writes is
an implementation detail of the mock SCM, not a storage format to depend on: it is there so
that a demo does not go blank, and a future version is free to ignore whatever it finds.

Because those repositories outlive the projects the reset deletes, the seed **empties the
repository** before registering anything in it. Commit ids are derived from the branch and the
position of the commit on it, so a second run registering on top of the first would give every
commit a different id.

The seed registers all of it **over GraphQL** — `mockScmRegisterCommit`,
`mockScmRegisterIssue`, `mockScmDeleteRepository` — and not over the REST endpoints of
`MockSCMController` beside them. A deployed instance is reached through an ingress that routes
`/graphql` and `/hook` to the backend and everything else to the Next UI, so a
`POST /extension/scm/mock/commit` against the demo answers 404 from the UI whatever the backend
is configured with. That is what broke the first demo smoke run after this landed. The REST
endpoints stay for what only ever runs inside the cluster: the Playwright fixture in
`ontrack-web-tests/ontrack/extensions/scm/scm.js` and the files, branches and pull requests the
acceptance tests use.

Being reachable from outside also means the mutations are not content with an authenticated
user: each one checks a global function, so the token the seed runs with has to be an
administrator's — which it already had to be, to delete projects.

## Adding to the demo

A feature is not done until the demo seed shows it — the definition of done in `CLAUDE.md`
states the rule; this section says how to satisfy it.

The dataset is declarative, in
[`DemoContent`](../../ontrack-demo-seed/src/main/java/net/nemerosa/ontrack/demo/seed/DemoContent.kt).
Adding to the demo means adding entries there, not steps to a procedure.

Two rules keep the demo reproducible, and
`DemoSeedTest.running it twice in a row yields the same demo state` enforces them:

- **Nothing varies between runs.** No counters, no random data, no wall-clock names. Build
  creation times are the one exception and are expressed relative to the run
  (`BuildCreation.DaysAgo`), so the demo always reads as recent work.
- **Anything named has a fixed identity.** The dashboards and their widgets carry hard-coded
  UUIDs, because Yontrack rejects a second dashboard of the same name unless the UUID
  matches — a fresh UUID would make the second run fail. A widget definition has its name, which
  its ID is derived from — see [The configurable widgets](#the-configurable-widgets).

`DemoDatasetValidation` checks the dataset against Yontrack's own rules — legal names, no
promotion to a level the branch does not declare, no link to a build that is never created,
no deployment a slot's admission rules would refuse — **before** the reset deletes anything,
and reports every problem at once. Destructive by design must not mean blank on failure.

### Security findings are scans, not statuses

`petclinic-billing` carries the security findings (#1867): a HIGH reported by the first builds of
`main`, fixed there by a dependency bump and still exposed on `release-2.3`; a CRITICAL under an
acceptance which expires 90 days after the reset; a code scan in SARIF with a HIGH accepted by a
suppression; and a MEDIUM reported by the first build of `main`, fixed by the next one and back two
builds later, where it stays - the reopened finding, whose exposure has two periods (#2040). It is a
MEDIUM so that the security readings of the scorecard, which read CRITICAL and HIGH findings only,
are not changed by it. On `main`, a third stamp scans the container image and reports the accepted
CRITICAL at the same location as the dependency scan, under the same acceptance: its state is unchanged,
and the findings of a build (#2299) list it once, reported by both stamps - `2.4.3` (`313`) shows it,
with `CVE_REOPENED` new since `2.4.2`. It is the only project of the demo whose scans name a
**component** (#2302): the dependency scans are tagged `backend` and the image scans `frontend`, so
that the accepted CRITICAL carries both, while the code scan stays untagged and is what *No component*
lists. The other projects send none, and their findings pages show no component filter. Its stamps - two on `release-2.3`, three on `main` - are
`security-findings` ones, and a build does not say what status they reached: it declares **scans** (`BuildSpec.scans`), each a list of findings, and the server computes
the status from them, as it does for any CI posting through `validateBuildWithFindings`.

Two MEDIUM findings show the build filter on the end of an exposure period (#2137), on the finding
page, with the filter *With promotion BRONZE*:

- **`CVE_REOPENED` is a matching build after a hatched stretch.** Its fix is in `2.4.1`, not promoted
  because its dependency scan fails, and the promoted `2.4.2` is still clean.
- **`CVE_FIX_NOT_PROMOTED` is "None yet".** It is reported by `2.3.4` and `2.3.5` on `release-2.3`, and
  fixed by `2.3.6`, the last build of the branch, which is not promoted. This build exists for it: it
  reports everything else its predecessor does, so the readings are left alone.

A scan declares its findings, not its report. `FindingsReports` renders the report in the format
the scan names - the neutral format, or SARIF - so that one finding cannot drift apart between two
hand-written reports. Two consequences are checked before the reset:

- **SARIF cannot say when an acceptance expires**, so a SARIF scan declaring an expiry is refused
  rather than sent as an acceptance that never lapses. The expiring CRITICAL is in the neutral
  format for that reason.
- **A findings stamp takes no status**: a `ValidationSpec` on one is refused.

An acceptance's expiry is relative to the reset (`AcceptanceSpec.expiresInDays`), like a build's
creation time, so the demo never shows an acceptance which lapsed only because the dataset got old.

Scans are dated on the build's ladder like validations, above them and below the promotions, which
is what `validateBuildWithFindings` takes a `dateTime` for: the observations, the exposure and the
resolution of a finding all follow the time of the run, and a finding "first seen seconds ago" on a
build of last week is the wrong history. For the same reason the release branch is declared - and
so scanned - before `main`: its builds are the oldest, and a finding is first seen by the first
scan *ingested*, whatever the dates of the later ones.

The project has no SCM, so no branch model, and every branch counts for the state of a finding in
the project. That is what keeps the HIGH open for the project while it is resolved on `main`.

### A build's history is a ladder, not an instant

A build carries a creation time from the dataset; its validation runs and its promotion runs are
dated *by the seed*, one hour apart, climbing from that creation time. The validations take the
lower steps and the promotions climb on top of them, because a validation is what grants the
promotions naming it: a run dated after them reads as the stamp having run hours after the
promotion it granted (#1718).

Two things bound the ladder. It is squeezed into whatever time the build actually has behind it —
the newest build of the dataset is hours old, and an hour per step would date its top rungs in the
future, which reads as a defect in Yontrack rather than in the dataset. And on a branch with an auto
promotion, the promotion runs are still *created* before the validation runs, whatever their times
say: `AutoPromotionEventListener` promotes a build the moment a run completes the set a level names,
stamping that promotion with the time of the call, so seeding the runs first would add a second
same-level promotion dated at the reset. Everywhere else the validations are created first, as a
pipeline does it: the trail of a build records its changes in the order they are made, and a trail
reading "promoted to GOLD, then validated" is the wrong story (#1970).

`DemoSeedTest.nothing of the demo is dated after the reset which created it` pins the bounds for
builds, promotions and validations alike.

### A name matching nothing is a typo here, even where the product allows it

Some of what the dataset names is not checked by the server at all. A promotion dependency
and a slot admission rule both name their target by name, with nothing behind the name, so
Yontrack accepts a promotion that requires a level the branch does not have — it is what the
delivery map draws as an *unresolved checkpoint*.

`validate` refuses one anyway. Curated content is read as a demonstration, and nobody looking
at the demo can tell a deliberate dangling name from a mistake. The exception is deliberate
and marked as such: the `petclinic-ui` production slot exists precisely to show what a broken
admission rule looks like, and it is the only one.

### The delivery scorecard reads a history

A scorecard reads ninety days, and the rest of the demo has three weeks. `petclinic-visits` is the
project which has the ninety days: fifteen releases, about one a week, each built, tested on a `tests` stamp,
promoted to GOLD a few hours later and deployed to production the day after. Its own project rather
than more builds on `petclinic`, for the reason `petclinic-billing` is one: `petclinic`'s builds are
curated readings of the delivery map, and a dozen more would bury them.

Two estates read it, over labels declared for them (`DemoDataset.estates`): "Demo products", up to
GOLD, over `portfolio:product`, and "Demo production", up to the `production` environment, over
`runs-in:production`. They overlap on `petclinic` and `petclinic-visits`, so both scorecards have two
estate columns which do not say the same thing - a lead time in hours up to GOLD and in days up to
production. The targets are set so that each estate has readings meeting them and readings missing
them, and the flakiness of the tests has none. `DemoContent.estates` lists which reading of which
project does what, and every one of them is a build or a deployment of the dataset: 1.1.0 failing
its tests is the time to restore up to GOLD, 1.2.1 is the flaky build, 1.3.0 failing in production
and 1.3.1 restoring it the next morning are the time to restore in production.

Three things make it work:

- **Everything is dated.** A test run goes through `Build.validateWithData`, the one mutation taking
  the data of a run *and* a date - the typed `validateBuildByIdWithTests` stamps the run with the
  moment of the call. A deployment dated with `DeploymentSpec.at` is created, started and ended a
  quarter of an hour apart through the backdated pipeline mutations; one without is run at the reset,
  as before.
- **A slot's deployments are dated in order.** The server refuses a pipeline starting before the
  latest start of its slot, and a deployment at the reset is the latest start there is: a dated one
  after it would fail half-way through the reset. `validate` refuses both orders before anything is
  deleted. The same goes for a workflow on such a slot, which fires at the moment of the reset and
  can move a pipeline: `petclinic-visits`' slot has none.
- **The seed ends by computing the scorecards.** The readings are computed by a daily job, so a fresh
  demo would read "not computed" until the next night. The last step recomputes every project, which
  covers every set it is in, the estates' included - and waits for each.

The reset deletes the estates **first**: the server refuses to delete a label an estate selects its
projects by.

Only today is computed. The engine computes the snapshot of the day and nothing before it, so the
sparklines of the project scorecard page read "Not enough daily snapshots for a trend yet" on a fresh
demo, and fill in one day at a time on an instance which is not reset daily. Backfilling past days is
the ledger's question (`docs/grilling/2026-09-scorecard/README.md`, *What this hands to the ledger*),
not the seed's.

### The security readings read the findings projects

The security readings of the scorecard (#1912) read the scans of `petclinic-billing`,
`petclinic-visits` and `petclinic`, against what each estate expects (`EstateSpec.security`): "Demo
products" a dependency and a code scan within a week, a week for a CRITICAL and two for a HIGH; "Demo
production" a dependency scan, with the freshness of the settings. What each reading shows is a scan
of the dataset:

- **Maturity at every rung, and both routes to gating.** `petclinic-billing` is at 3 by a scan which
  failed: build 311's dependency scan fails on a CRITICAL nobody accepted, and that build is not
  promoted. `petclinic-visits` is at 3 by policy (#1982), the route teams should aim for: its SILVER
  is granted by an auto promotion requiring its `SECURITY.DEPENDENCIES` stamp, and no scan of it ever
  failed. The ladder is cumulative, so that reads 3 in "Demo production" and with no estate, where
  its fresh dependency scan covers it, and still 1 in "Demo products", which expects a code scan too.
  `petclinic` scans its dependencies on `main` and gates on nothing: 2 in "Demo production", 1 in
  "Demo products". `petclinic-ui` is at 0 - `SECURITY.SCAN` is a plain stamp, not a scan.
- **Remediation time.** `petclinic-billing` fixes a HIGH on `release-2.3` in eleven days and that
  CRITICAL on `main` in three, each reported on one branch only, so resolved for the project as
  soon as that branch fixes it: a median of seven days, within the target. `petclinic` takes eight
  days, within it too, and `petclinic-visits` fourteen days to bump spring-webmvc, and misses it.
- **Overdue findings.** `CVE-2024-38816`, still open on `release-2.3` sixteen days after its first
  scan, is the one HIGH past its fourteen days. The accepted findings are counted apart.
- **The fan-out.** `CVE-2024-38816` is reported by the three projects of "Demo products":
  `petclinic-billing` still exposes it on `release-2.3`; `petclinic-visits` reports it on
  spring-webflux under an acceptance and on spring-webmvc until a bump; `petclinic` reports it on
  spring-webmvc on `main` - its only scanned branch - until the bump of common-library to 3.2.1 in
  1.4.3, so the project is resolved as a whole. Searched there, it reads *exposed in 1, accepted in
  1, resolved in 1*, and it opens the ranked list of the tab: no finding is open in more projects,
  and none of the others is above MEDIUM.

A finding of a project is keyed by its scanner, external ID and location, which is why the CVE on
spring-webflux and on spring-webmvc are two findings of `petclinic-visits`. And a finding is first
seen by the first scan *ingested*: each finding the readings time is reported on one branch only, in
the order its builds are seeded, so that its first observation and its resolution are the dates of
its builds. `DemoSecurityReadingsSeedTest` pins all of it - the rung of each project in each estate,
the fan-out summary and the head of the ranked list are read off the dataset there; the readings
themselves are the server's, and are checked by seeding the dev stack.

An auto promotion requiring a scan is held to the rule [below](#auto-promotion-has-to-reproduce-the-dataset-not-add-to-it):
`petclinic-visits`' 1.6.1 and 1.6.2 satisfy it and declare SILVER, and 1.5.1 and 1.6.0, whose scan
warns on the open HIGH, were promoted by hand. `DemoSeedTest` reads a scan's status off its findings
and a test run's off its failed tests for that, as the server would.

The estate view and its fan-out are in the release-notes screenshots
(`ontrack-web-tests/screenshots/catalogue.js`, `estate`, `estate-ranked-findings` and
`estate-fanout`).

### The long tables are a project of their own

A sticky table header (#1932) only shows on a table which overflows what it is shown in, and the
curated projects are too small for most of theirs to. `petclinic-e2e` is there for its size: thirty
nightly builds and thirty end-to-end suites on `main`, so its branch matrix scrolls down once more
builds are loaded and sideways on a wide screen; `E2E.SMOKE` run on every build, so its history
scrolls; every suite run on the latest build, so the validations of its build page overflow their
section; and fourteen feature branches, listed with `main` by the "End-to-end suites" widget of the
demo dashboard, which overflows too.

Its own project for the reason `petclinic-visits` is one: that many builds and stamps on a curated
project would bury its readings. It sits in its own section of `DemoContent`, to be trimmed there.
`DemoTablesSeedTest` pins what each table needs.

### Auto promotion has to reproduce the dataset, not add to it

`PromotionLevelSpec.autoPromotion` configures a real server behaviour: the build reaching
everything it names *is promoted*, by the server, at the moment the last validation lands. A
rule the dataset's own builds satisfy without declaring the promotion therefore adds a
promotion run nobody wrote down, stamped with the time of the reset rather than the build's
own, and the counts every view shows stop matching the dataset.

`DemoSeedTest` pins this: every build satisfying an auto promotion must already declare it.
That is what keeps `fullPromotions` off the changelog project, whose builds stop at BRONZE
with both stamps green and would otherwise promote themselves to SILVER on the next reset.

### The not-granted medals are asked for, on one project

The not-granted medals of the branch builds view are off by default, so `ProjectSpec.notGrantedMedals`
sets their property on `petclinic` alone and the global setting stays off: its builds `103` and
`106` do not satisfy SILVER and show its medal, while every other project shows the default.

### The build which fails is load-bearing

`petclinic/maintenance` ends on a build whose `BUILD` validation FAILED and which is promoted
nowhere. It is the demo's only build that arrived somewhere and failed, and it is there for the
delivery map: a promotion level names a build which *was promoted* and a slot one which *was
deployed*, so a validation stamp is the only checkpoint able to show a build which got there and
did not succeed. Without it the documentation explains a reading nothing on screen shows.

A checkpoint names the **latest** build to have run its stamp, which is what makes this fragile:
adding a greener build after the failing one takes the reading away without touching anything that
looks related. `DemoSeedTest.the demo shows a validation stamp whose latest build arrived and
failed` fails when that happens.

It also declares one validation rather than four, which is the point rather than an omission: a
build that does not compile never runs its tests, so the aggregate checkpoint and every promotion
level stay a build behind while the branch head shows a failure.

### Slot workflows are configured after the deployments

`SlotSpec.workflows` is walked in a pass of its own, once every deployment has run — unlike
`admissionRules`, which are added with the slot and *before* them.

A slot workflow on `CANDIDATE` or `RUNNING` is a hard gate: the server refuses to start, and to
finish, a deployment whose check is not ok. Configuring one before the deployments would therefore
leave every deployment in the dataset waiting on a workflow — and a workflow runs asynchronously, so
the seed would either have to poll for a gate it configured itself or fail at random. A reset that
is destructive by design cannot be flaky.

The cost is that the demo's slot workflows read *Not started* on the delivery map. That is a real
state and worth showing — a gate nobody has run is the interesting case — and workflows which have
**run** are shown on the promotion side instead, by the CANARY pair, one passing and one failing.

### Promotion workflows run after the deployments, one at a time

The CANARY workflow is made of real nodes (#2114): it deploys the build to the staging canary
(`slot-pipeline-creation`, `-deploying`, `-deployed`), runs two Jenkins jobs in `SYNC` mode on the
mock Jenkins (`smoke-tests`, and `performance-gate`, which fails on `release-1.3`), and promotes the
build to `RELEASABLE` through `yontrack-promotion`. A promotion to a level carrying a workflow
therefore cannot be made with the rest of its build's ladder, which is seeded with the projects,
before any environment exists:

- The seed holds it back, with every promotion of the build after it, and makes them once the
  deployments of the dataset have run - except those flagged `afterPromotionWorkflows`, which come
  after. The production canary's blocked candidate is one: its `stagingCanary` rule reads what the
  staging canary holds, which only the workflows deploy.
- One build at a time, oldest first, and **waiting** for each workflow to finish: the seed finds the
  run through the `workflow` notification of the build - the only one, and the build's ID is new on
  every reset - and polls its instance. A seed going on without waiting would race nodes which deploy
  and promote. Oldest first is what leaves the staging canary holding 1.4.6 after 1.3.9.
- The run has to end the way the dataset says (`WorkflowSpec.expected`): `SUCCESS` on `main`,
  `ERROR` on `release-1.3`. Anything else stops the seed, because a canary which passed where it was
  meant to fail - or a deployment refused before the gate it demonstrates - tells the wrong story.
- `RELEASABLE` is granted by the workflow alone; the validation refuses a build declaring it.
- The held promotions are dated on their rungs like the rest of the ladder, while what the workflow
  does is stamped at the reset. On `107`, GOLD comes after the workflow in the trail but is dated
  before the `RELEASABLE` it granted - kept so that the head of `main` carries every level of its
  branch, which the highest promotions widget shows.

`InMemoryDemoTarget` runs a promotion workflow node by node, as the server would, knowing the
executors and channels the demo uses: the dataset tests read the deployments and promotions the
workflows leave, and a node the server would not run fails there too.

### Deployments are a sequence, not a slot property

`DemoDataset.deployments` is an ordered list, run after every slot exists, rather than a
`deployed` field on each slot. An `environment` admission rule asks what *another* slot is
holding at that moment, so a demo where a build passes through staging on its way to
production, and staging then takes another build, is a sequence no per-slot field can
express. `InMemoryDemoTarget` enforces the admission rules as the server does, so an order
the server would refuse fails in the unit tests rather than half-way through a real reset.

### The audit trail

Two projects show the audit trail (#1970), and `DemoAuditTrailSeedTest` pins what each shows:

- **`audit-trail-demo`**: build `121` (2.4.0) is created, given its properties, validated with its
  evidence, promoted and linked through the `ci-demo` token (`BuildSpec.token`), which is what its
  trail shows as the actor of those entries. A person - the account the seed runs as - then gives
  the failed `UNIT.TESTS` run the status FIXED with a comment (`ValidationSpec.statusChanges`;
  Yontrack does not allow FAILED to PASSED, FIXED is the passed status a failed run can be given),
  deletes a log attached by mistake (`EvidenceSpec.deleted`), and deploys the build to staging, then
  to production, overriding the change approval there (`DeploymentSpec.overrides`). Last,
  `LEGACY.LINT` is deleted (`ValidationStampSpec.deleted`), and both builds of the project record
  `validation.deleted` with the reason `cascade/validation-stamp-deleted` - the release first
  records `evidence.deleted` for the lint report attached to its run, which goes with it.
- **`audit-trail-tampered`**: build `7`, whose fourth entry - the FAILED scan - is rewritten as PASSED
  once everything is seeded (`BuildSpec.tampering`). Its verification breaks at seq 4.

The evidence files are in `src/main/resources/demo/evidence`: small, written or generated once and
committed, so that their digests are the same on every reset. One of each kind the evidence table
handles - a PDF and a PNG shown inline, a CycloneDX SBOM in JSON and a JUnit summary in plain text,
an HTML ZAP report which the server only ever serves as a download - and no real data in any of
them.

The entries are numbered by the server, in the order the seed makes its calls - and the backdating
of a build is a call of its own, so every build's trail starts with `build.created` then
`build.updated`. A tampering therefore names the type of entry it expects as well as its seq, and
the seed refuses to rewrite anything else. `InMemoryDemoTarget` writes the trails in the same order,
which is what lets the unit tests check that seq 4 is the scan.

`ProjectSpec.requires` and `DemoTarget.unavailable` are what leave a project out on an instance
which cannot offer what it needs - see [What the target instance must have](#what-the-target-instance-must-have).
A project which may be left out is not linked to from another one: `validate` refuses it.

### The agents

`petclinic-vets` shows the agents (#2037), and `DemoAgentsSeedTest` pins what it shows. Two agents
are registered, owned by the account the seed runs as - `claude-code-demo[agent]` and
`codex-demo[agent]` (`DemoDataset.agents`) - each with a token named `demo-seed`, through which the
seed acts as the agent, in a session (`AgentSessionSpec`): the token goes with the
`X-Yontrack-Agent-Session` and `-Link` headers, so that whatever is done is signed with the agent
and links to its session. The links are on `agents.example.com`: a session is linked, never
fetched, and a link to a real service would lead nowhere.

- **The reset deletes the agents the dataset declares, and only those.** An agent is an account and
  outlives the projects; the server refuses a second agent of the same slug. Any other agent of the
  instance was registered by somebody, and is theirs.
- **Their tokens are kept**, unlike the seeding account's own: an agent holds no right its owner
  does not, and fewer, and a kept token is what the agents page shows as last used. The value is
  never written anywhere, and the next reset deletes it with its agent.
- **`codex-demo[agent]` also keeps a read-only token**, `demo-read-only` (`AgentSpec.readOnlyToken`,
  #2129), so that the marker shows on its page. The seed acts through none of them: its value is
  never written anywhere, and the next reset deletes it with its agent.
- **The agent does what the agent policy lets it, a person does the rest** (`BuildSpec.agent`). The
  agent creates the build, its properties and links, records its validations and promotes it on the
  levels admitting agents (`PromotionLevelSpec.agentsAdmitted`). A person - the account the seed
  runs as - records the runs of a stamp taking evidence from non-agents only
  (`ValidationStampSpec.nonAgentEvidence`), promotes on every other level, and backdates the build,
  which is an edit the policy denies an agent; the signature of the build keeps its agent.
- **The commits carry full messages.** `CommitSpec.message` is a message, not a subject: Claude Code's
  `Co-Authored-By` and `Claude-Session` trailers, Codex's `Co-authored-by`, and one co-author who is
  a person and does not count. The server computes the assisted change of each build from them.
- **The seed waits for the assisted change before promoting to a gated level.** The server computes
  it in the background, and *Assisted builds require* (`PromotionLevelSpec.assistedBuildsRequire`)
  fails closed: until the value is there, a build counts as assisted, and the non-assisted `202`
  would be refused `GOLD` for a reason the dataset does not describe. The first build of the branch
  has no change log to read: UNKNOWN, which counts as assisted, so it is reviewed.
- **Agent asks, a person approves.** `codex-demo` starts the deployment of `204` to staging
  (`DeploymentSpec.agent`), on a slot admitting agents (`SlotSpec.agentsAdmitted`) whose manual
  approval leaves it a candidate.

`InMemoryDemoTarget` enforces the agent policy, the two gates and the computation of the assisted
change from the trailers, so that a dataset the server would refuse fails in the unit tests.

### The agent actions

The confirm mode of the MCP server (#2305) is shown on `petclinic-vets`, and
`DemoAgentActionsSeedTest` pins it (`DemoDataset.agentWrites`). `claude-code-demo[agent]` writes
through the **real `/mcp` end point**, with its token, in the session `vets-mcp-210`:

- the seed raises the ceiling of the agent write modes to `AUTO` and sets the mode of the agent to
  `AUTO` - a mode is never above the ceiling - then the agent creates the build `210` and validates
  it on `BUILD`: two **executed** actions in the history;
- the seed sets the mode of the agent, then the ceiling, to `CONFIRM`, and the agent asks to promote
  `210` to `BRONZE`: a **pending** action, which the *Agent actions* page and the badge of the top bar
  show to the account the seed runs as, its owner. `BRONZE` admits agents, so that approving it
  promotes.

The writes come after the deployments and before the estates and the scorecards, which read the build
they create. A pending action expires after `ontrack.config.extension.ai.agent-actions.expiry` (10
minutes by default): past it, the page shows it in the history, expired.

The MCP server is a static property, which the seed cannot set: where it is not available - disabled,
not licensed (`extension.ai`), or `/mcp` not routed to the backend - the writes are left out, with a
`Leaving out the writes of the agents` line, the probe being the OAuth metadata of `/mcp`. The dev
stack enables it (`scripts/dev-stack.sh`, not the `dev` profile, which the integration tests run on).
The public demo instance is meant to keep its agents read-only: that is a choice of its configuration,
not of the seed - it leaves `ONTRACK_CONFIG_EXTENSION_MCP_ENABLED` unset, and the seed then leaves
the writes out, the ceiling untouched. An instance enabling the server gets the ceiling at `CONFIRM`
from the seed.

The account the seed runs as also authorizes one MCP client, "Demo MCP client" (#2314), so that the
*Authorized clients* of its profile and of account management are not empty: the seed runs the real
OAuth flow without a browser - registration (`/oauth/register`), approval through
`approveMCPOAuthAuthorization`, token exchange with PKCE, one `tools/list` on `/mcp` for its last
use - and the reset revokes the grants of the names the dataset declares. Where the authorization
server is not available (`DemoCapability.MCP_OAUTH`: the MCP server as above, plus
`/.well-known/oauth-authorization-server` and `/oauth/*` routed to the backend, and registration
enabled), the client is left out, with a `Leaving out the authorized MCP clients` line.

### The configurable widgets

A second shared dashboard, "Configurable widgets" (`DemoContent.CONFIGURABLE_DASHBOARD_UUID`), shows
the widgets a user writes (#2241): three *widget definitions* shared with every user, each placed
once, with variables naming what the dataset seeds. A dashboard of their own rather than three more
rows under the twelve widgets of "Yontrack demo": what it shows is that these widgets are a query and
a view somebody wrote, which the widget library lists and the designer opens.

| Definition | Blocks | Variables | Placed on |
|------------|--------|-----------|-----------|
| Latest promoted builds | `Table` over `EntityLink` (build, branch), `Text` with a relative date, `PromotionBadge`; a `sort` transform | `project` (a project), `promotion` (a text), `count` (a number) | `petclinic`, `GOLD`, 5 |
| Open findings by severity | `Stat` and `ChartBar` | `project` (a project) | `petclinic-billing` |
| Builds of a branch | `Stat`, and `Text` made of several values | `branch` (a branch, which feeds two variables of the query) | `petclinic` / `main` |

- **A query and a view are files.** `src/main/resources/demo/widgets/<definition>.graphql` and
  `.view.json`, read by `WidgetDefinitionFiles`: both are full of `$`, and they read as what is
  typed in the designer. The variables stay in `DemoContent`, with the widgets giving them values.
- **A chart computes nothing**, so the findings chart draws counts the query already returns
  (`findingsSummary.open`): there is no transform counting the items of a group.
- **The name is the identity.** A dashboard bringing definitions (`DemoDashboard.widgetDefinitions`)
  is saved in one call, `applyDashboards`, from its YAML form (`DemoDashboard.asYaml`): the
  instance finds each embedded definition by its name and updates it, or creates it shared and
  published under an ID derived from that name (`WidgetDefinition.importedId`) — the same on every
  reset, and on every instance. The widgets name their definition, as the YAML form does, and are
  stored with its ID. Renaming a definition therefore creates another one.
- **The reset deletes the definitions after the dashboards**, the drafts first: the server refuses
  to delete a definition a dashboard uses, and deleting a definition takes the draft opened on it.
  Every definition the seeding account sees goes — the shared ones, its own private ones and its
  drafts — as every dashboard does.
- **A definition still in use is left, not a failure.** A visitor may have placed a definition on a
  private dashboard, which the seeding account cannot see, let alone delete: the server then
  refuses the deletion (`WidgetDefinitionInUseException`), the seed logs `Leaving the widget
  definition ...` and goes on. One of the dataset is overwritten in place when its dashboard is
  saved; any other one stays, as that private dashboard does.
- **The instance is asked before anything is deleted.** A query is valid against the GraphQL schema
  of the instance and within its limits (`ontrack.config.graphql.limits.*`), a view against the
  blocks it registers: the seed runs the validation of a publication on every definition
  (`widgetDefinitionValidation`, which saves nothing) and stops with every problem and "Nothing was
  deleted". A field renamed in the schema is caught there, and by nothing in the unit tests.
- **The values are the dataset's to check.** The server checks no value of a widget — a project
  which does not exist is a notice in the cell — so `validate` refuses a widget naming a definition
  its dashboard does not declare, a variable without its entry, a value of another type, and an
  entity naming a project, a branch, a promotion level or a validation stamp the dataset never
  creates, or a project which may be left out.

`DemoWidgetDefinitionsSeedTest` pins all of it but what only an instance can say: whether the
queries return what the views read. That is checked by seeding the dev stack and opening the
dashboard — `/?dashboard=1c1f9c3e-8bfa-4a1f-8a0b-4e2f0b0d1a02` — and the library,
`/core/dashboards/widget-library`.

### The AI chat

The chat (#2309) has little for the seed to write: a conversation belongs to the user who has it,
and the assistant is enabled by the deployment, not through the API - only its write mode is seeded
(#2311). What the demo shows of it is the configuration of the instance:

- **On the development stack** - where the demo is seeded locally - `scripts/dev-stack.sh` enables
  the assistant on the `mock` provider, with `compose/ai/demo-chat-script.json`. Whatever is typed in
  _Ask AI_, a conversation replays its `default` script: a tool call reading `petclinic / main`, a
  readiness answer as a Markdown table, then a live line chart (#2310) of the validation runs of
  `petclinic / main` per day, passed or not - the seeded runs are backdated over the last two weeks - then
  a change (#2311): a passed `SECURITY.SCAN` of build `106` of `petclinic / main`, waiting for an
  approval on its card, and the answer to its outcome - then an off-topic question declined. Nothing
  leaves the machine. `ChartIT` checks that the chart of the script validates against the schema,
  `ChatWriteIT` that its change is a valid call of a write tool.
- **The chat asks before it changes anything**: the seed sets the ceiling of the chat channel, then
  the chat write mode of the account it runs as - the one the demo is visited with - to `CONFIRM`
  (`DemoDataset.chatWriteMode`), whatever the MCP server, keeping the ceiling of the MCP server as it
  is. The header of the chat shows _Confirm changes_. `DemoAgentActionsSeedTest` pins it.
- **On the public demo** the assistant stays disabled until its Helm values enable it - the
  `ONTRACK_CONFIG_EXTENSION_AI_*` variables of the development stack, the script mounted in the
  pod. The seed checks nothing of it: the chat being absent leaves the rest of the demo intact.

### The account group

`petclinic` shows the project permissions page (#2169): the `Release engineers` group holds
Participant and Auto-versioning controller on it (`ProjectSpec.groupRoles`), and the page lists
it once, with both roles. `DemoProjectPermissionsSeedTest` pins it.

- **Found or created before the reset, never deleted.** A group belongs to the instance
  (`DemoDataset.groups`) and may have members mapped to it, so the reset leaves it alone. It is
  resolved before anything is deleted, so that a token which may not manage groups stops the seed
  with the demo intact. The roles it holds on a project are deleted with the project, so the
  second run grants them again - and granting a role the group holds already does nothing.
- **Roles by their ID, once.** `DemoProjectRole` names the roles the dataset grants, so that a typo
  is a compile error rather than a refusal after the reset. A role an extension contributes - the
  Auto-versioning controller - needs that extension on the instance.
- **No auto-versioning order.** What the second role allows, rescheduling an order, has nothing
  to act on in the demo.

## How it is put together

| Piece               | Role                                                                  |
|---------------------|-----------------------------------------------------------------------|
| `DemoContent`       | What the demo shows, as data. The file a feature adds itself to.       |
| `DemoDataset`       | The vocabulary `DemoContent` is written in.                           |
| `DemoSeed`          | Deletes everything, then walks the dataset.                            |
| `DemoTarget`        | The Yontrack API, as far as the seed needs it.                        |
| `KdslDemoTarget`    | The one implementation that talks to a real instance, through the KDSL. |
| `GitChangelogSource`| Commits since the last release tag.                                    |
| `DemoSeedConfig`    | Environment variables, and the URL guard.                              |
| `DemoDatasetValidation` | Rejects a bad dataset before the reset deletes anything.           |
| `FindingsReports`   | Renders the report of a security scan, in the neutral format or in SARIF. |
| `EvidenceFiles`     | The files the dataset attaches as evidence, from the module's resources. |
| `WidgetDefinitionFiles` | The query and the view of the widget definitions, from the module's resources. |
| `DemoDashboard.asYaml` | A dashboard and its widget definitions, as the one file `applyDashboards` takes. |

The `DemoTarget` seam is what makes the acceptance criterion testable: the unit tests run
the whole seed twice against an in-memory instance and compare the two states, with no
server involved.

## What it does not do

- **The shared dashboards are not selected for visitors.** Yontrack only ever selects a
  dashboard for the account that saved it, so a visitor lands on the built-in dashboard and
  picks `Yontrack demo` or `Configurable widgets` from the list.
- **Another account's private dashboards survive.** The reset deletes every dashboard the
  seeding account can see: the shared ones and its own. Yontrack does not expose anyone
  else's private dashboards, so those are out of reach — and so are another account's private
  widget definitions and drafts, and the shared definitions such a dashboard uses.
- **The change log does not survive a backend restart unless the mock SCM is persistent.**
  See above: without `ontrack.config.extension.scm.mock.persistent` the mock SCM holds its
  commits in the memory of each backend only, and the change log fails rather than reads empty
  once they are gone — or on a replica that never had them.
- **Commits are not backdated.** The mock SCM stamps a commit with the time it is registered
  and its REST endpoint takes no time, so a change log between two builds dated a week apart
  shows commits dated within the same second of the reset. Validation runs used to share this
  limitation and no longer do (#1718); the mock SCM's endpoint still takes no time, so fixing
  this one needs a server-side change of its own.
- **Favourites belong to the seeding account.** The dataset marks a couple of projects and
  branches as favourites so that the mobile UI — whose home screen is the current user's
  favourites and nothing else — is populated rather than blank on a phone (#1720). A
  favourite is per user and Yontrack has no shared scope for one, unlike a dashboard, so what
  the seed marks is marked for whatever account `YONTRACK_TOKEN` belongs to. If visitors
  browse the demo as a different account from the one that seeds it, their mobile home is
  still empty — and shows the empty state, which at least says what favourites are.
- **The scorecard has no history.** See [above](#the-delivery-scorecard-reads-a-history): the
  readings of the day are computed, not the ones before it.
- **`KdslDemoTarget` has no automated test.** The seed is destructive by definition, so it
  cannot share an instance with the acceptance suite. Changes to it are verified by running
  the program against a throwaway instance — the local dev stack does fine — twice, and
  diffing the resulting state.
