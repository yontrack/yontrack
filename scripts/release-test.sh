#!/usr/bin/env bash
#
# Tests for release.sh. `curl`, `gh`, `git` and the Yontrack CLI are stubbed on the PATH, so
# nothing here talks to a real instance, a real registry or a real repository: the stubs answer
# from canned files and record every call they receive, which is what the assertions read.
#
# The guards get most of the attention. Publishing is the one step in this pipeline that cannot
# be undone - a Docker Hub tag or a GitHub release under a version that already shipped is the
# worst failure mode in the design - so "it refuses" is worth more coverage here than "it
# publishes", which the workflow does with plain `docker push` anyway.
#
# Usage: scripts/release-test.sh

set -uo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

# Load release.sh as a library: defines the functions, runs nothing.
RELEASE_LIB_ONLY=1
export RELEASE_LIB_ONLY
# shellcheck source=release.sh
source "$SCRIPT_DIR/release.sh"

# Assertions, shared with the other shell suites.
# shellcheck source=shell-test-lib.sh
source "$SCRIPT_DIR/shell-test-lib.sh"

# ===========================================================================
# The stubs
# ===========================================================================

STUB_ROOT="$(mktemp -d "${TMPDIR:-/tmp}/release-test.XXXXXX")" || {
    echo "FATAL: could not create a temporary directory" >&2
    exit 1
}
trap 'rm -rf "$STUB_ROOT"' EXIT
mkdir -p "$STUB_ROOT/bin"

# Two very different callers share `curl` here: the Yontrack GraphQL API, which answers a body
# followed by the status code (the shape `-w '\n%{http_code}'` produces), and the Docker Hub tag
# lookup, which asks for the status code and nothing else. They are told apart by the URL.
cat > "$STUB_ROOT/bin/curl" <<'STUB'
#!/usr/bin/env bash
set -uo pipefail

body=""
url=""
prev=""
for arg in "$@"; do
    case "$prev" in
        -d) body="$arg" ;;
    esac
    case "$arg" in
        http*) url="$arg" ;;
    esac
    prev="$arg"
done

echo "$url <- $body" >> "$REL_STUB_DIR/calls.log"

case "$url" in
    https://docs.yontrack.com/yontrack/release-notes/*)
        # The published release notes, one file per page in notes/, as the site serves them:
        # the page, or a failure - `-f` turns the site's 404 into exit 22.
        page="${url##*/release-notes/}"
        page="${page%%\?*}"
        if [ -f "$REL_STUB_DIR/notes/$page" ]; then
            cat "$REL_STUB_DIR/notes/$page"
            exit 0
        fi
        echo "curl: (22) The requested URL returned error: 404" >&2
        exit 22
        ;;
    *hub.docker.com*)
        # One file per published repository:tag. Absent means 404, which is the case that
        # lets a release through.
        tag="${url##*/}"
        repo="${url%/tags/*}"
        repo="${repo##*/repositories/}"
        if [ -f "$REL_STUB_DIR/dockerhub/$(echo "$repo:$tag" | tr '/' '_')" ]; then
            echo "200"
        else
            echo "404"
        fi
        exit 0
        ;;
esac

if [ -f "$REL_STUB_DIR/graphql_transport_fails" ]; then
    echo "curl: (6) Could not resolve host" >&2
    exit 6
fi

# The released build a GA's changelog measures from, looked up across the project.
case "$body" in
    *buildProjectFilter*)
        if [ -f "$REL_STUB_DIR/released_build.json" ]; then
            cat "$REL_STUB_DIR/released_build.json"
        else
            echo '{"data":{"builds":[]}}'
        fi
        echo 200
        exit 0
        ;;
    *MetaInfoPropertyById*)
        if [ -f "$REL_STUB_DIR/meta_errors" ]; then
            echo '{"data":{"setBuildMetaInfoPropertyById":{"errors":[{"message":"Build not found"}]}}}'
        else
            echo '{"data":{"setBuildMetaInfoPropertyById":{"errors":[]}}}'
        fi
        echo 200
        exit 0
        ;;
esac

if [ -f "$REL_STUB_DIR/build.json" ]; then
    cat "$REL_STUB_DIR/build.json"
else
    echo '{"data":null}'
fi
echo "$(cat "$REL_STUB_DIR/graphql_status" 2>/dev/null || echo 200)"
STUB
chmod +x "$STUB_ROOT/bin/curl"

# The Yontrack CLI: resolving the version to a build, and exporting the changelog.
cat > "$STUB_ROOT/bin/yontrack" <<'STUB'
#!/usr/bin/env bash
set -uo pipefail

echo "$*" >> "$REL_STUB_DIR/calls.log"

if [ "${1:-}" = "build" ] && [ "${2:-}" = "search" ]; then
    if [ -f "$REL_STUB_DIR/search_fails" ]; then
        echo "cannot reach Yontrack" >&2
        exit 1
    fi
    if [ -f "$REL_STUB_DIR/search_empty" ]; then
        exit 0
    fi
    cat "$REL_STUB_DIR/search.json"
    exit 0
fi

if [ "${1:-}" = "build" ] && [ "${2:-}" = "changelog" ]; then
    if [ -f "$REL_STUB_DIR/changelog_fails" ]; then
        echo "no previous release" >&2
        exit 1
    fi
    cat "$REL_STUB_DIR/changelog.md"
    exit 0
fi

echo "unexpected command: $*" >&2
exit 1
STUB
chmod +x "$STUB_ROOT/bin/yontrack"

# `gh api` against the run's artifacts.
cat > "$STUB_ROOT/bin/gh" <<'STUB'
#!/usr/bin/env bash
set -uo pipefail

echo "$*" >> "$REL_STUB_DIR/calls.log"

if [ "${1:-}" = "api" ]; then
    if [ -f "$REL_STUB_DIR/artifacts_fails" ]; then
        echo "gh: Not Found (HTTP 404)" >&2
        exit 1
    fi
    cat "$REL_STUB_DIR/artifacts.json"
    exit 0
fi

# `gh release create`, reading its notes from stdin: the notes are kept for the assertions.
if [ "${1:-}" = "release" ] && [ "${2:-}" = "create" ]; then
    cat > "$REL_STUB_DIR/release_notes.md"
    exit 0
fi

echo "unexpected command: $*" >&2
exit 1
STUB
chmod +x "$STUB_ROOT/bin/gh"

# `git tag -l`, in both its shapes: with a version, the local half of the "already published"
# guard; without one, the tag list the "is this the latest version" and "what was the previous
# release" decisions read. And `git log`, the changelog fallback.
cat > "$STUB_ROOT/bin/git" <<'STUB'
#!/usr/bin/env bash
set -uo pipefail

echo "$*" >> "$REL_STUB_DIR/calls.log"

if [ "${1:-}" = "tag" ]; then
    wanted="${3:-}"
    if [ -z "$wanted" ]; then
        cat "$REL_STUB_DIR/tags" 2>/dev/null
        exit 0
    fi
    if [ -f "$REL_STUB_DIR/tags" ] && grep -qxF "$wanted" "$REL_STUB_DIR/tags"; then
        echo "$wanted"
    fi
    exit 0
fi

if [ "${1:-}" = "log" ]; then
    if [ -f "$REL_STUB_DIR/git_log_fails" ]; then
        echo "fatal: bad revision" >&2
        exit 128
    fi
    cat "$REL_STUB_DIR/git_log.md" 2>/dev/null
    exit 0
fi

echo "unexpected command: $*" >&2
exit 1
STUB
chmod +x "$STUB_ROOT/bin/git"

PATH="$STUB_ROOT/bin:$PATH"
export PATH

# Resets the stubs to a healthy default: 5.3.0-rc-100 is build 100, its CI run is 42, nothing
# is published under 5.3.0 yet, the docs artefact is there, and the release notes page is
# published.
#
# `$1` is the Yontrack branch the build lives on, `main` unless a case says otherwise.
setup_stub() {
    REL_STUB_DIR="$(mktemp -d "$STUB_ROOT/case.XXXXXX")" || { echo "FATAL: mktemp failed" >&2; exit 1; }
    export REL_STUB_DIR
    : > "$REL_STUB_DIR/calls.log"
    mkdir -p "$REL_STUB_DIR/dockerhub"

    cat > "$REL_STUB_DIR/search.json" <<'JSON'
{"Id":"100","Name":"20260901055547-100","DisplayName":"5.3.0-rc-100"}
JSON

    cat > "$REL_STUB_DIR/build.json" <<'JSON'
{"data":{"build":{
  "id": 100,
  "name": "20260901055547-100",
  "displayName": "5.3.0-rc-100",
  "gitCommitProperty": {"value": {"commit": "abc1234def5678"}},
  "buildGitHubWorkflowRunProperty": {"value": {"workflows": [
    {"runId": 42, "url": "https://github.com/yontrack/yontrack/actions/runs/42", "name": "CI", "runNumber": 100, "event": "push"}
  ]}}
}}}
JSON

    cat > "$REL_STUB_DIR/artifacts.json" <<'JSON'
{"artifacts":[
  {"id": 900, "name": "other", "expired": false},
  {"id": 901, "name": "docs-site", "expired": false}
]}
JSON

    cat > "$REL_STUB_DIR/changelog.md" <<'MD'
* [#1672](https://github.com/yontrack/yontrack/issues/1672) release.yml
MD

    : > "$REL_STUB_DIR/tags"

    cat > "$REL_STUB_DIR/git_log.md" <<'MD'
* #1701 Fix the thing (abc1234)
MD

    # The release notes, as docs.yontrack.com serves them: the pages mkdocs renders, links in
    # `href` attributes.
    REL_NOTES_DIR="$REL_STUB_DIR/notes"
    mkdir -p "$REL_NOTES_DIR"
    echo "<h1>Release 5.3.0</h1>" > "$REL_NOTES_DIR/5.3.0.html"
    cat > "$REL_NOTES_DIR/index.html" <<'HTML'
<h1>Release notes</h1>
<h2>Releases</h2>
<ul><li><a href="5.3.0.html">5.3.0</a></li></ul>
<h2>Archive</h2>
<ul><li><a href="v5.html">v5</a></li></ul>
HTML
    # One look, no wait: a missing page fails at once.
    REL_NOTES_ATTEMPTS=1
    REL_NOTES_DELAY=0
    export REL_NOTES_ATTEMPTS REL_NOTES_DELAY

    RELEASE_PROJECT=yontrack
    RELEASE_BRANCH="${1:-main}"
    RELEASE_REPOSITORY=yontrack/yontrack
    RELEASE_BUILD_VERSION=5.3.0-rc-100
    RELEASE_VERSION=""
    YONTRACK_URL=https://yontrack.example.com
    YONTRACK_TOKEN=token
    export RELEASE_PROJECT RELEASE_BRANCH RELEASE_REPOSITORY RELEASE_BUILD_VERSION \
        RELEASE_VERSION YONTRACK_URL YONTRACK_TOKEN

    # release.sh reads these three out of the environment once, at load time - which for this
    # suite was before any case ran. Re-derived here so a case can change the branch.
    # shellcheck disable=SC2034  # read by the sourced release.sh, not by this file
    REL_PROJECT="$RELEASE_PROJECT"
    # shellcheck disable=SC2034  # read by the sourced release.sh, not by this file
    REL_BRANCH="$RELEASE_BRANCH"
    # shellcheck disable=SC2034  # read by the sourced release.sh, not by this file
    REL_REPOSITORY="$RELEASE_REPOSITORY"

    GITHUB_OUTPUT="$REL_STUB_DIR/github_output"
    export GITHUB_OUTPUT
    : > "$GITHUB_OUTPUT"
}

calls() { cat "$REL_STUB_DIR/calls.log"; }
outputs() { cat "$GITHUB_OUTPUT"; }

# Marks a repository:tag as already on Docker Hub.
publish_docker() { touch "$REL_STUB_DIR/dockerhub/$(echo "$1" | tr '/' '_')"; }

# ===========================================================================
# rel_base_version (pure)
# ===========================================================================

# The version to publish is the rc version with its candidate suffix taken off. This is the
# whole of the "build identity" decision in one function: an rc build is what ships, under the
# base version its artefacts are named for.

assert_eq "5.3.0" "$(rel_base_version 5.3.0-rc-100)" \
    "rel_base_version strips the release-candidate suffix"

assert_eq "5.3.0" "$(rel_base_version 5.3.0)" \
    "rel_base_version leaves a version with no suffix alone"

assert_eq "5.3.10" "$(rel_base_version 5.3.10-rc-7)" \
    "rel_base_version handles a two-digit patch"

# Only a trailing `-rc-<digits>` is a candidate suffix. A feature-branch version carries the
# branch name and a short commit, and mangling it into something that looks releasable is
# exactly the accident the guards below exist to catch - so it must not even be attempted.
assert_eq "5.3.0-my-branch-abc1234" "$(rel_base_version 5.3.0-my-branch-abc1234)" \
    "rel_base_version does not touch a feature-branch version"

assert_eq "5.3.0-rc-x" "$(rel_base_version 5.3.0-rc-x)" \
    "rel_base_version only strips a numeric candidate suffix"

# ===========================================================================
# resolve: the version to publish
# ===========================================================================

setup_stub
out="$(rel_resolve 2>&1)"; rc=$?
assert_eq "0" "$rc" "resolve: succeeds on a build that has never been released"
assert_contains "$(outputs)" "version=5.3.0" "resolve: publishes under the base version"
assert_contains "$(outputs)" "build=20260901055547-100" "resolve: names the build to validate"
assert_contains "$(outputs)" "run_id=42" "resolve: carries the CI run that holds the docs"
assert_contains "$(outputs)" "sha=abc1234def5678" "resolve: carries the commit the release targets"
assert_contains "$(calls)" "--with-display-name" "resolve: finds the build by its display name"

# The rc version is the GHCR tag the images are re-tagged *from*, so the publication needs both
# versions: the one that was built and the one being published.
assert_contains "$(outputs)" "rc_version=5.3.0-rc-100" "resolve: carries the rc version to re-tag from"
assert_contains "$(outputs)" "build_id=100" "resolve: carries the build id the changelog measures to"

# The CI run recorded on the build is picked by workflow name, not by position: the property is
# a list, and reading [0] would pick the wrong run the day anything else records itself there.
setup_stub
cat > "$REL_STUB_DIR/build.json" <<'JSON'
{"data":{"build":{
  "id": 100,
  "name": "20260901055547-100",
  "displayName": "5.3.0-rc-100",
  "gitCommitProperty": {"value": {"commit": "abc1234def5678"}},
  "buildGitHubWorkflowRunProperty": {"value": {"workflows": [
    {"runId": 7, "name": "Demo smoke", "runNumber": 3, "event": "workflow_dispatch"},
    {"runId": 42, "name": "CI", "runNumber": 100, "event": "push"}
  ]}}
}}}
JSON
out="$(rel_resolve 2>&1)"; rc=$?
assert_eq "0" "$rc" "resolve: succeeds when the build records more than one run"
assert_contains "$(outputs)" "run_id=42" "resolve: picks the CI run, not the first one"

# A build carrying no commit cannot be tagged, and `gh release create --target` would fail
# halfway through the publication rather than before it.
setup_stub
cat > "$REL_STUB_DIR/build.json" <<'JSON'
{"data":{"build":{
  "id": 100,
  "name": "20260901055547-100",
  "displayName": "5.3.0-rc-100",
  "gitCommitProperty": null,
  "buildGitHubWorkflowRunProperty": {"value": {"workflows": [{"runId": 42, "name": "CI"}]}}
}}}
JSON
out="$(rel_resolve 2>&1)"; rc=$?
assert_eq "1" "$rc" "resolve: fails when the build records no commit"

# Yontrack being unreachable must not read as "this version was never released": the guards are
# only worth something if a failure to check them stops the release.
setup_stub
touch "$REL_STUB_DIR/graphql_transport_fails"
out="$(rel_resolve 2>&1)"; rc=$?
assert_eq "1" "$rc" "resolve: fails when Yontrack cannot be reached"

# An explicit version must be the base version: the image displays the version it was built as,
# and a release only re-tags it.
setup_stub
out="$(RELEASE_VERSION=5.4.0 rel_resolve 2>&1)"; rc=$?
assert_eq "1" "$rc" "resolve: refuses an explicit version other than the base version"
assert_contains "$out" "5.3.0" "resolve: names the version the image was built as"
assert_contains "$out" "5.4.0" "resolve: names the version it refused"

setup_stub
out="$(RELEASE_VERSION=5.3.0 rel_resolve 2>&1)"; rc=$?
assert_eq "0" "$rc" "resolve: accepts an explicit version equal to the base version"
assert_contains "$(outputs)" "version=5.3.0" "resolve: publishes under that version"

setup_stub
echo "5.3.0" > "$REL_STUB_DIR/tags"
out="$(rel_resolve 2>&1)"; rc=$?
assert_eq "1" "$rc" "resolve: refuses a version whose git tag already exists"
assert_contains "$out" "5.3.0" "resolve: names the version it refused"
assert_contains "$out" "already" "resolve: says the tag is already there"

# All four repositories are guarded, not just the first: the legacy `nemerosa/*` pair and the
# `yontrack/*` pair are pushed together, so any one of them already carrying the tag means the
# release ran before.
for repo in nemerosa/ontrack nemerosa/ontrack-ui yontrack/yontrack yontrack/yontrack-ui; do
    setup_stub
    publish_docker "$repo:5.3.0"
    out="$(rel_resolve 2>&1)"; rc=$?
    assert_eq "1" "$rc" "resolve: refuses when $repo:5.3.0 is already on Docker Hub"
    assert_contains "$out" "$repo" "resolve: names the repository that already has the tag"
done

# An rc tag on Docker Hub is not what is being guarded - only the version about to be
# published. Guarding the rc version would refuse every release, since rc images are what CI
# pushes to GHCR.
setup_stub
publish_docker "yontrack/yontrack:5.3.0-rc-100"
out="$(rel_resolve 2>&1)"; rc=$?
assert_eq "0" "$rc" "resolve: an existing rc tag does not block the release"

setup_stub
touch "$REL_STUB_DIR/search_empty"
out="$(rel_resolve 2>&1)"; rc=$?
assert_eq "1" "$rc" "resolve: fails when Yontrack does not know the version"
assert_contains "$out" "5.3.0-rc-100" "resolve: names the version it could not find"

# A build with no `release` property has its own name as its display name, and that name is not
# a version. Publishing under it would tag Docker Hub with a timestamp.
setup_stub
cat > "$REL_STUB_DIR/search.json" <<'JSON'
{"Id":"100","Name":"20260901055547-100","DisplayName":"20260901055547-100"}
JSON
out="$(RELEASE_BUILD_VERSION=20260901055547-100 rel_resolve 2>&1)"; rc=$?
assert_eq "1" "$rc" "resolve: refuses a build whose display name is not a version"
assert_contains "$out" "version" "resolve: says what is wrong with it"

# ===========================================================================
# docs: the artefact has to be there before anything is published
# ===========================================================================

setup_stub
out="$(REL_RUN_ID=42 REL_VERSION=5.3.0 REL_SHA=abc1234def5678 rel_docs 2>&1)"; rc=$?
assert_eq "0" "$rc" "docs: succeeds when the artefact is on the run"
assert_contains "$(outputs)" "artifact_id=901" "docs: names the artefact to download"
assert_contains "$(calls)" "actions/runs/42/artifacts" "docs: asks the CI run recorded on the build"

# The message is the point of this step. 90 days of artefact retention is a real release
# deadline, and the operator has to be told the one thing that fixes it.
setup_stub
cat > "$REL_STUB_DIR/artifacts.json" <<'JSON'
{"artifacts":[{"id": 901, "name": "docs-site", "expired": true}]}
JSON
out="$(REL_RUN_ID=42 REL_VERSION=5.3.0 REL_SHA=abc1234def5678 rel_docs 2>&1)"; rc=$?
assert_eq "1" "$rc" "docs: fails on an expired artefact"
assert_contains "$out" "docs artifact expired for 5.3.0" "docs: names the version in the message"
assert_contains "$out" "re-run CI on abc1234def5678" "docs: says which commit to re-run"

setup_stub
echo '{"artifacts":[]}' > "$REL_STUB_DIR/artifacts.json"
out="$(REL_RUN_ID=42 REL_VERSION=5.3.0 REL_SHA=abc1234def5678 rel_docs 2>&1)"; rc=$?
assert_eq "1" "$rc" "docs: fails when the artefact was never uploaded"
assert_contains "$out" "docs artifact expired for 5.3.0" "docs: reports a missing artefact the same way"

setup_stub
touch "$REL_STUB_DIR/artifacts_fails"
out="$(REL_RUN_ID=42 REL_VERSION=5.3.0 REL_SHA=abc1234def5678 rel_docs 2>&1)"; rc=$?
assert_eq "1" "$rc" "docs: fails when the run cannot be read"

# A build with no GitHub workflow run property has no run to download from. That is a broken
# build registration, not an expired artefact, and it reads differently.
setup_stub
cat > "$REL_STUB_DIR/build.json" <<'JSON'
{"data":{"build":{
  "id": 100,
  "name": "20260901055547-100",
  "displayName": "5.3.0-rc-100",
  "gitCommitProperty": {"value": {"commit": "abc1234def5678"}},
  "buildGitHubWorkflowRunProperty": null
}}}
JSON
out="$(rel_resolve 2>&1)"; rc=$?
assert_eq "1" "$rc" "resolve: fails when the build records no CI run"
assert_contains "$out" "run" "resolve: says the CI run is missing"

# ===========================================================================
# notes: a check, not a publication step
# ===========================================================================

setup_stub
out="$(REL_VERSION=5.3.0 rel_notes 2>&1)"; rc=$?
assert_eq "0" "$rc" "notes: passes when the page is published and linked"

# The published site is what is checked, past the CDN's copy.
assert_contains "$(calls)" "https://docs.yontrack.com/yontrack/release-notes/5.3.0.html?nocache=" \
    "notes: asks the site for the page, past the CDN's copy"
assert_contains "$(calls)" "https://docs.yontrack.com/yontrack/release-notes/index.html?nocache=" \
    "notes: asks the site for the index, past the CDN's copy"

setup_stub
rm "$REL_NOTES_DIR/5.3.0.html"
out="$(REL_VERSION=5.3.0 rel_notes 2>&1)"; rc=$?
assert_eq "1" "$rc" "notes: fails when the release page is not published"
assert_contains "$out" "release-notes/5.3.0.html is not published" "notes: names the page it expected"
assert_contains "$out" "src/doc/docs/yontrack/release-notes/5.3.0.md" "notes: says where to write it"

setup_stub
rm "$REL_NOTES_DIR/index.html"
out="$(REL_VERSION=5.3.0 rel_notes 2>&1)"; rc=$?
assert_eq "1" "$rc" "notes: fails when the index is not published"

# A page nobody can reach from the index is a page nobody reads, and the GitHub release links
# to it: an unreachable page makes the release notes a dead end.
setup_stub
cat > "$REL_NOTES_DIR/index.html" <<'HTML'
<h1>Release notes</h1>
<h2>Archive</h2>
<ul><li><a href="v5.html">v5</a></li></ul>
HTML
out="$(REL_VERSION=5.3.0 rel_notes 2>&1)"; rc=$?
assert_eq "1" "$rc" "notes: fails when the page is not linked from the index"
assert_contains "$out" "not linked from https://docs.yontrack.com/yontrack/release-notes/index.html" "notes: names the index"

# The archive pages mention versions in prose. Matching on the version alone would pass on
# a sentence naming 5.3.0, so the link target is what is matched.
setup_stub
cat > "$REL_NOTES_DIR/index.html" <<'HTML'
<h1>Release notes</h1>
<p>Nothing here yet, but 5.3.0 is coming.</p>
<ul><li><a href="v5.html">v5</a></li></ul>
HTML
out="$(REL_VERSION=5.3.0 rel_notes 2>&1)"; rc=$?
assert_eq "1" "$rc" "notes: a version mentioned in prose is not a link"

# The site is published a few minutes after the push, and the CDN keeps its pages for five: the
# check looks again before failing, and passes as soon as the page shows up.
setup_stub
rm "$REL_NOTES_DIR/5.3.0.html"
out="$(REL_VERSION=5.3.0 REL_NOTES_ATTEMPTS=3 rel_notes 2>&1)"; rc=$?
assert_eq "1" "$rc" "notes: fails once every look has failed"
assert_eq "3" "$(grep -c 'release-notes/5.3.0.html' "$REL_STUB_DIR/calls.log")" "notes: looks as many times as it is told"
assert_contains "$out" "Looking again" "notes: says it looks again"

setup_stub
rm "$REL_NOTES_DIR/5.3.0.html"
# The page is published while the check waits: `sleep` is where it shows up.
# shellcheck disable=SC2329  # invoked by rel_notes, which this overrides it for
sleep() { echo "<h1>Release 5.3.0</h1>" > "$REL_NOTES_DIR/5.3.0.html"; }
out="$(REL_VERSION=5.3.0 REL_NOTES_ATTEMPTS=3 rel_notes 2>&1)"; rc=$?
unset -f sleep
assert_eq "0" "$rc" "notes: passes once the page is published"

# ===========================================================================
# body: the release notes link first, the changelog second
# ===========================================================================

# End-user prose lives in the release notes, internals in the release where developers look for them,
# and neither is duplicated. The order is the whole convention: whoever opens the release sees
# the readable page first.

setup_stub
body="$(REL_VERSION=5.3.0 REL_BUILD_ID=100 rel_body 2>/dev/null)"; rc=$?
assert_eq "0" "$rc" "body: succeeds"
assert_contains "$body" "https://docs.yontrack.com/yontrack/release-notes/5.3.0.html" "body: links the release notes page"
assert_contains "$body" "#1672" "body: carries the commit changelog"

notes_at="${body%%release-notes/5.3.0.html*}"
assert_not_contains "$notes_at" "#1672" "body: puts the release notes link before the changelog"

assert_contains "$(calls)" "--from-promotion RELEASE" \
    "body: takes the changelog since the last released build"

# `--to` is spelled out because this workflow registers no build of its own, so the CLI has no
# build context in the environment to read the upper boundary from.
assert_contains "$(calls)" "--to 100" "body: measures the changelog to the build being released"

# The first release after this pipeline lands has no previous RELEASE build to compare against,
# and a changelog that cannot be computed must not sink the release: the release notes page is the part
# a human wrote, and it is still there.
setup_stub
touch "$REL_STUB_DIR/changelog_fails"
body="$(REL_VERSION=5.3.0 REL_BUILD_ID=100 rel_body 2>/dev/null)"; rc=$?
assert_eq "0" "$rc" "body: survives a changelog that cannot be computed"
assert_contains "$body" "release-notes/5.3.0.html" "body: still links the release notes page"

# ===========================================================================
# Versions: which one is highest, and what came before it
# ===========================================================================

# Field-by-field numeric comparison rather than `sort -V`: the release runs on ubuntu-latest but
# this suite is run by hand on a developer machine too, and BSD sort's `-V` is not the same
# function as GNU's. Three numbers compared as numbers has no such argument.

# The predicates answer with their exit status, which assert_eq cannot read.
yes_no() { if "$@"; then echo yes; else echo no; fi; }
version_gt() { yes_no rel_version_gt "$1" "$2"; }

assert_eq "yes" "$(version_gt 5.4.0 5.3.9)" "rel_version_gt: a higher minor wins"
assert_eq "yes" "$(version_gt 5.3.2 5.3.1)" "rel_version_gt: a higher patch wins"
assert_eq "yes" "$(version_gt 6.0.0 5.99.99)" "rel_version_gt: a higher major wins"
assert_eq "no" "$(version_gt 5.3.1 5.3.1)" "rel_version_gt: equal is not greater"
assert_eq "no" "$(version_gt 5.3.1 5.3.2)" "rel_version_gt: a lower patch loses"

# The one comparison a string sort gets wrong, and the one that would matter: 5.3.10 came after
# 5.3.9, not before it.
assert_eq "yes" "$(version_gt 5.3.10 5.3.9)" "rel_version_gt: 10 is greater than 9, not less"

setup_stub
cat > "$REL_STUB_DIR/tags" <<'TAGS'
5.3.0
5.3.1
5.4.0
5.4.1
TAGS
assert_eq "5.3.1" "$(rel_previous_version 5.3.2)" \
    "rel_previous_version: the release a patch follows, not the newest release"
assert_eq "5.4.1" "$(rel_previous_version 5.4.2)" \
    "rel_previous_version: the newest release when the version is on top"
assert_eq "" "$(rel_previous_version 5.3.0)" \
    "rel_previous_version: empty when nothing came before"

# Only release tags count. The repository carries `experimental-pipeline-427ea0a` and friends,
# and a `5.3.1-rc-4` is a candidate rather than a release.
setup_stub
cat > "$REL_STUB_DIR/tags" <<'TAGS'
5.3.0
5.3.1-rc-4
experimental-pipeline-427ea0a
5.2.2
TAGS
assert_eq "5.3.0" "$(rel_previous_version 5.3.2)" \
    "rel_previous_version: ignores anything that is not a released version"

# ===========================================================================
# resolve: the "Latest release" decision
# ===========================================================================

# `gh release create` defaults `make_latest` to true, so a 5.3.2 published after 5.4.0 would take
# the repository's "Latest release" badge and flip the README's shields.io version - announcing a
# patch of the previous minor as the current release. The decision is made here, next to
# `rel_check_unpublished`, which already reads the tag list.

setup_stub
cat > "$REL_STUB_DIR/tags" <<'TAGS'
5.3.0
5.3.1
TAGS
out="$(RELEASE_BUILD_VERSION=5.4.0-rc-7 rel_resolve 2>&1)"; rc=$?
assert_eq "0" "$rc" "resolve: succeeds on the newest version"
assert_contains "$(outputs)" "latest=true" "resolve: the highest version becomes Latest"

setup_stub
cat > "$REL_STUB_DIR/tags" <<'TAGS'
5.3.0
5.3.1
5.4.0
TAGS
cat > "$REL_STUB_DIR/search.json" <<'JSON'
{"Id":"120","Name":"20260901055547-120","DisplayName":"5.3.2-rc-3"}
JSON
out="$(RELEASE_BUILD_VERSION=5.3.2-rc-3 rel_resolve 2>&1)"; rc=$?
assert_eq "0" "$rc" "resolve: succeeds on a patch of the previous minor"
assert_contains "$(outputs)" "version=5.3.2" "resolve: publishes the patch under its base version"
assert_contains "$(outputs)" "latest=false" "resolve: a patch behind a newer minor is not Latest"

# The very first release has no tags at all to compare against, and it is certainly the latest.
setup_stub
out="$(rel_resolve 2>&1)"; rc=$?
assert_eq "0" "$rc" "resolve: succeeds with no tags at all"
assert_contains "$(outputs)" "latest=true" "resolve: the first release is Latest"

# ===========================================================================
# resolve: a build on a branch other than main
# ===========================================================================

# A patch build lives on the Yontrack branch `release-5.3` - the escaped form of the SCM branch
# `release/5.3`. `release.yml`'s `branch` input defaults to `main`, so before #1702 the GOLD
# workflow, which passed only the version, resolved every patch against main and failed there.

setup_stub release-5.3
cat > "$REL_STUB_DIR/search.json" <<'JSON'
{"Id":"120","Name":"20260901055547-120","DisplayName":"5.3.2-rc-3"}
JSON
out="$(RELEASE_BUILD_VERSION=5.3.2-rc-3 rel_resolve 2>&1)"; rc=$?
assert_eq "0" "$rc" "resolve: succeeds against a release branch"
assert_contains "$(calls)" "--branch release-5.3" "resolve: looks the build up on the branch it was given"
assert_contains "$(outputs)" "build=20260901055547-120" "resolve: names the patch build to validate"

setup_stub release-5.3
touch "$REL_STUB_DIR/search_empty"
out="$(rel_resolve 2>&1)"; rc=$?
assert_eq "1" "$rc" "resolve: fails when the release branch does not have the version"
assert_contains "$out" "release-5.3" "resolve: names the branch it looked on"

# ===========================================================================
# body: the changelog fallback
# ===========================================================================

# A freshly cut release branch has no previously RELEASE-promoted build to measure from - 5.3.1
# was released from a build on main - so `--from-promotion RELEASE` returns nothing, on the one
# kind of release where "what changed" is the whole point. The git range is the changelog there:
# it is literally the cherry-picks.

setup_stub
echo "5.3.1" > "$REL_STUB_DIR/tags"
touch "$REL_STUB_DIR/changelog_fails"
body="$(REL_VERSION=5.3.2 REL_BUILD_ID=120 REL_SHA=abc1234def5678 rel_body 2>/dev/null)"; rc=$?
assert_eq "0" "$rc" "body: succeeds when only the git fallback is available"
assert_contains "$body" "#1701 Fix the thing" "body: falls back to the git log"
assert_not_contains "$body" "No changelog available" "body: does not degrade to the empty notice"
assert_contains "$(calls)" "5.3.1..abc1234def5678" "body: measures from the previous release to the build"

# An empty changelog and a failing one are the same problem to whoever reads the release.
setup_stub
echo "5.3.1" > "$REL_STUB_DIR/tags"
: > "$REL_STUB_DIR/changelog.md"
body="$(REL_VERSION=5.3.2 REL_BUILD_ID=120 REL_SHA=abc1234def5678 rel_body 2>/dev/null)"; rc=$?
assert_eq "0" "$rc" "body: succeeds when the changelog comes back empty"
assert_contains "$body" "#1701 Fix the thing" "body: an empty changelog also falls back to git"

# The Yontrack changelog wins when it has something to say: it carries the issue links and the
# semantic sections, which a raw git log does not.
setup_stub
echo "5.3.1" > "$REL_STUB_DIR/tags"
body="$(REL_VERSION=5.3.2 REL_BUILD_ID=120 REL_SHA=abc1234def5678 rel_body 2>/dev/null)"; rc=$?
assert_contains "$body" "#1672" "body: keeps the Yontrack changelog when there is one"
assert_not_contains "$body" "#1701 Fix the thing" "body: does not append the git log on top of it"
# Matched on the flag rather than on "git log": the stub logs `$*`, so argv[0] is never in
# calls.log and "git log" could not appear there whether or not git was called.
assert_not_contains "$(calls)" "--no-merges" "body: does not even ask git when it does not have to"

# The fallback needs a boundary and a commit. With neither - the first release ever, or a caller
# that did not pass the sha - the release still publishes, with the notice it had before.
setup_stub
touch "$REL_STUB_DIR/changelog_fails"
body="$(REL_VERSION=5.3.0 REL_BUILD_ID=100 REL_SHA=abc1234def5678 rel_body 2>/dev/null)"; rc=$?
assert_eq "0" "$rc" "body: survives having no previous release to measure from"
assert_contains "$body" "No changelog available" "body: says so rather than showing nothing"
assert_contains "$body" "release-notes/5.3.0.html" "body: still links the release notes page"

setup_stub
echo "5.3.1" > "$REL_STUB_DIR/tags"
touch "$REL_STUB_DIR/changelog_fails"
touch "$REL_STUB_DIR/git_log_fails"
body="$(REL_VERSION=5.3.2 REL_BUILD_ID=120 REL_SHA=abc1234def5678 rel_body 2>/dev/null)"; rc=$?
assert_eq "0" "$rc" "body: survives a git log that fails too"
assert_contains "$body" "No changelog available" "body: falls all the way back to the notice"

# ===========================================================================
# Pre-releases, legacy shape: `X.Y-alpha.N` and `X.Y-beta.N`
# ===========================================================================

# The legacy shape, published up to `6.0-beta.6` and never renamed: a `VERSION` of `6.0-alpha`
# built as `6.0-alpha.N`, which CI turned into `6.0-alpha.N-rc-<run>` (#1987). The new shape,
# `6.0.0-alpha.N`, is tested in the next section; both must keep working.
#
# A pre-release goes through GOLD like any other release (#2070). What differs is decided by
# the version alone: GitHub marks it as a pre-release and never as Latest, its notes start at the
# previous pre-release, and its release notes page is the page of its stage - see the last section.

is_prerelease() { yes_no rel_is_prerelease "$1"; }
is_valid() { yes_no rel_valid_version "$1"; }

assert_eq "yes" "$(is_prerelease 6.0-alpha.0)" "rel_is_prerelease: an alpha is a pre-release"
assert_eq "yes" "$(is_prerelease 6.0-beta.12)" "rel_is_prerelease: a beta is a pre-release"
assert_eq "no" "$(is_prerelease 6.0.0)" "rel_is_prerelease: a GA is not a pre-release"
assert_eq "no" "$(is_prerelease 6.0-rc.1)" "rel_is_prerelease: only alpha and beta are pre-release stages"

assert_eq "yes" "$(is_valid 5.3.0)" "rel_valid_version: still accepts a GA version"
assert_eq "yes" "$(is_valid 6.0-alpha.0)" "rel_valid_version: accepts an alpha"
assert_eq "yes" "$(is_valid 6.0-beta.3)" "rel_valid_version: accepts a beta"
assert_eq "no" "$(is_valid 6.0-alpha)" "rel_valid_version: refuses a stage with no number"
assert_eq "no" "$(is_valid 6.0-gamma.1)" "rel_valid_version: refuses an unknown stage"
assert_eq "no" "$(is_valid 6.0-alpha.0-rc-12)" "rel_valid_version: refuses a pre-release candidate"
assert_eq "no" "$(is_valid 6.0-alpha.0-my-branch-abc1234)" "rel_valid_version: refuses a feature-branch version"

assert_eq "6.0-alpha.0" "$(rel_base_version 6.0-alpha.0-rc-123)" \
    "rel_base_version strips the candidate suffix off a pre-release"

# alpha < beta < GA within a minor, and the whole of a minor's pre-releases above the previous one.
assert_eq "yes" "$(version_gt 6.0-alpha.1 6.0-alpha.0)" "rel_version_gt: a later alpha wins"
assert_eq "yes" "$(version_gt 6.0-alpha.10 6.0-alpha.9)" "rel_version_gt: alpha 10 is greater than alpha 9"
assert_eq "yes" "$(version_gt 6.0-beta.0 6.0-alpha.9)" "rel_version_gt: any beta is above every alpha"
assert_eq "yes" "$(version_gt 6.0.0 6.0-beta.3)" "rel_version_gt: the GA is above every beta"
assert_eq "yes" "$(version_gt 6.0.0 6.0-alpha.3)" "rel_version_gt: the GA is above every alpha"
assert_eq "yes" "$(version_gt 6.0-alpha.0 5.5.7)" "rel_version_gt: the first alpha is above the previous minor"
assert_eq "yes" "$(version_gt 6.0.1 6.0-beta.4)" "rel_version_gt: a patch is above the minor's betas"
assert_eq "yes" "$(version_gt 6.1-alpha.0 6.0.5)" "rel_version_gt: a minor's alpha is above the previous minor's patches"
assert_eq "no" "$(version_gt 5.5.8 6.0-alpha.0)" "rel_version_gt: a patch of the previous minor is below an alpha"
assert_eq "no" "$(version_gt 6.0-alpha.2 6.0-alpha.2)" "rel_version_gt: equal pre-releases are not greater"
assert_eq "no" "$(version_gt 6.0-beta.0 6.0.0)" "rel_version_gt: a beta is below its GA"

# resolve: the first alpha gets through validation - the "dry run" the cutover depends on.
setup_stub
cat > "$REL_STUB_DIR/tags" <<'TAGS'
5.5.6
5.5.7
TAGS
cat > "$REL_STUB_DIR/search.json" <<'JSON'
{"Id":"200","Name":"20261010055547-200","DisplayName":"6.0-alpha.0-rc-200"}
JSON
out="$(RELEASE_BUILD_VERSION=6.0-alpha.0-rc-200 rel_resolve 2>&1)"; rc=$?
assert_eq "0" "$rc" "resolve: accepts the first alpha"
assert_contains "$(outputs)" "version=6.0-alpha.0" "resolve: publishes an alpha under its base version"
assert_contains "$(outputs)" "rc_version=6.0-alpha.0-rc-200" "resolve: carries the alpha's rc version"
assert_contains "$(outputs)" "prerelease=true" "resolve: says the version is a pre-release"
assert_contains "$(outputs)" "latest=false" "resolve: a pre-release is never Latest, even the highest version"

# Never Latest, even with nothing released at all to compare against.
setup_stub
out="$(RELEASE_BUILD_VERSION=6.0-beta.2-rc-7 rel_resolve 2>&1)"; rc=$?
assert_eq "0" "$rc" "resolve: accepts a beta"
assert_contains "$(outputs)" "latest=false" "resolve: a pre-release with no tags around is still not Latest"

setup_stub
out="$(rel_resolve 2>&1)"; rc=$?
assert_contains "$(outputs)" "prerelease=false" "resolve: says a GA version is not a pre-release"

# A pre-release is guarded like any release.
setup_stub
echo "6.0-alpha.0" > "$REL_STUB_DIR/tags"
out="$(RELEASE_BUILD_VERSION=6.0-alpha.0-rc-200 rel_resolve 2>&1)"; rc=$?
assert_eq "1" "$rc" "resolve: refuses a pre-release whose git tag already exists"

setup_stub
publish_docker "yontrack/yontrack:6.0-alpha.0"
out="$(RELEASE_BUILD_VERSION=6.0-alpha.0-rc-200 rel_resolve 2>&1)"; rc=$?
assert_eq "1" "$rc" "resolve: refuses a pre-release already on Docker Hub"

# Pre-releases do not take Latest, and they do not keep a GA from taking it either: 6.0.0 after
# its betas, or a 5.5.x patch while 6.0 is still in alpha, are both the highest GA.
setup_stub
cat > "$REL_STUB_DIR/tags" <<'TAGS'
5.5.7
6.0-alpha.0
6.0-beta.1
TAGS
out="$(RELEASE_BUILD_VERSION=6.0.0-rc-300 rel_resolve 2>&1)"; rc=$?
assert_eq "0" "$rc" "resolve: accepts the GA after its pre-releases"
assert_contains "$(outputs)" "latest=true" "resolve: the GA after its pre-releases is Latest"

setup_stub
cat > "$REL_STUB_DIR/tags" <<'TAGS'
5.5.7
6.0-alpha.0
TAGS
out="$(RELEASE_BUILD_VERSION=5.5.8-rc-4 rel_resolve 2>&1)"; rc=$?
assert_eq "0" "$rc" "resolve: accepts a patch of the previous minor during the alphas"
assert_contains "$(outputs)" "latest=true" "resolve: an alpha does not keep a patch from being Latest"

# The notes base. A pre-release starts at the previous pre-release of its own X.Y, alpha or beta;
# failing that, at the highest GA below it. A GA ignores pre-releases altogether.
setup_stub
cat > "$REL_STUB_DIR/tags" <<'TAGS'
5.0-beta.3
5.4.2
5.5.6
5.5.7
TAGS
assert_eq "5.5.7" "$(rel_previous_version 6.0-alpha.0)" \
    "rel_previous_version: the first alpha starts at the previous GA"

cat >> "$REL_STUB_DIR/tags" <<'TAGS'
6.0-alpha.0
6.0-alpha.1
TAGS
assert_eq "6.0-alpha.1" "$(rel_previous_version 6.0-alpha.2)" \
    "rel_previous_version: a later alpha starts at the previous alpha"
assert_eq "6.0-alpha.1" "$(rel_previous_version 6.0-beta.0)" \
    "rel_previous_version: the first beta starts at the last alpha"
assert_eq "5.5.7" "$(rel_previous_version 6.0.0)" \
    "rel_previous_version: the GA starts at the previous GA, not at its alphas"

cat >> "$REL_STUB_DIR/tags" <<'TAGS'
6.0-beta.0
5.5.8
TAGS
assert_eq "6.0-beta.0" "$(rel_previous_version 6.0-beta.1)" \
    "rel_previous_version: a later beta starts at the previous beta"
assert_eq "5.5.8" "$(rel_previous_version 6.0.0)" \
    "rel_previous_version: the GA ignores its pre-releases"
assert_eq "5.5.7" "$(rel_previous_version 5.5.8)" \
    "rel_previous_version: a patch of the previous minor ignores the pre-releases above it"

# Another minor's pre-releases are not a base: 6.1-alpha.0 starts at the last 6.0.x.
cat >> "$REL_STUB_DIR/tags" <<'TAGS'
6.0.0
6.0.1
TAGS
assert_eq "6.0.1" "$(rel_previous_version 6.1-alpha.0)" \
    "rel_previous_version: a pre-release ignores the previous minor's pre-releases"

# ===========================================================================
# Semantic versions (#2068): `X.Y.0-stage.N`, and `rc.<run>` candidates
# ===========================================================================

# Every version main builds is SemVer 2.0.0 now: `6.0.0-beta.7`, whose candidate is
# `6.0.0-beta.7.rc.<run>`, and `6.0.1`, whose candidate is `6.0.1-rc.<run>`. The legacy
# pre-releases stay published under their own names, and release.yml always runs from main, so a
# `5.5.N-rc-R` build from release/5.5 must still be released exactly as before.

assert_eq "6.0.1" "$(rel_base_version 6.0.1-rc.700)" \
    "rel_base_version strips a GA candidate's rc.<run>"
assert_eq "6.0.0-beta.6" "$(rel_base_version 6.0.0-beta.6.rc.700)" \
    "rel_base_version strips a pre-release candidate's rc.<run>"
assert_eq "6.0.0-alpha.0" "$(rel_base_version 6.0.0-alpha.0.rc.12)" \
    "rel_base_version strips an alpha candidate's rc.<run>"
assert_eq "5.5.9" "$(rel_base_version 5.5.9-rc-41)" \
    "rel_base_version still strips a 5.5 candidate's -rc-<run>"
assert_eq "6.0-beta.5" "$(rel_base_version 6.0-beta.5-rc-650)" \
    "rel_base_version still strips a legacy pre-release candidate's -rc-<run>"
assert_eq "6.0.0-claude-foo-pipeline-abc1234" "$(rel_base_version 6.0.0-claude-foo-pipeline-abc1234)" \
    "rel_base_version does not touch a feature-branch version in the new shape"
assert_eq "6.0.1-rc.x" "$(rel_base_version 6.0.1-rc.x)" \
    "rel_base_version only strips a numeric rc.<run>"

assert_eq "yes" "$(is_valid 6.0.0-alpha.0)" "rel_valid_version: accepts an alpha in the new shape"
assert_eq "yes" "$(is_valid 6.0.0-beta.6)" "rel_valid_version: accepts a beta in the new shape"
assert_eq "no" "$(is_valid 6.0.0-beta)" "rel_valid_version: refuses a new-shape stage with no number"
assert_eq "no" "$(is_valid 6.0.0-beta.6.rc.700)" "rel_valid_version: refuses a pre-release candidate"
assert_eq "no" "$(is_valid 6.0.1-rc.700)" "rel_valid_version: refuses a GA candidate"
assert_eq "no" "$(is_valid 6.0.0-claude-foo-pipeline-abc1234)" "rel_valid_version: refuses a new-shape feature-branch version"

assert_eq "yes" "$(is_prerelease 6.0.0-alpha.0)" "rel_is_prerelease: a new-shape alpha is a pre-release"
assert_eq "yes" "$(is_prerelease 6.0.0-beta.6)" "rel_is_prerelease: a new-shape beta is a pre-release"
assert_eq "yes" "$(is_prerelease 6.0-beta.5)" "rel_is_prerelease: a legacy beta is still a pre-release"
assert_eq "no" "$(is_prerelease 6.0.1)" "rel_is_prerelease: a patch is not a pre-release"

# The legacy shape is patch 0: the numbering carries on across the switch, and so does the order.
assert_eq "yes" "$(version_gt 6.0.0-beta.6 6.0-beta.5)" "rel_version_gt: the first new-shape beta is above the last legacy one"
assert_eq "no" "$(version_gt 6.0-beta.6 6.0.0-beta.7)" "rel_version_gt: a legacy beta is below a later new-shape one"
assert_eq "yes" "$(version_gt 6.0.0-beta.10 6.0.0-beta.9)" "rel_version_gt: beta 10 is greater than beta 9"
assert_eq "yes" "$(version_gt 6.0.0-beta.0 6.0.0-alpha.9)" "rel_version_gt: a new-shape beta is above every alpha"
assert_eq "yes" "$(version_gt 6.0.0 6.0.0-beta.9)" "rel_version_gt: the GA is above its new-shape betas"
assert_eq "yes" "$(version_gt 6.0.1 6.0.0-beta.9)" "rel_version_gt: a patch is above the new-shape betas"
assert_eq "yes" "$(version_gt 6.0.0-alpha.0 5.5.9)" "rel_version_gt: a new-shape alpha is above the previous minor"
assert_eq "no" "$(version_gt 5.5.9 6.0.0-alpha.0)" "rel_version_gt: a 5.5 patch is below a new-shape alpha"

# resolve: every alpha and beta is a GitHub pre-release and never Latest, legacy or not; a GA
# never is a pre-release.
# A fresh stub holding build $2 named $1, with the tags $3, on the branch $4 (main by default);
# run in this shell, not in a `$( )`, so that the case sees the stub it sets up.
stub_rc_build() {
    setup_stub "${4:-main}"
    [ -n "${3:-}" ] && printf '%s\n' "$3" > "$REL_STUB_DIR/tags"
    printf '{"Id":"%s","Name":"20261012055547-%s","DisplayName":"%s"}\n' "$2" "$2" "$1" \
        > "$REL_STUB_DIR/search.json"
}
TAGS_6_0="5.5.7
5.5.8
6.0-alpha.0
6.0-beta.5"

stub_rc_build 6.0.0-alpha.0.rc.200 200
out="$(RELEASE_BUILD_VERSION=6.0.0-alpha.0.rc.200 rel_resolve 2>&1)"; rc=$?
assert_eq "0" "$rc" "resolve: accepts a new-shape alpha"
assert_contains "$(outputs)" "version=6.0.0-alpha.0" "resolve: publishes a new-shape alpha under its base version"
assert_contains "$(outputs)" "rc_version=6.0.0-alpha.0.rc.200" "resolve: carries the new-shape rc version"
assert_contains "$(outputs)" "prerelease=true" "resolve: a new-shape alpha is a pre-release"
assert_contains "$(outputs)" "latest=false" "resolve: a new-shape alpha is not Latest"

stub_rc_build 6.0.0-beta.6.rc.700 700 "$TAGS_6_0"
out="$(RELEASE_BUILD_VERSION=6.0.0-beta.6.rc.700 rel_resolve 2>&1)"; rc=$?
assert_eq "0" "$rc" "resolve: accepts the first new-shape beta after the legacy ones"
assert_contains "$(outputs)" "version=6.0.0-beta.6" "resolve: publishes the beta under its base version"
assert_contains "$(outputs)" "prerelease=true" "resolve: a new-shape beta is a pre-release"
assert_contains "$(outputs)" "latest=false" "resolve: a new-shape beta is not Latest"

stub_rc_build 6.0-beta.5-rc-650 650 "5.5.8"
out="$(RELEASE_BUILD_VERSION=6.0-beta.5-rc-650 rel_resolve 2>&1)"; rc=$?
assert_eq "0" "$rc" "resolve: still accepts a legacy beta candidate"
assert_contains "$(outputs)" "version=6.0-beta.5" "resolve: publishes a legacy beta under its base version"
assert_contains "$(outputs)" "prerelease=true" "resolve: a legacy beta is a pre-release"
assert_contains "$(outputs)" "latest=false" "resolve: a legacy beta is not Latest"

stub_rc_build 6.0.0-rc.900 900 "$TAGS_6_0
6.0.0-beta.6"
out="$(RELEASE_BUILD_VERSION=6.0.0-rc.900 rel_resolve 2>&1)"; rc=$?
assert_eq "0" "$rc" "resolve: accepts the GA candidate"
assert_contains "$(outputs)" "version=6.0.0" "resolve: publishes the GA under its base version"
assert_contains "$(outputs)" "prerelease=false" "resolve: the GA is not a pre-release"
assert_contains "$(outputs)" "latest=true" "resolve: the GA after its betas is Latest"

stub_rc_build 6.0.1-rc.950 950 "$TAGS_6_0
6.0.0-beta.6
6.0.0"
out="$(RELEASE_BUILD_VERSION=6.0.1-rc.950 rel_resolve 2>&1)"; rc=$?
assert_eq "0" "$rc" "resolve: accepts a patch candidate"
assert_contains "$(outputs)" "version=6.0.1" "resolve: publishes the patch under its base version"
assert_contains "$(outputs)" "prerelease=false" "resolve: a patch is not a pre-release"
assert_contains "$(outputs)" "latest=true" "resolve: the newest patch is Latest"

# 5.5, unchanged: a `5.5.N-rc-R` build from release/5.5 is released as before, and is Latest only
# while no 6.0 GA exists.
stub_rc_build 5.5.9-rc-41 41 "$TAGS_6_0
6.0.0-beta.6"
out="$(RELEASE_BUILD_VERSION=5.5.9-rc-41 rel_resolve 2>&1)"; rc=$?
assert_eq "0" "$rc" "resolve: still accepts a 5.5 candidate"
assert_contains "$(outputs)" "version=5.5.9" "resolve: publishes a 5.5 patch under its base version"
assert_contains "$(outputs)" "prerelease=false" "resolve: a 5.5 patch is not a pre-release"
assert_contains "$(outputs)" "latest=true" "resolve: the new-shape betas do not keep a 5.5 patch from being Latest"

stub_rc_build 5.5.9-rc-41 41 "$TAGS_6_0
6.0.0"
out="$(RELEASE_BUILD_VERSION=5.5.9-rc-41 rel_resolve 2>&1)"; rc=$?
assert_eq "0" "$rc" "resolve: still accepts a 5.5 candidate after the 6.0 GA"
assert_contains "$(outputs)" "latest=false" "resolve: a 5.5 patch after the 6.0 GA is not Latest"

# The notes base: the major.minor comes from the version, not from what precedes the first
# hyphen, which is `6.0` for a legacy pre-release and `6.0.0` for a new one.
setup_stub
printf '%s\n' "$TAGS_6_0" > "$REL_STUB_DIR/tags"
assert_eq "6.0-beta.5" "$(rel_previous_version 6.0.0-beta.6)" \
    "rel_previous_version: the first new-shape beta starts at the last legacy one"
assert_eq "6.0-alpha.0" "$(rel_previous_version 6.0.0-beta.0)" \
    "rel_previous_version: a new-shape stage starts at a legacy pre-release of its X.Y"
echo "6.0.0-beta.6" >> "$REL_STUB_DIR/tags"
assert_eq "6.0.0-beta.6" "$(rel_previous_version 6.0.0-beta.7)" \
    "rel_previous_version: a new-shape beta starts at the previous new-shape beta"
assert_eq "5.5.8" "$(rel_previous_version 6.0.0)" \
    "rel_previous_version: the GA ignores its pre-releases, legacy or new"
printf '6.0.0\n6.0.1\n' >> "$REL_STUB_DIR/tags"
assert_eq "6.0.1" "$(rel_previous_version 6.1.0-alpha.0)" \
    "rel_previous_version: a new-shape pre-release ignores the previous minor's pre-releases"
assert_eq "5.5.8" "$(rel_previous_version 5.5.9)" \
    "rel_previous_version: a 5.5 patch ignores everything above it"

# ===========================================================================
# One release process for alpha, beta and GA (#2070)
# ===========================================================================

# Two kinds of build: development builds, and builds granted GOLD on `main` or a release branch.
# A pre-release is published by the same steps as a GA - release notes page, RELEASE_NOTES, RELEASE, one body
# shape - and only the stage cells differ: the page's name, and the GitHub pre-release flag.

# resolve: only `main` and a release branch are released, in both spellings of the release branch
# (see "Two names for one branch" in doc/dev-guide/patch-release.md). Before anything else: GOLD
# on a `v7` build would otherwise publish `7.0.0-rc.R` as `7.0.0`.
for branch in v7 claude-foo-pipeline feature/foo release-6 release/6.0-hotfix mainline; do
    setup_stub "$branch"
    out="$(RELEASE_BUILD_VERSION=7.0.0-rc.5 rel_resolve 2>&1)"; rc=$?
    assert_eq "1" "$rc" "resolve: refuses the branch $branch"
    assert_contains "$out" "$branch" "resolve: names the branch it refused ($branch)"
    assert_eq "" "$(calls)" "resolve: refuses $branch before asking anything"
    assert_eq "" "$(outputs)" "resolve: outputs nothing for $branch"
done

setup_stub v7
out="$(rel_resolve 2>&1)"
assert_contains "$out" "never released" "resolve: says a major branch is never released"

# The check comes first, even before the version is looked at.
setup_stub v7
out="$(RELEASE_BUILD_VERSION="" rel_resolve 2>&1)"; rc=$?
assert_eq "1" "$rc" "resolve: refuses a major branch with no version"
assert_contains "$out" "v7" "resolve: the branch is what it refuses first"

for branch in main release/6.0 release-6.0 release-5.5; do
    setup_stub "$branch"
    out="$(rel_resolve 2>&1)"; rc=$?
    assert_eq "0" "$rc" "resolve: accepts the branch $branch"
done

# The page name: the version with the pre-release number removed, one page per stage.
assert_eq "6.0.0-alpha" "$(rel_notes_page 6.0.0-alpha.3)" "rel_notes_page: an alpha's page is its stage's"
assert_eq "6.0.0-alpha" "$(rel_notes_page 6.0.0-alpha.0)" "rel_notes_page: every alpha shares it"
assert_eq "6.0.0-beta" "$(rel_notes_page 6.0.0-beta.6)" "rel_notes_page: a beta's page is its stage's"
assert_eq "6.0.0-beta" "$(rel_notes_page 6.0.0-beta.12)" "rel_notes_page: a two-digit beta too"
assert_eq "6.0.0" "$(rel_notes_page 6.0.0)" "rel_notes_page: a GA's page is its version"
assert_eq "6.0.1" "$(rel_notes_page 6.0.1)" "rel_notes_page: a patch's page is its version"
assert_eq "5.5.9" "$(rel_notes_page 5.5.9)" "rel_notes_page: a 5.5 patch's page is its version"
assert_eq "no" "$(yes_no rel_notes_page 6.0.1-rc.7)" "rel_notes_page: a candidate has no page"

stub_rc_build 6.0.0-beta.6.rc.700 700 "$TAGS_6_0"
out="$(RELEASE_BUILD_VERSION=6.0.0-beta.6.rc.700 rel_resolve 2>&1)"; rc=$?
assert_contains "$(outputs)" "notes_page=6.0.0-beta" "resolve: names the page a beta is checked against"

setup_stub
out="$(rel_resolve 2>&1)"; rc=$?
assert_contains "$(outputs)" "notes_page=5.3.0" "resolve: names the page a GA is checked against"

# A page on the stub site, linked from the index as mkdocs renders the links.
add_notes_page() {
    echo "<h1>$1</h1>" > "$REL_NOTES_DIR/$1.html"
    echo "<ul><li><a href=\"$1.html\">$1</a></li></ul>" >> "$REL_NOTES_DIR/index.html"
}

# notes: checked for every release, with no `report=false` way out - RELEASE_NOTES is reported
# for an alpha, a beta and a GA alike, so RELEASE follows for all three.
for stage in "6.0.0-alpha.3 6.0.0-alpha" "6.0.0-beta.6 6.0.0-beta" "6.0.0 6.0.0"; do
    read -r version page <<< "$stage"

    setup_stub
    add_notes_page "$page"
    out="$(REL_VERSION=$version rel_notes 2>&1)"; rc=$?
    assert_eq "0" "$rc" "notes: $version passes with $page"
    assert_not_contains "$(outputs)" "report=false" "notes: $version is not let off RELEASE_NOTES"

    setup_stub
    out="$(REL_VERSION=$version rel_notes 2>&1)"; rc=$?
    assert_eq "1" "$rc" "notes: $version fails with no $page"
    assert_contains "$out" "$page.html" "notes: names the page $version needs"

    setup_stub
    echo "<h1>$page</h1>" > "$REL_NOTES_DIR/$page.html"
    out="$(REL_VERSION=$version rel_notes 2>&1)"; rc=$?
    assert_eq "1" "$rc" "notes: $version fails when $page is not linked from the index"
done

# The page is renamed from stage to stage: the alpha's page does not do for a beta.
setup_stub
add_notes_page 6.0.0-alpha
out="$(REL_VERSION=6.0.0-beta.0 rel_notes 2>&1)"; rc=$?
assert_eq "1" "$rc" "notes: the alpha's page does not do for the first beta"
assert_contains "$out" "6.0.0-beta.html" "notes: names the beta's page"

# body: one shape for the three stages - the release notes link, then the changes. Only the page
# differs, so with the page masked the three bodies are the same text.
first_shape=""
for stage in "6.0.0-alpha.3 6.0.0-alpha" "6.0.0-beta.6 6.0.0-beta" "6.0.0 6.0.0"; do
    read -r version page <<< "$stage"
    setup_stub
    body="$(REL_VERSION=$version REL_BUILD_ID=700 REL_SHA=abc1234def5678 rel_body 2>/dev/null)"; rc=$?
    assert_eq "0" "$rc" "body: succeeds for $version"
    assert_contains "$body" "## Release notes" "body: $version opens on the release notes"
    assert_contains "$body" "https://docs.yontrack.com/yontrack/release-notes/$page.html" "body: $version links $page"
    assert_contains "$body" "## Changes" "body: $version carries the changes"
    assert_contains "$body" "#1672" "body: $version carries Yontrack's changelog"
    assert_not_contains "$body" "Pre-release" "body: $version has no pre-release section"
    shape="$(printf '%s' "$body" | sed -E 's#/release-notes/[A-Za-z0-9.-]+\.html#/release-notes/PAGE#')"
    [ -n "$first_shape" ] || first_shape="$shape"
    assert_eq "$first_shape" "$shape" "body: $version has the same shape as an alpha"
done

# The changelog boundary of a pre-release, and of a GA following a GA: the previous RELEASE build
# of the branch - `6.0.0-beta.6` from `6.0.0-beta.5`, `6.0.1` from `6.0.0`.
setup_stub
printf '%s\n6.0.0-beta.5\n' "$TAGS_6_0" > "$REL_STUB_DIR/tags"
body="$(REL_VERSION=6.0.0-beta.6 REL_BUILD_ID=700 REL_SHA=abc1234def5678 rel_body 2>/dev/null)"
assert_contains "$(calls)" "--to 700 --from-promotion RELEASE" "body: a beta measures from the previous RELEASE"
assert_not_contains "$(calls)" "buildProjectFilter" "body: a beta does not look for the previous GA"

setup_stub
printf '%s\n6.0.0-beta.6\n6.0.0\n' "$TAGS_6_0" > "$REL_STUB_DIR/tags"
body="$(REL_VERSION=6.0.1 REL_BUILD_ID=950 REL_SHA=abc1234def5678 rel_body 2>/dev/null)"
assert_contains "$(calls)" "--to 950 --from-promotion RELEASE" "body: a GA following a GA measures from the previous RELEASE"
assert_not_contains "$(calls)" "buildProjectFilter" "body: a GA following a GA does not look for the previous GA"

# A pre-release whose Yontrack changelog is empty still falls back to the git range from the
# previous pre-release.
setup_stub
printf '%s\n6.0.0-beta.6\n' "$TAGS_6_0" > "$REL_STUB_DIR/tags"
touch "$REL_STUB_DIR/changelog_fails"
body="$(REL_VERSION=6.0.0-beta.7 REL_BUILD_ID=720 REL_SHA=abc1234def5678 rel_body 2>/dev/null)"
assert_contains "$(calls)" "6.0.0-beta.6..abc1234def5678" "body: a beta falls back to the git range from the previous beta"
assert_contains "$body" "#1701 Fix the thing" "body: and carries it"

# A GA following pre-releases of its own X.Y.Z measures from the previous GA, not from the last
# beta: `6.0.0` covers everything since 5.5.x. That GA may sit on another branch, so it is found
# across the project by its release property.
setup_stub
printf '%s\n6.0.0-beta.6\n' "$TAGS_6_0" > "$REL_STUB_DIR/tags"
echo '{"data":{"builds":[{"id":558}]}}' > "$REL_STUB_DIR/released_build.json"
body="$(REL_VERSION=6.0.0 REL_BUILD_ID=900 REL_SHA=abc1234def5678 rel_body 2>/dev/null)"; rc=$?
assert_eq "0" "$rc" "body: succeeds for the GA after its betas"
assert_contains "$(calls)" "--to 900 --from 558" "body: the GA after its betas measures from the previous GA's build"
assert_not_contains "$(calls)" "--from-promotion" "body: not from the last RELEASE, which is a beta"
assert_contains "$(calls)" "buildProjectFilter" "body: looks the previous GA up across the project"
assert_contains "$(calls)" "5.5.8" "body: by its version"
assert_contains "$body" "#1672" "body: carries Yontrack's changelog from there"
assert_contains "$body" "release-notes/6.0.0.html" "body: and links the GA's page"

# Legacy pre-releases count as the GA's pre-releases too: `6.0-beta.5` is `6.0.0-beta.5`.
setup_stub
printf '5.5.8\n6.0-beta.5\n' > "$REL_STUB_DIR/tags"
echo '{"data":{"builds":[{"id":558}]}}' > "$REL_STUB_DIR/released_build.json"
body="$(REL_VERSION=6.0.0 REL_BUILD_ID=900 REL_SHA=abc1234def5678 rel_body 2>/dev/null)"
assert_contains "$(calls)" "--to 900 --from 558" "body: legacy betas are the GA's pre-releases too"

# The previous GA's build cannot be found: the git range from its tag.
setup_stub
printf '%s\n6.0.0-beta.6\n' "$TAGS_6_0" > "$REL_STUB_DIR/tags"
body="$(REL_VERSION=6.0.0 REL_BUILD_ID=900 REL_SHA=abc1234def5678 rel_body 2>/dev/null)"; rc=$?
assert_eq "0" "$rc" "body: succeeds when the previous GA's build cannot be found"
assert_contains "$(calls)" "5.5.8..abc1234def5678" "body: falls back to the git range from the previous GA's tag"
assert_not_contains "$(calls)" "--from-promotion" "body: still not from the last RELEASE"
assert_contains "$body" "#1701 Fix the thing" "body: carries the git range"

setup_stub
printf '%s\n6.0.0-beta.6\n' "$TAGS_6_0" > "$REL_STUB_DIR/tags"
touch "$REL_STUB_DIR/graphql_transport_fails"
body="$(REL_VERSION=6.0.0 REL_BUILD_ID=900 REL_SHA=abc1234def5678 rel_body 2>/dev/null)"; rc=$?
assert_eq "0" "$rc" "body: survives Yontrack failing the previous GA's lookup"
assert_contains "$(calls)" "5.5.8..abc1234def5678" "body: and falls back to the git range"

# publish: every alpha and beta is a GitHub pre-release and never Latest; a GA is never a
# pre-release, and is Latest only when it is the highest GA.
publish() {
    REL_VERSION="$1" REL_BUILD_ID=700 REL_SHA=abc1234def5678 rel_publish > /dev/null 2>&1
}

setup_stub
printf '%s\n' "$TAGS_6_0" > "$REL_STUB_DIR/tags"
publish 6.0.0-alpha.3; rc=$?
assert_eq "0" "$rc" "publish: succeeds for an alpha"
assert_contains "$(calls)" "release create 6.0.0-alpha.3 --title 6.0.0-alpha.3 --target abc1234def5678 --latest=false --prerelease" \
    "publish: an alpha is a pre-release, never Latest"
assert_contains "$(cat "$REL_STUB_DIR/release_notes.md")" "release-notes/6.0.0-alpha.html" "publish: an alpha's notes are the body"

setup_stub
printf '%s\n' "$TAGS_6_0" > "$REL_STUB_DIR/tags"
publish 6.0.0-beta.6
assert_contains "$(calls)" "--latest=false --prerelease" "publish: a beta is a pre-release, never Latest"

setup_stub
printf '%s\n6.0.0-beta.6\n' "$TAGS_6_0" > "$REL_STUB_DIR/tags"
publish 6.0.0
assert_contains "$(calls)" "release create 6.0.0 --title 6.0.0 --target abc1234def5678 --latest=true --notes-file -" \
    "publish: the highest GA is Latest"
assert_not_contains "$(calls)" "--prerelease" "publish: a GA is not a pre-release"

setup_stub
printf '%s\n6.0.0\n' "$TAGS_6_0" > "$REL_STUB_DIR/tags"
publish 5.5.9
assert_contains "$(calls)" "--latest=false --notes-file -" "publish: a GA below the highest is not Latest"
assert_not_contains "$(calls)" "--prerelease" "publish: and not a pre-release either"

setup_stub
publish ""; rc=$?
assert_eq "1" "$rc" "publish: refuses to run with no version"
assert_not_contains "$(calls)" "release create" "publish: creates nothing then"

# meta: the page is recorded on the build, so that everything keyed off RELEASE can link it.
setup_stub
out="$(REL_BUILD_ID=700 REL_VERSION=6.0.0-beta.6 rel_meta 2>&1)"; rc=$?
assert_eq "0" "$rc" "meta: records the page"
assert_contains "$(calls)" "MetaInfoPropertyById" "meta: as a meta-info item"
assert_contains "$(calls)" "id: 700" "meta: on the build being released"
assert_contains "$(calls)" "release-notes-page" "meta: under the name the CI config reads"
assert_contains "$(calls)" "value: \\\"6.0.0-beta\\\"" "meta: with the stage's page"
assert_contains "$(calls)" "append: true" "meta: next to the build's other items"

setup_stub
touch "$REL_STUB_DIR/meta_errors"
out="$(REL_BUILD_ID=700 REL_VERSION=6.0.0-beta.6 rel_meta 2>&1)"; rc=$?
assert_eq "1" "$rc" "meta: fails when Yontrack refuses the item"
assert_contains "$out" "Build not found" "meta: says why"

setup_stub
out="$(REL_VERSION=6.0.0-beta.6 rel_meta 2>&1)"; rc=$?
assert_eq "1" "$rc" "meta: refuses to run with no build"

# 5.5, unchanged: a `5.5.N-rc-R` from release/5.5 goes through the GA path it always took -
# `5.5.N`, the changelog since the last RELEASE, a GA on GitHub.
stub_rc_build 5.5.9-rc-41 41 "$TAGS_6_0
6.0.0-beta.6" release-5.5
out="$(RELEASE_BUILD_VERSION=5.5.9-rc-41 rel_resolve 2>&1)"; rc=$?
assert_eq "0" "$rc" "5.5: resolve accepts the candidate on release-5.5"
assert_contains "$(outputs)" "version=5.5.9" "5.5: published under its base version"
assert_contains "$(outputs)" "notes_page=5.5.9" "5.5: checked against 5.5.9"
assert_contains "$(outputs)" "prerelease=false" "5.5: not a pre-release"
add_notes_page 5.5.9
out="$(REL_VERSION=5.5.9 rel_notes 2>&1)"; rc=$?
assert_eq "0" "$rc" "5.5: the release notes check passes on 5.5.9"
: > "$REL_STUB_DIR/calls.log"
body="$(REL_VERSION=5.5.9 REL_BUILD_ID=41 REL_SHA=abc1234def5678 rel_body 2>/dev/null)"
assert_contains "$body" "release-notes/5.5.9.html" "5.5: the body links 5.5.9"
assert_contains "$(calls)" "--to 41 --from-promotion RELEASE" "5.5: the changelog runs from the last RELEASE"
assert_not_contains "$(calls)" "buildProjectFilter" "5.5: no previous-GA lookup"
: > "$REL_STUB_DIR/calls.log"
publish 5.5.9
assert_contains "$(calls)" "release create 5.5.9" "5.5: published on GitHub"
assert_contains "$(calls)" "--latest=true --notes-file -" "5.5: Latest while no 6.0 GA exists"
assert_not_contains "$(calls)" "--prerelease" "5.5: not a GitHub pre-release"

report_tests
