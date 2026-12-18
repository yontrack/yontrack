#!/usr/bin/env bash
#
# Marks the issues of a green `main` run ready, and closes them (#2221).
#
# Called by the last job of .github/workflows/ci.yml, `issues-ready`, on a push run on `main`
# whose every other job succeeded. It takes the commits between the previous green run and the
# commit of this one, reads the issue number of each subject, and moves every open `status:wip`
# issue to `status:ready` - closing it when it has a milestone. It is what a local session used to
# wait a whole CI run to do (docs/agents/issue-lifecycle.md). The logic lives here rather than
# inline in the workflow so that scripts/ci-issues-ready-test.sh can exercise it against a
# stubbed `gh` and a throwaway git repository. doc/dev-guide/ci-issues-ready.md describes the job.
#
# Usage: scripts/ci-issues-ready.sh [--dry-run] [--range BASE..HEAD]
#
#   --dry-run   Reads everything - the runs, the commits, the issues - and writes nothing: each
#               `gh` command that would change an issue is printed instead of being run. Also
#               CI_ISSUES_READY_DRY_RUN=1.
#   --range     The commits to cover, instead of working them out from the previous green run.
#               For a run by hand: `--dry-run --range 284fc156df~5..284fc156df`.
#
# The Markdown summary goes to stdout - the workflow appends it to the step summary - and the log
# to stderr. Exits non-zero when an issue could not be processed, after having tried them all.
#
# The commits
#
#   From the head commit of the previous successful push run of the workflow on the branch - this
#   run excluded - to GITHUB_SHA. "Previous" is the most recent such run whose commit is an
#   ancestor of GITHUB_SHA: runs on `main` go in parallel (ADR 0014), so a run of a *later* commit
#   can have finished first, and its commit is not a starting point. Starting there, and not at
#   the commit before the push, is what picks up the commits nothing ran for (`[skip ci]`) and
#   those of a run that failed. This job is part of the run: a run it fails in is not a green one,
#   so the next green run covers the same commits again - which is the retry.
#
#   With no such run among the last 50, CI_ISSUES_READY_BEFORE (`github.event.before`) is the
#   start if it is an ancestor; failing that, GITHUB_SHA is the only commit covered. Not being
#   able to *read* the runs is none of these: it fails, as a failed read must never look like "no
#   previous run" - the commits it would drop are never looked at again.
#
# The issues
#
#   Only from a subject of the form `#1234 Some message` - one `#<number>` at the very start,
#   followed by a space (*Commit messages* in CLAUDE.md). Never from a body or a trailer.
#
#   An issue is left alone when it does not exist, is a pull request, is closed, or does not carry
#   `status:wip` - which is what makes a re-run harmless, and leaves the issues in any other state
#   to whoever put them there. So is an issue of the nightly security-fix workflow (the
#   `<!-- security-fix:unit=` marker in its body): `scripts/security-fix.sh close-loop` moves that
#   one, once Yontrack no longer reports its findings, which a green run does not prove.
#
#   Otherwise: `status:wip` -> `status:ready` in one edit, then closed as completed with a comment
#   when it has a milestone, or commented and left open when it has none - a closed `status:ready`
#   issue without a milestone drops out of every release query. Never sets a milestone.
#
#   The label moves first. If the close or the comment then fails, the issue is `status:ready`,
#   so no later run touches it again: the error names what is left to do by hand.
#
# Environment:
#   GITHUB_REPOSITORY        owner/name (required)
#   GITHUB_SHA               the commit of the run (required without --range)
#   GITHUB_RUN_ID            this run: excluded from the previous runs, and linked in the comment
#   GITHUB_SERVER_URL        default https://github.com
#   CI_ISSUES_READY_BEFORE   `github.event.before`, the fallback start of the range
#   CI_ISSUES_READY_NEEDS    `toJSON(needs)` of the job. When set, every job in it must have
#                            succeeded, or be skipped and listed in CI_ISSUES_READY_OPTIONAL_JOBS;
#                            anything else fails before any issue is read
#   CI_ISSUES_READY_OPTIONAL_JOBS  space-separated jobs that a green run may skip (default: none)
#   CI_ISSUES_READY_BRANCH   default main
#   CI_ISSUES_READY_WORKFLOW default ci.yml
#   GH_TOKEN                 for `gh`: `issues: write`, `actions: read`. The GITHUB_TOKEN of the job

set -uo pipefail

# The marker the publishing job of the security-fix workflow writes in the issue of a fix unit.
CIR_SECURITY_FIX_MARKER='<!-- security-fix:unit='

cir_log() { echo "$*" >&2; }
cir_fail() { echo "ERROR: $*" >&2; }

# `<sha> <subject>` lines on stdin, `<number> <sha>` lines on stdout: one per subject of the form
# `#1234 Some message`. No leading zero, so that a number has one spelling.
cir_parse_subjects() {
    sed -n -E 's/^([0-9a-f]+) #([1-9][0-9]*) .*$/\2 \1/p'
}

# `<number> <sha>` lines on stdin, one `<number><TAB><sha> <sha>...` line per number on stdout,
# in the order the numbers were first seen.
cir_group() {
    awk '
        !($1 in seen) { seen[$1] = 1; order[++n] = $1 }
        !(($1, $2) in pair) { pair[$1, $2] = 1; shas[$1] = (shas[$1] == "" ? $2 : shas[$1] " " $2) }
        END { for (i = 1; i <= n; i++) printf "%s\t%s\n", order[i], shas[order[i]] }'
}

# Whether SHA is a commit of this clone and an ancestor of HEAD (or HEAD itself).
# Usage: cir_is_ancestor SHA HEAD
cir_is_ancestor() {
    printf '%s' "$1" | grep -Eq '^[0-9a-f]{40}$' || return 1
    git cat-file -e "$1^{commit}" 2> /dev/null || return 1
    git merge-base --is-ancestor "$1" "$2" 2> /dev/null
}

# Echoes the head commit of the previous green run: the most recent successful push run of the
# workflow on the branch, other than this one, whose commit is an ancestor of HEAD. Echoes
# nothing when there is none; fails when the runs cannot be read.
# Usage: cir_previous_green HEAD
cir_previous_green() {
    local head="$1" runs shas sha
    runs="$(gh api \
        "repos/$CIR_REPO/actions/workflows/$CIR_WORKFLOW/runs?branch=$CIR_BRANCH&event=push&status=success&per_page=50")" \
        || { cir_fail "could not read the runs of $CIR_WORKFLOW on $CIR_BRANCH"; return 1; }
    # The filters of the query, applied again: the answer decides which commits are covered.
    shas="$(printf '%s' "$runs" | jq -r --arg run "$CIR_RUN_ID" --arg branch "$CIR_BRANCH" '
        (.workflow_runs // [])
        | sort_by(.id) | reverse | .[]
        | select((.id | tostring) != $run)
        | select(.conclusion == "success" and .event == "push" and .head_branch == $branch)
        | .head_sha')" \
        || { cir_fail "could not parse the runs of $CIR_WORKFLOW on $CIR_BRANCH"; return 1; }
    for sha in $shas; do
        if cir_is_ancestor "$sha" "$head"; then
            echo "$sha"
            return 0
        fi
    done
}

# Echoes the commit the range starts after, or nothing when HEAD is the only commit covered.
# Usage: cir_range_base HEAD
cir_range_base() {
    local head="$1" previous before="${CI_ISSUES_READY_BEFORE:-}"
    previous="$(cir_previous_green "$head")" || return 1
    if [ -n "$previous" ]; then
        cir_log "Range: from the previous green run, ${previous:0:10}"
        echo "$previous"
    elif cir_is_ancestor "$before" "$head"; then
        cir_log "Range: no previous green run among the ancestors, from the commit before the push, ${before:0:10}"
        echo "$before"
    else
        cir_log "Range: no previous green run and no usable commit before the push, ${head:0:10} only"
    fi
}

# `<sha> <subject>` lines, oldest first. With no BASE, HEAD alone.
# Usage: cir_commits BASE HEAD
cir_commits() {
    if [ -n "$1" ]; then
        git log --reverse --format='%H %s' "$1..$2"
    else
        git log -1 --format='%H %s' "$2"
    fi
}

# Checks CI_ISSUES_READY_NEEDS, the results of the jobs this one needs: a run is green when each
# succeeded, or was skipped and may be (CI_ISSUES_READY_OPTIONAL_JOBS). The `if:` of the job
# already keeps it out of a run with a failed or cancelled job; this is the other half - a job
# skipped that should have run is not a green run either, and an expression cannot say that.
# Usage: cir_check_needs NEEDS_JSON
cir_check_needs() {
    local bad
    bad="$(printf '%s' "$1" | jq -r --arg optional "${CI_ISSUES_READY_OPTIONAL_JOBS:-}" '
        ($optional | split(" ") | map(select(. != ""))) as $o
        | to_entries[]
        | select(.value.result != "success"
            and ((.value.result == "skipped" and (.key | IN($o[]))) | not))
        | "\(.key): \(.value.result)"')" \
        || { cir_fail "could not read the results of the other jobs"; return 1; }
    if [ -n "$bad" ]; then
        cir_fail "this is not a green run, no issue is touched:"
        printf '%s\n' "$bad" | sed 's/^/  /' >&2
        return 1
    fi
}

# Usage: cir_record KIND TEXT
cir_record() {
    printf '%s\t%s\n' "$1" "$2" >> "$CIR_WORK/results"
    cir_log "$1: $2"
}

# Runs `gh` with the arguments, or prints them in a dry run.
cir_write() {
    if [ -n "$CIR_DRY_RUN" ]; then
        cir_log "  dry run, not run: gh $*"
        return 0
    fi
    gh "$@" > /dev/null < /dev/null
}

# One issue. Returns non-zero only on a failure worth failing the job for.
# Usage: cir_issue NUMBER "SHA SHA..."
cir_issue() {
    local n="$1" shas="$2" json verdict milestone commits="" sha run=""
    json="$(gh api "repos/$CIR_REPO/issues/$n" 2> "$CIR_WORK/err" < /dev/null)" || {
        # A number nobody can fix - a typo in a subject - must not fail every run from now on.
        if grep -Eq 'HTTP (404|410)' "$CIR_WORK/err"; then
            cir_record skipped "#$n: no such issue"
            return 0
        fi
        cir_fail "#$n: could not read it: $(tr '\n' ' ' < "$CIR_WORK/err")"
        return 1
    }
    verdict="$(printf '%s' "$json" | jq -r --arg marker "$CIR_SECURITY_FIX_MARKER" '
        if has("pull_request") then "a pull request"
        elif .state != "open" then "closed"
        elif ([.labels[]?.name] | index("status:wip")) == null then "not status:wip"
        elif ((.body // "") | contains($marker)) then "a security-fix issue, left to its close-loop"
        else "" end')" || { cir_fail "#$n: could not parse it"; return 1; }
    if [ -n "$verdict" ]; then
        cir_record skipped "#$n: $verdict"
        return 0
    fi
    # Text somebody typed, about to be written into a comment: nothing that mentions or renders.
    milestone="$(printf '%s' "$json" | jq -r '.milestone.title // "" | gsub("[`<>@\r\n\\[\\]]"; "") | .[0:100]')" \
        || { cir_fail "#$n: could not parse it"; return 1; }

    for sha in $shas; do
        commits="${commits:+$commits, }${sha:0:10}"
    done
    [ -n "$CIR_RUN_URL" ] && run=" Green CI run: $CIR_RUN_URL"

    cir_write issue edit "$n" --repo "$CIR_REPO" --add-label status:ready --remove-label status:wip \
        || { cir_fail "#$n: could not move it to status:ready"; return 1; }
    if [ -n "$milestone" ]; then
        cir_write issue close "$n" --repo "$CIR_REPO" --reason completed \
            --comment "Merged into \`$CIR_BRANCH\` ($commits), ships with $milestone.$run" \
            || { cir_fail "#$n: now status:ready, but could not close it - close it by hand ($milestone)"; return 1; }
        cir_record closed "#$n: ready and closed ($milestone) - $commits"
    else
        cir_write issue comment "$n" --repo "$CIR_REPO" \
            --body "Merged into \`$CIR_BRANCH\` ($commits): this issue is \`status:ready\`. It is kept open because it has no milestone: set the milestone, then close it.$run" \
            || { cir_fail "#$n: now status:ready and left open (no milestone), but could not comment"; return 1; }
        cir_record ready "#$n: ready, left open - no milestone - $commits"
    fi
}

# The Markdown summary, on stdout.
# Usage: cir_summary RANGE COMMIT_COUNT
cir_summary() {
    local results="$CIR_WORK/results" section
    count() { awk -F '\t' -v s="$1" '$1 == s' "$results" | wc -l | tr -d ' '; }
    echo "### Issues ready${CIR_DRY_RUN:+ (dry run: nothing was changed)}"
    echo
    echo "Commits covered: $2 (\`$1\`)."
    echo
    echo "| | Count |"
    echo "|---|---|"
    echo "| Ready, closed | $(count closed) |"
    echo "| Ready, open (no milestone) | $(count ready) |"
    echo "| Left alone | $(count skipped) |"
    echo "| Failures | $(count failed) |"
    for section in closed ready skipped failed; do
        if [ "$(count "$section")" -gt 0 ]; then
            echo
            echo "**$section**"
            echo
            awk -F '\t' -v s="$section" '$1 == s { print "- " $2 }' "$results"
        fi
    done
}

cir_usage() {
    echo "Usage: $0 [--dry-run] [--range BASE..HEAD]" >&2
}

cir_main() {
    local range="" base head commits issues n shas failures=0 tool label
    CIR_DRY_RUN="${CI_ISSUES_READY_DRY_RUN:-}"
    while [ $# -gt 0 ]; do
        case "$1" in
            --dry-run) CIR_DRY_RUN=1 ;;
            --range)
                [ $# -ge 2 ] || { cir_usage; return 1; }
                range="$2"
                shift
                ;;
            *) cir_usage; return 1 ;;
        esac
        shift
    done
    for tool in gh jq git; do
        command -v "$tool" > /dev/null || { cir_fail "$tool is not installed."; return 1; }
    done
    [ -n "${GITHUB_REPOSITORY:-}" ] || { cir_fail "GITHUB_REPOSITORY is not set."; return 1; }
    CIR_REPO="$GITHUB_REPOSITORY"
    CIR_BRANCH="${CI_ISSUES_READY_BRANCH:-main}"
    CIR_WORKFLOW="${CI_ISSUES_READY_WORKFLOW:-ci.yml}"
    CIR_RUN_ID="${GITHUB_RUN_ID:-}"
    CIR_RUN_URL=""
    [ -n "$CIR_RUN_ID" ] && CIR_RUN_URL="${GITHUB_SERVER_URL:-https://github.com}/$CIR_REPO/actions/runs/$CIR_RUN_ID"

    if [ -n "${CI_ISSUES_READY_NEEDS:-}" ]; then
        cir_check_needs "$CI_ISSUES_READY_NEEDS" || return 1
    fi

    if [ -n "$range" ]; then
        case "$range" in
            *..*) ;;
            *) cir_fail "--range takes BASE..HEAD, not '$range'."; return 1 ;;
        esac
        base="$(git rev-parse --verify --quiet "${range%%..*}^{commit}")" \
            || { cir_fail "--range: '${range%%..*}' is not a commit."; return 1; }
        head="$(git rev-parse --verify --quiet "${range##*..}^{commit}")" \
            || { cir_fail "--range: '${range##*..}' is not a commit."; return 1; }
        cir_log "Range: as given, $range"
    else
        [ -n "${GITHUB_SHA:-}" ] || { cir_fail "GITHUB_SHA is not set, and no --range was given."; return 1; }
        head="$(git rev-parse --verify --quiet "$GITHUB_SHA^{commit}")" \
            || { cir_fail "'$GITHUB_SHA' is not a commit of this clone."; return 1; }
        base="$(cir_range_base "$head")" || return 1
    fi
    label="${base:+${base:0:10}..}${head:0:10}"

    CIR_WORK="$(mktemp -d "${TMPDIR:-/tmp}/ci-issues-ready.XXXXXX")" || return 1
    : > "$CIR_WORK/results"

    commits="$(cir_commits "$base" "$head")" \
        || { cir_fail "could not list the commits of $label"; rm -rf "$CIR_WORK"; return 1; }
    issues="$(printf '%s\n' "$commits" | cir_parse_subjects | cir_group)"
    cir_log "Commits covered: $(printf '%s' "$commits" | grep -c .), issues named: $(printf '%s' "$issues" | grep -c .)"

    # One issue failing does not stop the others: the job fails at the end.
    while IFS=$'\t' read -r n shas; do
        [ -n "$n" ] || continue
        cir_issue "$n" "$shas" || { failures=$((failures + 1)); cir_record failed "#$n"; }
    done <<< "$issues"

    cir_summary "$label" "$(printf '%s' "$commits" | grep -c .)"
    rm -rf "$CIR_WORK"
    if [ "$failures" -gt 0 ]; then
        cir_fail "$failures issue(s) could not be processed."
        return 1
    fi
}

if [ -z "${CI_ISSUES_READY_LIB_ONLY:-}" ]; then
    cir_main "$@"
    exit $?
fi
