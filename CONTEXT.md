# Yontrack

Yontrack monitors continuous delivery: it tracks what has been built on each
branch of each project, how far each build has progressed towards release, and
what was checked along the way.

## Language

### Structure

**Branch view**:
The page at `/branch/{branchId}`, answering "what is the state of this branch?".
_Avoid_: branch page, branch screen

**Branch content view**:
One interchangeable rendering of a branch's builds, filling the content region of
the branch view. Content views are peers on a single axis of choice — a content
view never offers a sub-selector for other content views.
_Avoid_: view mode, layout, tab

**Pipeline view**:
The branch content view that reads a branch as its promotion pipeline — what is
release-ready right now — with the full build list one click away in the view
menu. Named for what it reads, not for how it draws.
_Avoid_: timeline view, card view, Option C

**Build timeline**:
The strip of build cards in the pipeline view, most recent first. It shows the
same builds, under the same filter and the same "load more", as the builds view's
table.
_Avoid_: build strip, build feed

**Build inspector**:
The pair of panels in the pipeline view showing the promotions and validations of
the selected build, so a build can be read without leaving the branch. It shares
display primitives with the build view's widgets, not compositions.
_Avoid_: build detail, build preview, build panel

**Delivery map**:
What a build on this branch has to pass through on its way to an environment: the
branch's promotion levels and validation stamps, the project's slots, and the
configured dependencies between them. It is configuration with progress painted
onto it, not a history.
_Avoid_: graph, dependency graph, pipeline graph. *Graph* is already taken twice
over, by the slot graph service and by the planned build dependency query engine.

**Delivery map view**:
The branch content view that renders the delivery map, a peer of the *pipeline
view* and the builds view.
_Avoid_: graph view

**Checkpoint**:
One node of a delivery map, being a promotion level, a validation stamp or a slot.
Every checkpoint names the latest build to have arrived at it and says what became
of it there: a promotion level is arrived at by being promoted, a validation stamp
by a run of any outcome whose status the checkpoint shows, a slot by a deployment.
Arriving is therefore not the same as succeeding, and only a validation stamp can
show a build that arrived and failed. On a promotion level and a validation stamp
that build is always of this branch; on a slot it is the most recently deployed
build, which may belong to another branch.
The two workflow kinds are the exception nothing arrives at: a *workflow checkpoint*
and a *slot workflow checkpoint* name no build, because theirs would always be the
one the checkpoint beside them already names.
_Avoid_: stage, node, step. *Stage* is already refused for both promotion level and
environment, and the pipeline view uses it for its promotion band.

**Aggregate checkpoint**:
One checkpoint standing for every validation stamp matched by an auto promotion
pattern, rather than one checkpoint per stamp. It is labelled with the pattern,
because that is what the configuration actually says: everything matching this,
not these forty named things. A promotion whose stamps are named explicitly gets
one checkpoint each instead.
_Avoid_: group node, collapsed node, stamp group

**Workflow checkpoint**:
The checkpoint standing for a workflow a promotion set off, drawn as a consequence
of its promotion level. It names the workflow, says where the run got to and how
long it took, and links to that run. It names no build - its build would always be
the one its promotion level already names. It exists only where a run left a
notification record behind, so a promotion level never yet promoted has none, even
when subscriptions exist.
_Avoid_: notification checkpoint, subscription checkpoint. A workflow is one channel
among several and the map draws no other.

**Slot workflow checkpoint**:
The checkpoint standing for a workflow configured on a slot, for one of the three
moments of a deployment. Unlike a *workflow checkpoint* it is configuration, so it
is drawn whether or not it has ever run - a `CANDIDATE` workflow which never ran is
not dormant, it is why nothing has ever deployed there. Its trigger decides which
edge it gets: `CANDIDATE` and `RUNNING` are hard gates and are *required by* their
slot, while `DONE` is *emitted* by it.
_Avoid_: deployment workflow, slot gate

**Branch head**:
The branch's latest build, stated once in the delivery map view's header and
never drawn as a checkpoint: edges on that map mean *unlocks* or *requires*, and
an edge from the latest build to every checkpoint would mean neither while
fanning out across the whole map at once. Each checkpoint carries its own
*checkpoint lag* instead. The view labels it "Latest build", which is what the
pipeline view's own stat calls it.
_Avoid_: tip, HEAD, latest. *HEAD* is git's, and this is a build rather than a
commit.

**Checkpoint lag**:
How many builds of the branch are more recent than the one a checkpoint names: a
checkpoint at the *branch head* is behind by none, and is marked as being at the
head rather than as behind by zero. It is unknown rather than zero on a slot
naming another branch's build (ADR 0009) - where counting against this branch's
head answers a question nobody asked - and on a branch with no head, and nothing
is drawn in either case.
_Avoid_: staleness, drift, age. *Age* is the arrival's timestamp, which is a
different reading and is drawn beside it.

**Map topology**:
The shape of a delivery map: which checkpoints it holds and which edges join
them, and nothing else - not which build has arrived where, not the order the
server listed them in, and not the members of an aggregate. The delivery map
view refreshes itself and lays itself out again only when its topology changes,
because almost nothing else on it changes minute to minute and a map which
reshuffles under the cursor once a minute is worse than one which does not
refresh.
_Avoid_: layout, shape, structure. *Layout* is what elk computes FROM the
topology, and the two must not be used for each other.

**Unreachable slot**:
A slot checkpoint no build of the branch being read can ever be deployed to,
because an admission rule excludes the branch outright. It is drawn, marked as
such, and names no build - not even the one actually deployed in it. See ADR 0009.
_Avoid_: blocked slot, forbidden slot, excluded slot. *Blocked* is what a build
waiting on an admission rule is; this is about the branch, and is permanent.

**Unresolved checkpoint**:
The checkpoint standing for a name a configuration asked for and which matches
nothing - a slot admission rule naming a promotion level the branch does not have,
or an environment the project has no slot in. It carries that name, is marked as
matching nothing, and names no build, there being nothing behind it to arrive at.
It is never what a checkpoint hidden by permissions looks like: that one is left
out of the map entirely, together with its edges.
_Avoid_: missing checkpoint, broken checkpoint, orphan, dangling reference.
*Missing* is what a hidden checkpoint is, and the two must not sound alike.

**Unlocks**:
The delivery map edge meaning that reaching one checkpoint grants another by
itself, as auto promotion does.
_Avoid_: triggers, leads to

**Requires**:
The delivery map edge meaning that a checkpoint cannot be reached until another
has been, as promotion dependencies, slot admission rules and the previous
promotion condition do. It constrains; it does not act. It is drawn labelled
*required by*, because the label is read along the arrow and the arrow runs from
the prerequisite: the line for "GOLD requires SILVER" reads *SILVER required by
GOLD*. That is this word rendered for the direction it is read in, not a second
term. A requires edge says a constraint holds; it does not say where the
constraint was configured, and two sources naming the same directed pair draw one
edge. See ADR 0010 for the requires which is not drawn at all.
_Avoid_: depends on, blocks

**Emits**:
The delivery map edge meaning that reaching one checkpoint sets another off, with
nothing waiting for the result: a promotion firing its notification workflows, a
slot firing the workflows configured for the end of a deployment. It runs from the
checkpoint to its consequence, like every other edge running from what happens
first. It neither grants nor constrains, which is why it could not be either of the
other two. See ADR 0011.
_Avoid_: triggers, fires, notifies. *Triggers* is already refused for *unlocks*.

**Previous promotion condition**:
The rule that a promotion cannot be granted before the promotion level
immediately below it in the branch's order. Unlike the other sources of a
requires, it is resolved through a cascade - promotion level, then branch, then
project, then global settings - where the first level carrying it decides,
whichever way it answers.
_Avoid_: promotion ordering, sequential promotions

**Promotion level**:
A named, ordered rung a build can reach on a branch. The set is configured per
branch and its size varies widely between projects; levels carry an ordinal
position and no tier.
_Avoid_: stage, gate, tier

**Promotion run**:
The record that a given build reached a given promotion level.
_Avoid_: promotion event

**Validation stamp**:
A named check configured on a branch, such as "unit tests" or "security scan".
_Avoid_: validation type, check definition

**Validation run**:
The record of one execution of a validation stamp against a build, carrying a
status and optionally typed validation data.
_Avoid_: validation result

**Validation data type**:
The shape of the data a validation run carries — test counts, a percentage, a
CHML severity breakdown, the security findings of a scan. It is the closest thing the domain has to a validation's
"kind".
_Avoid_: validation kind, validation category

**Build display name**:
The name to show a human for a build. It is the build's release label when one
exists and the build's own name otherwise, so every build always has one.
_Avoid_: version, release, build label

**Entity image**:
An optional picture uploaded against a promotion level or validation stamp. An
uploaded image always takes precedence over the generated icon.
_Avoid_: logo, medal image

**Generated icon**:
The visual identity drawn for a promotion level or validation stamp that has no
entity image, derived deterministically from its name.
_Avoid_: placeholder, default icon, fallback image

**Build link**:
The record that one build uses another one, optionally with a qualifier, across
branches and projects. It has two sides, and each build reads it from its own.
_Avoid_: dependency, which is one side of it

**Dependency**:
The side of a build link which is used: what a build uses. Labelled *Depends on*
in the UI.
_Avoid_: downstream, upstream

**Consumer**:
The side of a build link which uses the other: what uses a build. Labelled *Used
by* in the UI.
_Avoid_: upstream, downstream

**Upstream**:
Where changes come from, *downstream* being where they go. The words are for flow
only: slots, promotions, auto-versioning propagation, the E2E lead time chart. A
dependency is upstream of its consumers, but neither word ever names a side of a
build link: they were used backwards for build links until #2131, so they read
both ways there.
_Avoid_: naming the side of a build link with it

**Range selection**:
Picking two builds on a branch in order to see what changed between them.
_Avoid_: build comparison, diff selection

**Change log**:
What happened between two builds: the commits, the issues they reference, and the
dependency links that moved. It is computed from the project's SCM, not stored.
_Avoid_: diff, delta, release notes

**Change log view**:
One interchangeable rendering of a change log, filling the change log page.
Change log views are peers on a single axis of choice, exactly as *branch content
views* are — a change log view never offers a sub-selector for other views.
_Avoid_: view mode, display mode, tab

**Semantic change log**:
The change log view that groups commits into sections by their conventional-commit
type. It shows only commits carrying a type; commits without one are absent rather
than collected into an "other" section.
_Avoid_: conventional change log, grouped change log, formatted change log

**Issue export**:
Rendering a change log's *issues*, grouped by issue type, into a format meant to be
pasted elsewhere. It is a distinct thing from the semantic change log, which groups
*commits* by commit type, and it belongs to the classic change log view.
_Avoid_: change log export, issue report

### Deployment

**Environment**:
A named, ordered place a build can be deployed to — `staging`, `production`, a
demo instance. Environments are global rather than per-project, carry tags, and
their order is how far through delivery they sit, not a ranking.
_Avoid_: stage, target, tier

**Slot**:
The junction of one project and one environment: where builds of that project
are deployed into that environment. A slot is what carries the admission rules
deciding which builds are eligible and the workflows run when one is deployed. A
project may have more than one slot in an environment, told apart by a qualifier.
_Avoid_: deployment target, environment slot, deployment config

**Slot pipeline**:
One build's passage through one slot — the record of a single deployment,
numbered within its slot and moving from candidate through running to done,
failed or cancelled. *Failed* is reachable from running only and does not change
what the slot runs: the last done pipeline stays the deployed one. A slot has
many pipelines over time; each names exactly one build.
_Avoid_: deployment, release pipeline, and above all the bare *pipeline*, which
already means the branch's promotion pipeline in *pipeline view*

**What the environments UI calls them**:
The screens do not use these names. The terms above are the domain's, and the
environments UI redesign deliberately renames two of them for the people reading
it, who are release managers rather than modellers. The mapping is one way — code,
GraphQL fields and this document keep the domain's terms — and it is the only
place the two vocabularies are allowed to disagree:

| Domain term     | On screen                                            |
|-----------------|------------------------------------------------------|
| Slot pipeline   | **Deployment** — "Deployment #3", the deployment page |
| Slot            | **"production · petclinic [canary]"** — environment, then project, then the qualifier. The word *slot* appears only in Setup |
| Environment     | *environment*, unchanged                              |
| Admission rule  | *rule*, and in "What's blocking" simply a **check**, counted beside the workflows as "2 of 3 checks passed" |

Two adjectives are new on screen and have no domain term behind them, being
readings composed of several: a slot is **blocked** when its in-flight deployment
is held up by a failing, non-overridden check of the phase it is in, and **behind**
when a slot upstream of it in the project's slot graph holds a newer build.

**Matrix**:
The Environments home: projects down, environments across, a slot in each cell. A
**row** is a project *and a qualifier* — the default qualifier's row is the
project's own, and the others nest under it — and a **column** is an environment,
drawn only where some visible row has a slot in it. The matrix is a reading and
not a thing: no domain object is a matrix, and the server query answering it
composes slots, projects and environments into the shape the screen draws.
_Avoid_: dashboard, grid, overview. *Dashboard* is already Yontrack's home page of
widgets, one of which happens to render this matrix.

### Notifications

**Event**:
A record, in the `EVENTS` table, of something that happened to a project entity
(or to the instance), with its type, its time, its user, the entities it concerns
and its values. Posted by Yontrack, kept until it is cleaned up, and the input of
notifications and of the events page.
_Avoid_: log, entry, record. A *log* is the application's, an *entry* belongs to a
trail, a *record* to the recordings extension.

**Notification record**:
The outcome of one notification fired by a subscription on an entity, resolving
to a success, an in-flight, or an error state.
_Avoid_: notification result, notification run

**Notification channel**:
The medium a notification is delivered through: mail, Slack, webhook, workflow,
and others.
_Avoid_: notification target, transport

**HTTP configuration**:
A named configuration, managed by admins, holding a **base URL** and an
authentication: `none`, or one of a webhook's `basic`, `bearer` and `header`. Every HTTP call goes through one, `none` included for an anonymous API,
and the set of HTTP configurations *is* the allowlist of hosts Yontrack may call:
there is no other.
_Avoid_: HTTP connection, credentials, endpoint, allowlist entry

**HTTP call**:
The notification channel `http`, which calls an API as a step of delivery: a
`GET`, `POST` or `PUT` on a templated path under an HTTP configuration's base URL,
never outside it. The call is always awaited, a non-2xx is an error, and it may go
on waiting for a success condition. A **webhook** is the opposite: it pushes the
event envelope to a listener and never looks at the answer.
_Avoid_: webhook, HTTP request channel, REST call

**Success condition** / **failure condition**:
The CEL expressions an HTTP call waits on, evaluated against every response it
gets, the first one included. They see `response.status`, `response.headers`
(lowercased names, first value) and `response.body` (the parsed JSON), and
`attempt`, and nothing else. The success condition holding means OK, the failure
condition holding means an error; neither holding means the call is **still
pending** and polled again, until the timeout turns it into an error.
_Avoid_: assertion, check, validation, predicate

**Status URL**:
What an HTTP call polls while it waits: the request's own URL for a `GET`, and for
a `POST` or `PUT` a CEL expression evaluated on the first response, such as
`response.headers['location']`, resolved under the HTTP configuration's base URL.
The `POST` or `PUT` itself is sent once; without a status URL its conditions are
evaluated on its first response only.
_Avoid_: callback URL, polling URL, location

**Workflow**:
One notification channel among many, in which a notification triggers a graph of
executable nodes. A workflow is a *kind of* notification, so a count of an
entity's notifications is never a count of its workflows.
_Avoid_: pipeline, automation

### Auto-versioning

**Post-processing**:
What runs on the upgrade branch after auto-versioning has committed the version
bump and before the pull request is created or the branch merged: regenerating a
lock file, running a formatter. One of five, chosen by id in the auto-versioning
configuration - four launch a remote pipeline (`github`, `jenkins`, `gitlab`,
`bitbucket-cloud`), and `kubernetes` runs a Job in Yontrack's own cluster.
_Avoid_: post-build step, hook, pipeline. A *hook* is an inbound call, a
*pipeline* belongs to the CI.

**Harness**:
What Yontrack supplies around the user's image in a `kubernetes`
post-processing, doing what a CI used to do: a stock Git image and a script, which
clone the upgrade branch and later commit and push the result. The harness alone
holds the SCM credentials and the Git directory, and it alone commits.
_Avoid_: runner, wrapper, sidecar, agent

**Step**:
One of the three containers of a `kubernetes` post-processing Job, run in
sequence on a shared working copy: **`clone`** (harness), **`run`** (the user's
image and command, on the work tree only - no `git` command works there) and
**`push`** (harness: one commit of every change, or none when nothing changed). A
failure always names its step.
_Avoid_: stage, phase, task, container

### Filtering

**Build filter**:
A named, reusable, shareable filter over a branch's builds, stored per user and
per branch and expressible as a permalink. This is the domain's only concept for
a saved way of looking at a branch's builds.
_Avoid_: saved view, saved search

**Validation stamp filter**:
A named selection of which validation stamps to display on a branch.
_Avoid_: stamp selection, column filter

### Findings

**Finding**:
One known weakness — a vulnerability, a code issue, a secret, a DAST alert — at
one location of one project, identified by `(scanner, externalId, location)`.
_Avoid_: vulnerability (secrets and code issues are not), CVE (one kind of
external id), issue (the tracker's), alert

**Observation**:
One sighting of a finding by one scan of one build.
_Avoid_: occurrence, detection

**Component**:
The part of a project a scan covered, as named by the scanning job: an attribute
of the scan, never of the identity of a finding. Most scans have none.
_Avoid_: module, target (Trivy's), category (GitHub's), tool component (SARIF's)

**Exposure**:
A finding is exposed on a branch while the latest scan of the same stamp on that
branch reports it.
_Avoid_: open (the project-level roll-up), affected

A disabled branch is retired: wherever findings data is read — the findings
extension, estates, scorecards, widgets, search — its exposure is not taken into
account. A finding exposed only on branches which do not count — disabled, or
outside the branch model of its project — has no state, and is listed nowhere
rather than reading as resolved, though its page opens from a direct link and the
views of its branches still list it.
Scans on such a branch are still stored, and enabling it brings everything back.
Only a view asking about that branch by its name still reads it.

**Exposure period**:
One continuous stretch of an exposure, from the first run which reported the
finding to the first run which no longer did. An exposure has one or more
periods; a reopening starts a new one.
_Avoid_: exposure window, incident

**Period boundary**:
The first build at or after the end of an exposure period, and before the next
period starts, that matches a build filter chosen by the reader. It is a way of
reading a period and is never stored.
_Avoid_: delivery (the scorecard's), effective fix

**Exposure episode**:
The union of the exposure periods of a finding on a set of branches: periods
which overlap or touch (one ends at the instant the next starts) merge, with
no gap tolerance. A reopening starts a new episode, and the time the finding
stayed resolved belongs to no episode. Accepted stretches count as exposed.
"Episode" for short.
_Avoid_: incident, reopening

**Remediation time**:
The median length of the exposure episodes of the CRITICAL and HIGH findings
of a project, on the branches in scope, which end in the window of the
reading. A reopened finding gives one sample per fix; a fix applied on
several branches gives one.

**Acceptance**:
A decision recorded outside Yontrack, read by it, that a finding is tolerated,
possibly until an expiry.
_Avoid_: suppression (the scanner's mechanism), waiver, exception

### Scorecard

**Reading**:
One measurement of one project at one moment, taken by Yontrack from its own data,
for one set: the project's own set with no estate, or the set of one estate it
belongs to. It is never entered by hand, and it says which branches it read as
well as what it came to.
_Avoid_: indicator, metric, gauge, score. *Indicator* is the module removed in
6.0, *metric* is what an export carries, and a *score* would be a judgement a
reading does not make on its own.

**Scorecard**:
The readings of one project, and what the project page shows of it. A project's
scorecard holds its no-estate readings, which it always has, plus one set per
estate it belongs to.
_Avoid_: dashboard. *Dashboard* is already Yontrack's home page of widgets.

**Estate**:
A group of projects selected by labels, every one of them required, and read
together, with the marker and the targets its projects are read against. A
project belongs to an estate by carrying its labels, never by being added to it.
_Avoid_: portfolio, group, label. *Group* is already taken by security, and a
*label* is what selects an estate's projects, not the estate itself.

**Marker**:
The event a delivery reading measures up to: an environment reached, or a
promotion granted. A project read with no estate is read up to each branch's
last promotion level; an estate may name another marker.
_Avoid_: target, release, deployment. A *target* is the threshold an estate judges
a reading against, and a *deployment* is only one kind of marker.

### Dashboards

**Dashboard**:
A named page of widgets laid out on a grid, shown on Yontrack's home page, where
a user selects the one to look at. It is **private** to the user who made it,
**shared** with every user, or **built-in**, which Yontrack supplies and nobody
edits.
_Avoid_: home page, board, overview, report. The home page is where a dashboard is
shown, not the dashboard. The *matrix* and the *scorecard* are not dashboards.

**Widget**:
One cell of a dashboard: a widget type known to Yontrack, with its own
configuration and its place on the grid. The type is registered by Yontrack or one
of its extensions under a key, and decides what the configuration holds and how
the cell is drawn; the same type may sit several times on one dashboard, each
with its own configuration.
_Avoid_: tile, card, panel, gadget, portlet. A *card* belongs to the build
timeline and a *panel* to the build inspector.

**Widget definition**:
A named, user-authored description of a widget: a GraphQL query, the variables it
declares and a view. It lives in a library separate from dashboards, **private**
or **shared** as a dashboard is, and it is a **draft** or **published**: only a
published definition can be placed on a dashboard, and a draft stays its
author's. A definition is data and holds nothing that is executed but its query:
no model and no user-written code runs when it is displayed. "Definition" for
short.
_Avoid_: custom widget, user widget, widget template, widget type. A *widget type*
is registered by Yontrack or an extension, never authored by a user, and a
definition is not a widget until a dashboard places it.

**Configurable widget**:
The widget type that displays a widget definition on a dashboard. The
configuration of one such widget is the definition it refers to and the values of
that definition's variables, so that editing a definition changes every dashboard
using it. Its query runs as whoever is looking at the dashboard.
_Avoid_: custom widget, dynamic widget, generic widget, query widget. Every widget
has a configuration: *configurable* here names this one type, not a property of
widgets.

**View**:
The part of a widget definition that says how the result of its query is
displayed: an ordered list of blocks, declared as data. It is never a template
and never code. Unqualified, *view* means this only inside a widget definition;
the *branch view*, the *pipeline view* and their peers are pages and are always
named in full.
_Avoid_: template, layout, rendering, representation, component. A *layout* is
the place of a widget on its dashboard.

**Block**:
One element of a view - a stat, a table, a chart, a text... - of a block type
registered by Yontrack or one of its extensions under a key, with the options
that type accepts. A user chooses and configures blocks and never writes one; a
view naming a block type this instance does not know shows a placeholder in its
place.
_Avoid_: component, widget, element, cell. A *widget* is a cell of a dashboard,
and a block is an element of the view of one.

**Binding**:
How an option of a block takes its value from the result of the query: a path
into that result, into a dataset of the view or into the current item, or the
value of a variable, optionally repeated over an array and passed through
formatters and transforms taken from a fixed, named list. A binding is not an
expression, and nothing a user writes in one is evaluated.

**Dataset**:
A named value of a view, computed once from the result of the query, or from a
dataset declared above it, through transforms, and read by the bindings of any of
its blocks. It is how one computation serves several blocks.
_Avoid_: variable, cache, query. A *variable* is an input of the query, and a
dataset is computed from its output.
_Avoid_: expression, mapping, formula, template variable. A *variable* is an
input of the query, declared by the widget definition and valued on the
dashboard, whereas a binding reads the query's output.

### Search

**Search document**:
What an indexer writes about one findable thing - a project, a build, a commit -
so that search can match it and show it without reading the thing itself again: a
title, the identifiers it answers to, optional free text, and what its result needs
to be rendered and linked. It belongs to exactly one search result type and is
unique by its key within that type.
_Avoid_: index entry, ES document. There is one search index for every type, and
Elasticsearch no longer holds it.

**Search result type**:
The kind of thing a search result is - project, build, scm-commit, and so on. Each
type owns how its results are rendered, and whether a user may see one that belongs
to no project. Types are peers: none outranks another in a search's ranking, and
grouping by type is a matter of presentation only.
_Avoid_: search provider, index. A *search provider* is an indexer, which writes
the documents of a type rather than being one, and a type is a slice of the one
search index, not an index of its own.

### Audit trail

**Trail**:
The append-only, hash-chained record of one build's story — its creation, links,
validations, evidence, promotions, run info and deployments — written in the same
transaction as each change, so that the history cannot be rewritten unnoticed. A
trail belongs to exactly one build and goes with it. *Chain* is only ever an
adjective for it ("the trail's chain is intact"), never a name for the thing.
_Avoid_: ledger, log, history, journal. A *ledger* is reserved for the planned
build import format, a *log* is the application's, and *history* is a generic word
of the UI.

**Entry**:
One element of a trail: a typed, canonical payload with the actor and server time
of the change, numbered within its trail and hashed together with the hash of the
entry before it.
_Avoid_: event, fact, record. An *event* is what Yontrack posts in the `EVENTS`
table and notifications react to, and an entry is often written because of one but
is not it; a *record* is the recordings extension's.

**Actor**:
Who made a change and how they got in, as the security context holds it: the
account, the channel (`ui`, `token`, `jwt`, `webhook` or `system`), the name of
the API token (never its value) or the issuer and subject of the JWT. When
Yontrack runs as administrator — an auto-promotion, an ingestion, a job — the
actor is the *system*, with its reason, acting on behalf of the actor that set it
off. An actor is a *human* or an *agent*; an agent's actor also names its owner
and, when given, its agent session. Every entry carries one, taken at append time.
_Avoid_: user, signature. A *user* is any authenticated account, whatever the
channel, and a *signature* keeps a name and a time, and the actor when an agent
signed.

**Endorsement**:
The instance key's Ed25519 signature over one entry's hash, saying that this
Yontrack instance wrote that entry. Every entry is endorsed while the key is
available; an entry written without it stays chained but unendorsed.
_Avoid_: checkpoint, signature (alone). A *checkpoint* is a node of a delivery
map, and a bare *signature* is `model.structure.Signature`, the time and user name
every entity carries.

**Evidence**:
A file attached to a validation run — a scan report, an SBOM, a test summary —
stored by its content hash and referenced by the trail entry recording its
attachment. Evidence is immutable: a new upload is a new evidence. Deleting an
evidence keeps it, marked as deleted, and records the deletion in the trail; its
content goes once no other evidence has it. Evidence also goes with its
validation run, and that is recorded in the trail as a deletion too.
_Avoid_: attachment, artifact, document. An *artifact* is what a build produces.

**Evidence archive**:
The ZIP of one build's active evidence, with a manifest of all its evidence and the
export of its trail, downloaded from the build's audit trail page. It is not
signed: its files are vouched for only by the SHA-256s which the signed trail
records.
_Avoid_: package, bundle, seal. Yontrack 6.0 has no sealing: an archive missing a
file, or carrying an extra one, cannot be detected from the archive alone.

*Seal* (the frozen, self-contained package of a trail) and *Instance trail* (the
trail of changes to the audit feature itself) are reserved for 6.x: do not use
them for anything else.

### Security

**Function**:
One kind of operation that security checks before letting it run, such as
`ProjectView`, `ValidationRunCreate` or `ApplicationManagement`. A *global function*
applies to Yontrack as a whole; a *project function* applies to one project at a
time. A function is granted through the roles that carry it, or to every account
by a security setting (viewing every project, for instance); extensions contribute
functions of their own.
_Avoid_: right, permission, privilege

**Global role**:
A named set of global functions, and of project functions granted on every
project, such as `ADMINISTRATOR`, `AUTOMATION` or `READ_ONLY`.
_Avoid_: permission (as a synonym of role), right, profile

**Project role**:
A named set of project functions, granted on one project at a time, such as
`OWNER` or `PARTICIPANT`.
_Avoid_: permission (as a synonym of role), right

**Role assignment**:
A target - an account or a group - holding a role, either globally (a global role)
or on one project (a project role). Assignments add up: a target may hold several
global roles and several roles on each project, and an account may do whatever any
role it holds allows, directly or through any of its groups. No role excludes
another: an assignment is granted or revoked on its own, never replaced (ADR 0023).
An agent, or anyone using a read-only token, gets that union narrowed by the agent
policy or the read-only token policy.
_Avoid_: permission, authorisation. Both survive in names - the *Global
permissions* page, `PermissionTarget`, the `…_AUTHORIZATIONS` tables - for what is
an assignment, or its target.

### Agents

**Agent**:
A non-human principal that acts on Yontrack with its own API tokens: an account of
kind *agent*, identified as `<slug>[agent]` (e.g. `claude-code-damien[agent]`),
with a display name, a tool (Claude Code, Codex, Copilot, Devin, …) and an owner.
Its rights are its owner's, narrowed by the agent policy. It never logs in through
the identity provider.
_Avoid_: bot, service account, automation user. A CI pipeline acting through an
account holding `AUTOMATION` is not an agent.

**Owner**:
The account accountable for an agent. Every agent has exactly one. Demoting or
deleting the owner bounds or deletes every agent it owns, and an administrator can
transfer an agent to another owner.
_Avoid_: creator, sponsor

**Read-only token**:
An API token which reads what its owner can read, and changes nothing, not even the
owner's own data; only its own last-used date moves. It is an attribute of the token,
chosen at creation and never changed, for a person or an agent alike: an agent's
effective rights through one are its owner's rights, narrowed by the agent policy and
by the read-only token policy.
_Avoid_: scoped token. There are no scopes: a token is full or read-only.

**Agent policy**:
What an agent may do on top of its owner's rights:
- it may read, and record evidence (builds, validation runs, links, build
  properties);
- it promotes only on a promotion level that admits agents, and deploys only on a
  slot that admits agents;
- it never satisfies a manual admission rule and never changes configuration.

Every other function is denied to an agent by default.
_Avoid_: agent permissions, agent role

**Agent session**:
The opaque reference an agent gives for the conversation or run behind an action:
an id and, optionally, a link. It is carried on the actor, stored and rendered as a
link, and never fetched nor interpreted.
_Avoid_: session (collides with login and HTTP sessions), trace, conversation

**Assistant**:
The kind of agent that a commit's markers name, such as `Co-Authored-By` with a
known agent address, `Assisted-by:`, `Claude-Session:` or a known bot login. It is
a tool name, never a registered agent.
_Avoid_: co-author, agent (an agent is a registered principal). An *AI assistant*
runs inside Yontrack and is never named by a commit: say *AI assistant* for it,
and keep the bare *assistant* for this.

**Assisted change**:
The fact that a build's commits since the previous build on its branch name at
least one assistant. It is recorded on the build with its basis: computed from git,
set by CI, or unknown.
_Avoid_: AI-generated, agent-made. Both overclaim authorship.

**Readiness**:
What a build still lacks to reach a promotion level or a slot: stamps not passed,
promotion checks failing, admission rules not satisfied, a manual step, or the
agent policy.
_Avoid_: promotability, eligibility. *Eligible* already means something for slots.

### AI assistant

**AI assistant**:
A purpose-built use of a model inside Yontrack, defined by an assistant definition:
a prompt, a set of tools and an output. It reads as the user who calls it, narrowed
to read-only, never saves, and only proposes an artefact that the user validates -
the widget designer proposes a widget definition. Yontrack calls the model itself
(ADR 0025); every feature built on one also works without it.
_Avoid_: agent, bot, copilot, assistant alone. An *agent* is an external principal
of `ontrack-extension-agents`, and a bare *assistant* is the tool a commit names.

**Assistant definition**:
What an extension contributes to declare one AI assistant: its system prompt, the
tools it may call and the schema of its output. The engine runs every definition
the same way.
_Avoid_: assistant type, persona, skill

**Assistant session**:
One conversation between a user and an AI assistant, made of turns: a turn is a
message of the user and everything the assistant did to answer it - tool calls,
intermediate steps, its reply. A session is stored, belongs to its user, and is
visible to nobody else.
_Avoid_: chat, thread, agent session. An *agent session* is a reference an external
agent gives for its own run, which Yontrack never interprets.

**Documentation corpus**:
The documentation of one version of Yontrack as the chat and the MCP server read it:
the Markdown of every page as mkdocs renders it, generated reference included, with
its index - path, title and breadcrumb of each page. Written by the mkdocs build,
shipped in the image, searched by `search_docs` and read by `read_doc` and the
`yontrack://docs/...` resources (#2313).
_Avoid_: knowledge base, RAG, embeddings. It is searched by keywords, nothing is
embedded, and it is never fetched from the published site.

**Model provider**:
The service the model of an AI assistant is reached through - Anthropic (directly
or on Microsoft Foundry), Amazon Bedrock, an OpenAI-compatible endpoint, or the
`mock` one of the tests - chosen by the deployer, with its endpoint, credentials and
allowed models. "Provider" for short, where no other provider is meant.
_Avoid_: vendor, backend, LLM host. Yontrack is the host: it calls the provider. A
*search provider* and the *identity provider* are unrelated.

### Embedded MCP server

**MCP server**:
The Model Context Protocol endpoint Yontrack serves itself (`POST /mcp`, ADR 0026),
through which an MCP client - claude.ai, Claude Code, Cursor, an agent - reads and,
when its mode allows, writes, as the user or agent account that calls it. The
`yontrack-mcp` sidecar is the *standalone MCP server*.
_Avoid_: MCP alone for the endpoint, connector (the client's name for it).

**Channel**:
A way an agent reaches Yontrack's tools, each with its own mode: `mcp` (the MCP
server), later `chat` (an in-app chat).
_Avoid_: transport (the MCP wire protocol), surface.

**Write mode**:
What an account may do through a channel: `read-only` (the default), `confirm`
(each write waits for a human approval) or `auto` (writes run at once). An
administrator sets the ceiling; a user, or the owner of an agent, chooses within it.
It never widens what the account may do.
_Avoid_: permission, access level. Permissions decide *what* an account may do;
the mode decides whether an agent does it alone.

**Agent action**:
One write an agent asked for through a channel, recorded whatever the mode:
`pending` until approved, rejected or expired in `confirm` mode, then `executed` or
`failed`. Yontrack runs the stored call itself; the model never approves one.
_Avoid_: pending change, request, proposal. A *proposal* is what an AI assistant
produces for the user to save.
