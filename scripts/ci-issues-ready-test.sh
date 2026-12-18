#!/usr/bin/env bash
#
# Tests for ci-issues-ready.sh (#2221). `gh` is stubbed on the PATH: it answers the runs and the
# issues from canned JSON and records every command that would change an issue, which is what the
# assertions read - nothing here talks to GitHub. `git` and `jq` are the real ones, against a
# throwaway repository in the temporary directory. The last section reads
# .github/workflows/ci.yml, to check that the job waits for every other one.
#
# Usage: scripts/ci-issues-ready-test.sh

# Deliberate throughout: jq programs and Markdown with backticks are single-quoted.
# shellcheck disable=SC2016

set -uo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

# Load ci-issues-ready.sh as a library: defines the functions, runs nothing.
CI_ISSUES_READY_LIB_ONLY=1
export CI_ISSUES_READY_LIB_ONLY
# shellcheck source=ci-issues-ready.sh
source "$SCRIPT_DIR/ci-issues-ready.sh"

# Assertions, shared with the other shell suites.
# shellcheck source=shell-test-lib.sh
source "$SCRIPT_DIR/shell-test-lib.sh"

WORK="$(mktemp -d "${TMPDIR:-/tmp}/ci-issues-ready-test.XXXXXX")" || {
    echo "FATAL: could not create a temporary directory" >&2
    exit 1
}
trap 'rm -rf "$WORK"' EXIT
mkdir -p "$WORK/bin" "$WORK/gh/issues"

# The script is run for real below: not as a library, and from the environment set here alone.
unset CI_ISSUES_READY_LIB_ONLY
unset GITHUB_SHA GITHUB_RUN_ID GITHUB_SERVER_URL CI_ISSUES_READY_BEFORE CI_ISSUES_READY_NEEDS \
    CI_ISSUES_READY_OPTIONAL_JOBS CI_ISSUES_READY_BRANCH CI_ISSUES_READY_WORKFLOW \
    CI_ISSUES_READY_DRY_RUN
# A git hook or a wrapper exports these: the throwaway repository must be the one git works on.
unset GIT_DIR GIT_WORK_TREE GIT_INDEX_FILE
export GITHUB_REPOSITORY="acme/widgets"

# ===========================================================================
# The subjects
# ===========================================================================

parsed="$(cir_parse_subjects <<'IN'
aaa1 #1234 Some message
aaa2 docs: a subject without an issue [skip ci]
aaa3 #12 Another one
aaa4 Fix #77 in passing
aaa5 #88: a colon is not a space
aaa6 #99
aaa7 # 5 a space before the number
aaa8 #0 no issue zero
aaa9 #0123 no leading zero
aab0 #1234 The same issue again
aab1 #45 #46 only the first number
aab2 build(deps): bump dompurify (#2100)
aab3 Merge pull request #2101 from acme/branch
aab4 ##3 two hashes
aab5 #4x not a number
IN
)"
assert_eq "1234 aaa1
12 aaa3
1234 aab0
45 aab1" "$parsed" "subjects: only '#<number> <message>' at the very start names an issue"

grouped="$(printf '%s\n' "$parsed" | cir_group)"
assert_eq "$(printf '1234\taaa1 aab0\n12\taaa3\n45\taab1')" "$grouped" \
    "subjects: one line per issue, in first-seen order, with all its commits"
assert_eq "" "$(printf '' | cir_parse_subjects | cir_group)" "subjects: no commit, no issue"

# ===========================================================================
# A repository:  c1 - c2 - c3 - c4 - c5 (main)
#                       \
#                        s1 (side: not an ancestor of main)
# ===========================================================================

REPO="$WORK/repo"
git init -q -b main "$REPO"
cd "$REPO" || exit 1
git config user.email test@example.com
git config user.name Test
git config commit.gpgsign false
commit() {
    # The body and the trailer name other issues: they must never be read.
    git commit -q --allow-empty --no-verify -m "$1" -m "Mentions #9001 in the body." -m "Refs: #9002"
    git rev-parse HEAD
}
c1="$(commit "chore: the first commit")"
c2="$(commit "#101 With a milestone")"
git checkout -q -b side
s1="$(commit "#666 On a side branch")"
git checkout -q main
c3="$(commit "#102 Without a milestone")"
c4="$(commit "docs: nothing to see [skip ci]")"
c5="$(commit "#101 With a milestone, again")"

# ===========================================================================
# The stub
# ===========================================================================

# `gh api .../runs?...` answers runs.json, `gh api .../issues/N` answers issues/N.json - a 404
# when there is none, a 500 when issues/N.fail exists. `gh issue ...` is appended to calls.log,
# one command per line, and fails when a file named after its verb and the number exists
# (fail-edit-101).
cat > "$WORK/bin/gh" <<'STUB'
#!/usr/bin/env bash
set -uo pipefail
case "$1" in
    api)
        echo "$2" >> "$STUB_GH/api.log"
        case "$2" in
            */actions/workflows/*)
                [ -e "$STUB_GH/runs.fail" ] && { echo "gh: Server Error (HTTP 500)" >&2; exit 1; }
                cat "$STUB_GH/runs.json"
                ;;
            */issues/*)
                n="${2##*/}"
                [ -e "$STUB_GH/issues/$n.fail" ] && { echo "gh: Server Error (HTTP 500)" >&2; exit 1; }
                [ -e "$STUB_GH/issues/$n.json" ] || { echo "gh: Not Found (HTTP 404)" >&2; exit 1; }
                cat "$STUB_GH/issues/$n.json"
                ;;
            *) echo "stub gh: unexpected api call: $2" >&2; exit 2 ;;
        esac
        ;;
    issue)
        printf '%s\n' "$*" >> "$STUB_GH/calls.log"
        [ -e "$STUB_GH/fail-$2-$3" ] && { echo "gh: Server Error (HTTP 500)" >&2; exit 1; }
        exit 0
        ;;
    *) echo "stub gh: unexpected command: $*" >&2; exit 2 ;;
esac
STUB
chmod +x "$WORK/bin/gh"
export STUB_GH="$WORK/gh"
PATH="$WORK/bin:$PATH"

# Usage: runs ID:SHA[:CONCLUSION[:EVENT[:BRANCH]]]...  - in the order given
runs() {
    local spec id sha conclusion event branch
    for spec in "$@"; do
        IFS=: read -r id sha conclusion event branch <<< "$spec"
        jq -n --argjson id "$id" --arg sha "$sha" --arg c "${conclusion:-success}" \
            --arg e "${event:-push}" --arg b "${branch:-main}" \
            '{id: $id, head_sha: $sha, conclusion: $c, event: $e, head_branch: $b}'
    done | jq -s '{workflow_runs: .}' > "$STUB_GH/runs.json"
}

# Usage: issue NUMBER STATE LABELS(comma-separated) MILESTONE [BODY] [pr]
issue() {
    jq -n --argjson n "$1" --arg state "$2" --arg labels "$3" --arg m "$4" --arg body "${5:-}" \
        --arg pr "${6:-}" '
        {number: $n, state: $state, body: $body,
         labels: ($labels | split(",") | map(select(. != "") | {name: .})),
         milestone: (if $m == "" then null else {title: $m} end)}
        + (if $pr == "" then {} else {pull_request: {url: "x"}} end)' > "$STUB_GH/issues/$1.json"
}

reset_stub() {
    rm -rf "$STUB_GH"
    mkdir -p "$STUB_GH/issues"
    : > "$STUB_GH/calls.log"
    : > "$STUB_GH/api.log"
    runs
}

# The issues the commands of calls.log edited, on one line.
edited() {
    awk '$2 == "edit" { print $3 }' "$STUB_GH/calls.log" | tr '\n' ' ' | sed 's/ $//'
}

# What cir_main sets, for the functions called directly below.
# shellcheck disable=SC2034
CIR_REPO="$GITHUB_REPOSITORY" CIR_RUN_ID=500
# shellcheck disable=SC2034
CIR_BRANCH=main
# shellcheck disable=SC2034
CIR_WORKFLOW=ci.yml

# ===========================================================================
# The range
# ===========================================================================

reset_stub
runs "400:$c2"
assert_eq "$c2" "$(cir_previous_green "$c5" 2> /dev/null)" "range: the head of the previous green run"
assert_contains "$(cat "$STUB_GH/api.log")" \
    "repos/acme/widgets/actions/workflows/ci.yml/runs?branch=main&event=push&status=success" \
    "range: asks for the successful push runs of the workflow on the branch"

runs "500:$c4" "400:$c2"
assert_eq "$c2" "$(cir_previous_green "$c5" 2> /dev/null)" "range: this run is never its own previous run"

runs "300:$c1" "450:$c3" "400:$c2"
assert_eq "$c3" "$(cir_previous_green "$c5" 2> /dev/null)" "range: the most recent run, whatever the order of the answer"

runs "460:$s1" "400:$c2"
assert_eq "$c2" "$(cir_previous_green "$c5" 2> /dev/null)" \
    "range: a green run of a commit that is not an ancestor is passed over"

runs "470:$c5" "400:$c2"
assert_eq "$c2" "$(cir_previous_green "$c3" 2> /dev/null)" \
    "range: so is the run of a later commit that finished first"

runs "460:$c4:failure" "450:$c3:success:workflow_dispatch" "440:$c3:success:push:other" "400:$c1"
assert_eq "$c1" "$(cir_previous_green "$c5" 2> /dev/null)" \
    "range: only a successful push run on the branch counts"

runs "400:0123456789012345678901234567890123456789"
assert_eq "" "$(cir_previous_green "$c5" 2> /dev/null)" "range: a commit this clone does not have is no start"

touch "$STUB_GH/runs.fail"
out="$(cir_previous_green "$c5" 2>&1)"; rc=$?
assert_eq "1" "$rc" "range: not being able to read the runs fails - it is not 'no previous run'"
assert_contains "$out" "could not read the runs" "range: and says so"

reset_stub
runs "400:$c2"
assert_eq "$c2" "$(CI_ISSUES_READY_BEFORE="$c4" cir_range_base "$c5" 2> /dev/null)" \
    "range: the previous green run wins over the commit before the push"
runs
assert_eq "$c4" "$(CI_ISSUES_READY_BEFORE="$c4" cir_range_base "$c5" 2> /dev/null)" \
    "range: with no previous green run, the commit before the push"
assert_eq "" "$(CI_ISSUES_READY_BEFORE="$s1" cir_range_base "$c5" 2> /dev/null)" \
    "range: a commit before the push that is not an ancestor (forced push) is not used"
assert_eq "" "$(CI_ISSUES_READY_BEFORE="0000000000000000000000000000000000000000" cir_range_base "$c5" 2> /dev/null)" \
    "range: nor the all-zero one of a new branch"
assert_eq "" "$(cir_range_base "$c5" 2> /dev/null)" "range: nor a missing one"

assert_eq "$c3 #102 Without a milestone
$c4 docs: nothing to see [skip ci]
$c5 #101 With a milestone, again" "$(cir_commits "$c2" "$c5")" "commits: after the base, up to the head, oldest first"
assert_eq "$c5 #101 With a milestone, again" "$(cir_commits "" "$c5")" "commits: with no base, the head alone"
assert_eq "" "$(cir_commits "$c5" "$c5")" "commits: none when the previous green run was of this commit"

# ===========================================================================
# The results of the other jobs
# ===========================================================================

out="$(cir_check_needs '{"setup":{"result":"success"},"build":{"result":"success"}}' 2>&1)"; rc=$?
assert_eq "0" "$rc" "needs: every job succeeded"
out="$(cir_check_needs '{"setup":{"result":"success"},"security-fix-check":{"result":"skipped"}}' 2>&1)"; rc=$?
assert_eq "1" "$rc" "needs: a skipped job is not a green run"
assert_contains "$out" "security-fix-check: skipped" "needs: and is named"
out="$(CI_ISSUES_READY_OPTIONAL_JOBS="other security-fix-check" \
    cir_check_needs '{"setup":{"result":"success"},"security-fix-check":{"result":"skipped"}}' 2>&1)"; rc=$?
assert_eq "0" "$rc" "needs: unless it is one a green run may skip"
for result in failure cancelled; do
    out="$(CI_ISSUES_READY_OPTIONAL_JOBS="security-fix-check" \
        cir_check_needs "{\"setup\":{\"result\":\"success\"},\"security-fix-check\":{\"result\":\"$result\"}}" 2>&1)"; rc=$?
    assert_eq "1" "$rc" "needs: an optional job may be skipped, not $result"
done
out="$(cir_check_needs 'not json' 2>&1)"; rc=$?
assert_eq "1" "$rc" "needs: results that cannot be read fail"

# ===========================================================================
# The whole thing
# ===========================================================================

# c2..c5 names #101 (twice) and #102. #666 is on the side branch, #9001 and #9002 in bodies.
scenario() {
    reset_stub
    runs "400:$c2"
    issue 101 open "bug,status:wip" "6.0"
    issue 102 open "status:wip" ""
    issue 666 open "status:wip" "6.0"
    issue 9001 open "status:wip" "6.0"
    issue 9002 open "status:wip" "6.0"
}
run_main() {
    GITHUB_SHA="$c5" GITHUB_RUN_ID=500 "$SCRIPT_DIR/ci-issues-ready.sh" "$@"
}

scenario
out="$(run_main 2> "$WORK/log")"; rc=$?
calls="$(cat "$STUB_GH/calls.log")"
assert_eq "0" "$rc" "main: succeeds"
assert_eq 'issue edit 102 --repo acme/widgets --add-label status:ready --remove-label status:wip
issue comment 102 --repo acme/widgets --body Merged into `main` ('"${c3:0:10}"'): this issue is `status:ready`. It is kept open because it has no milestone: set the milestone, then close it. Green CI run: https://github.com/acme/widgets/actions/runs/500
issue edit 101 --repo acme/widgets --add-label status:ready --remove-label status:wip
issue close 101 --repo acme/widgets --reason completed --comment Merged into `main` ('"${c5:0:10}"'), ships with 6.0. Green CI run: https://github.com/acme/widgets/actions/runs/500' \
    "$calls" "main: one label edit per issue, then closed with its milestone, or commented and left open without one"
assert_not_contains "$(cat "$STUB_GH/api.log")" "issues/9001" "main: an issue named in a commit body is never read"
assert_not_contains "$(cat "$STUB_GH/api.log")" "issues/9002" "main: nor one named in a trailer"
assert_not_contains "$(cat "$STUB_GH/api.log")" "issues/666" "main: nor one of a commit outside the range"
assert_contains "$out" "| Ready, closed | 1 |" "main: the summary counts the closed issues"
assert_contains "$out" "| Ready, open (no milestone) | 1 |" "main: and those left open"
assert_contains "$out" "Commits covered: 3 (\`${c2:0:10}..${c5:0:10}\`)" "main: and names the range"

# Every commit of the issue is named, when the range holds them all.
scenario
runs "400:$c1"
run_main > /dev/null 2>&1
assert_contains "$(cat "$STUB_GH/calls.log")" "Merged into \`main\` (${c2:0:10}, ${c5:0:10}), ships with 6.0." \
    "main: the comment names every commit of the issue"

# No previous green run: the commit before the push, then the commit alone.
scenario
runs
CI_ISSUES_READY_BEFORE="$c4" run_main > /dev/null 2>&1
assert_eq "101" "$(edited)" "main: with no previous green run, the commits of the push"
scenario
runs
GITHUB_SHA="$c3" GITHUB_RUN_ID=500 "$SCRIPT_DIR/ci-issues-ready.sh" > /dev/null 2>&1
assert_eq "102" "$(edited)" "main: with nothing else to go by, the commit of the run alone"

# The issues that are left alone.
scenario
issue 101 open "status:wip" "6.0" "" pr
issue 102 closed "status:wip" ""
out="$(run_main 2> /dev/null)"; rc=$?
assert_eq "0" "$rc" "skip: leaving issues alone is not a failure"
assert_eq "" "$(cat "$STUB_GH/calls.log")" "skip: a pull request and a closed issue are not touched"
assert_contains "$out" "#101: a pull request" "skip: the pull request is reported"
assert_contains "$out" "#102: closed" "skip: the closed issue is reported"

scenario
issue 101 open "status:ready" "6.0"
issue 102 open "status:todo,ready-for-agent" ""
out="$(run_main 2> /dev/null)"; rc=$?
assert_eq "" "$(cat "$STUB_GH/calls.log")" "skip: an issue that is not status:wip is not touched - a re-run changes nothing"
assert_contains "$out" "| Left alone | 2 |" "skip: and is counted"

scenario
issue 101 open "security,status:wip" "6.0" 'Findings... <!-- security-fix:unit=npm/ws/8.23.2 -->'
rm "$STUB_GH/issues/102.json"
out="$(run_main 2> /dev/null)"; rc=$?
assert_eq "0" "$rc" "skip: an issue that does not exist is not a failure - it would fail every run from then on"
assert_eq "" "$(cat "$STUB_GH/calls.log")" "skip: a security-fix issue is left to its close-loop"
assert_contains "$out" "#102: no such issue" "skip: the missing issue is reported"

# A milestone title is somebody's text.
scenario
issue 101 open "status:wip" '6.0 @team `x` <b>'
run_main > /dev/null 2>&1
assert_contains "$(cat "$STUB_GH/calls.log")" "ships with 6.0 team x b. Green" \
    "main: nothing in a milestone title mentions or renders"

# Failures: the others are still processed, and the run fails at the end.
scenario
touch "$STUB_GH/issues/102.fail"
out="$(run_main 2> "$WORK/log")"; rc=$?
assert_eq "1" "$rc" "failure: an issue that cannot be read fails the run"
assert_contains "$(cat "$STUB_GH/calls.log")" "issue close 101" "failure: after the other issues were processed"
assert_contains "$out" "| Failures | 1 |" "failure: and it is counted"
assert_not_contains "$(cat "$STUB_GH/calls.log")" "102" "failure: the unread issue is not touched"

scenario
touch "$STUB_GH/fail-edit-102"
out="$(run_main 2> "$WORK/log")"; rc=$?
assert_eq "1" "$rc" "failure: a label edit that fails fails the run"
assert_not_contains "$(cat "$STUB_GH/calls.log")" "issue comment 102" "failure: and nothing more is done to that issue"
assert_contains "$(cat "$STUB_GH/calls.log")" "issue close 101" "failure: the next issue is still processed"

scenario
touch "$STUB_GH/fail-close-101"
out="$(run_main 2> "$WORK/log")"; rc=$?
assert_eq "1" "$rc" "failure: a close that fails fails the run"
assert_contains "$(cat "$WORK/log")" "#101: now status:ready, but could not close it" "failure: and says what is left to do"

scenario
touch "$STUB_GH/runs.fail"
out="$(run_main 2> "$WORK/log")"; rc=$?
assert_eq "1" "$rc" "failure: unreadable runs fail the run"
assert_eq "" "$(cat "$STUB_GH/calls.log")" "failure: before any issue is touched"

# Not a green run.
scenario
out="$(CI_ISSUES_READY_NEEDS='{"setup":{"result":"success"},"kdsl":{"result":"skipped"}}' run_main 2> "$WORK/log")"; rc=$?
assert_eq "1" "$rc" "needs: a run with a job skipped that should have run fails"
assert_eq "" "$(cat "$STUB_GH/calls.log")" "needs: and touches no issue"
scenario
out="$(CI_ISSUES_READY_NEEDS='{"setup":{"result":"success"},"security-fix-check":{"result":"skipped"}}' \
    CI_ISSUES_READY_OPTIONAL_JOBS="security-fix-check" run_main 2> "$WORK/log")"; rc=$?
assert_eq "0" "$rc" "needs: a green run with its optional job skipped goes on"
assert_contains "$(cat "$STUB_GH/calls.log")" "issue close 101" "needs: and processes the issues"

# Dry run.
scenario
out="$(run_main --dry-run 2> "$WORK/log")"; rc=$?
assert_eq "0" "$rc" "dry run: succeeds"
assert_eq "" "$(cat "$STUB_GH/calls.log")" "dry run: changes nothing"
assert_contains "$(cat "$WORK/log")" "dry run, not run: gh issue edit 101 --repo acme/widgets --add-label status:ready --remove-label status:wip" \
    "dry run: prints the edit it would make"
assert_contains "$(cat "$WORK/log")" "dry run, not run: gh issue close 101" "dry run: and the close"
assert_contains "$out" "dry run: nothing was changed" "dry run: the summary says so"
scenario
CI_ISSUES_READY_DRY_RUN=1 run_main > /dev/null 2>&1
assert_eq "" "$(cat "$STUB_GH/calls.log")" "dry run: also through the environment"

# An explicit range needs neither the runs nor GITHUB_SHA.
scenario
touch "$STUB_GH/runs.fail"
out="$("$SCRIPT_DIR/ci-issues-ready.sh" --range "$c1..$c3" 2> "$WORK/log")"; rc=$?
assert_eq "0" "$rc" "--range: succeeds without reading the runs"
assert_eq "101 102" "$(edited)" "--range: covers the commits it is given"
assert_not_contains "$(cat "$STUB_GH/calls.log")" "Green CI run" "--range: with no run, the comment links none"
out="$("$SCRIPT_DIR/ci-issues-ready.sh" --range "nope..$c3" 2>&1)"; rc=$?
assert_eq "1" "$rc" "--range: a base that is not a commit fails"
out="$("$SCRIPT_DIR/ci-issues-ready.sh" --range "$c3" 2>&1)"; rc=$?
assert_eq "1" "$rc" "--range: so does something that is not a range"
out="$("$SCRIPT_DIR/ci-issues-ready.sh" 2>&1)"; rc=$?
assert_eq "1" "$rc" "main: with neither GITHUB_SHA nor --range, fails"
out="$("$SCRIPT_DIR/ci-issues-ready.sh" --what 2>&1)"; rc=$?
assert_eq "1" "$rc" "main: an unknown option fails"

# ===========================================================================
# The workflow: the job waits for every other job
# ===========================================================================

# A job the `issues-ready` job does not need could fail without holding it back. `needs` is
# written one job per line there, which is what this reads.
CI_YML="$SCRIPT_DIR/../.github/workflows/ci.yml"
jobs="$(awk '/^jobs:/ { on = 1; next } on && /^  [a-z][a-z0-9-]*:$/ { sub(/:$/, ""); print $1 }' "$CI_YML" \
    | grep -v '^issues-ready$' | sort)"
needs="$(awk '
    /^  issues-ready:$/ { job = 1; next }
    job && /^  [a-z]/ { job = 0 }
    job && /^    needs:$/ { list = 1; next }
    job && list && /^      - / { print $2; next }
    job && list && /^    [a-z]/ { list = 0 }' "$CI_YML" | sort)"
assert_eq "$jobs" "$needs" "workflow: issues-ready needs every other job of ci.yml"
assert_contains "$jobs" "security-fix-check" "workflow: (the jobs were read)"

report_tests
