#!/usr/bin/env bash
#
# Nightly security fixes: the open findings to propose fixes for (#2192), the checks and
# writes of the publishing job (#2195), closing the loop on the merged fix PRs (#2196), and the
# credential-free check of a fix branch on its own CI run (#2200).
#
# The deterministic half of the security-fix process (docs/grilling/2026-12-security-autofix,
# decision 8): it reads the open findings of a project from Yontrack, applies the configuration,
# and writes them as JSON. It holds no judgement - querying and filtering only. The agent
# (.claude/skills/security-fix/) groups what it writes into fix units. It is also the seam a
# future Yontrack feature replaces, so every setting below maps to a setting of that feature.
# scripts/security-fix-test.sh exercises it against a stubbed GraphQL client.
#
# Usage: scripts/security-fix.sh findings
#        scripts/security-fix.sh open-prs
#        scripts/security-fix.sh fetch-heads OPEN_PRS_FILE
#        scripts/security-fix.sh summary MANIFEST_FILE [FINDINGS_FILE]
#        scripts/security-fix.sh publish-check MANIFEST_FILE FINDINGS_FILE OPEN_PRS_FILE [BUNDLE_FILE]
#        scripts/security-fix.sh publish MANIFEST_FILE FINDINGS_FILE
#        scripts/security-fix.sh close-loop
#        scripts/security-fix.sh verify MESSAGE_FILE LABEL=REPORT...
#
#   findings    Writes the JSON array described below to stdout. Logs go to stderr. Exits
#               non-zero, writing nothing to stdout, on a configuration error, an unknown project,
#               or any Yontrack error: a failed read must never look like "no finding".
#   open-prs    Writes the open pull requests the agent has to know about (#2194): those whose
#               head is a `security/*` branch of this repository, and Dependabot's. The JSON is
#               `gh pr list --json number,headRefName,author,title`, the input
#               `SECURITY_FIX_OPEN_PRS` of .claude/skills/security-fix/SKILL.md. Reads with
#               `gh` and whatever token it is given - the workflow gives it the read-only
#               GITHUB_TOKEN. Repository: GITHUB_REPOSITORY. Fails, writing nothing, when `gh`
#               fails: a failed read must never look like "no open PR".
#   fetch-heads Fetches the head of every PR of OPEN_PRS_FILE as refs/remotes/origin/<head>,
#               which is where the skill reads it. A head that is no longer there (deleted between
#               the listing and the fetch) is reported and skipped; the skill then judges that PR
#               by its title. A head name with characters outside [A-Za-z0-9._/-] is refused.
#   summary     Checks that MANIFEST_FILE is a manifest the publishing job can read - JSON,
#               `version` 1, every array of .claude/skills/security-fix/MANIFEST.md present - and
#               writes its counts as Markdown, for the step summary. Given FINDINGS_FILE, it also
#               checks that every finding id of it appears exactly once in the manifest, and no
#               other id: the check of the skill's step 7, which the agent runs through this
#               command because its session cannot run `jq --slurpfile` nor expand variables.
#               Fails on anything else, naming the ids at fault. What the manifest *says* beyond
#               that is checked by the publishing job.
#   publish-check The gate of the publishing job (#2195), run before any write credential exists.
#               Trusts nothing of the manifest: FINDINGS_FILE and OPEN_PRS_FILE are the inputs the
#               agent was given, saved before it ran. Refuses, naming every problem: a ref not
#               matching SFX_REF_PATTERN, or not the normalisation of its ecosystem, package and
#               target; a unit commit that is not exactly one commit on `base`, or that touches
#               `.github/`, `.claude/`, `.trivyignore.yaml`, `.gitmodules`, a symbolic link or a
#               submodule; a `base` that is not the checked-out commit; more new units than
#               SECURITY_FIX_MAX_NEW_UNITS, or more open security/* PRs plus new units than
#               SECURITY_FIX_MAX_OPEN_PRS; a finding id unknown, duplicated or missing; a refresh
#               or obsolete PR that is not the open PR of its branch; agent-written text over its
#               length (4000 for a `body`, 500 for a `proposedStatement`), or holding HTML, an
#               @mention, an issue-closing keyword or a control character. On success, imports
#               each unit branch of BUNDLE_FILE as refs/security-fix/units/<branch>.
#   publish     Run after publish-check, in the same checkout, with GH_TOKEN the App token. Per
#               unit: finds (by a marker in its body) or opens its issue (`security`,
#               `status:wip`, `initiative: security-autofix`, no milestone); rewrites the unit's
#               commit as `#N Bump <package> to <target> (<CVEs>)` or `#N Fix <rule> in <path>`
#               with one `Security-Fix-Finding: <KIND> <externalId>` trailer per targeted finding
#               (what `verify` reads) and the Co-Authored-By trailer of SECURITY_FIX_MODEL; pushes
#               the branch -
#               new: only if it does not exist; refresh: forced over the head of the App's own
#               open PR only; and opens or updates its PR. Comments on each obsolete PR once per
#               reason, never closes it. Finds or opens one issue (`security`) per issue-only
#               finding, never a PR. Writes the step summary to stdout. Every title, subject and
#               header is rendered from structured fields; the agent's `body` and
#               `proposedStatement` only go into a PR or issue body, under "Agent notes
#               (untrusted)", through files. Fails at the end when anything failed.
#               Needs GITHUB_REPOSITORY, SECURITY_FIX_APP_SLUG, SECURITY_FIX_GIT_NAME and
#               SECURITY_FIX_GIT_EMAIL; reads SECURITY_FIX_MODEL, GITHUB_SERVER_URL, GITHUB_RUN_ID,
#               SECURITY_FIX_CI_WORKFLOW (default ci.yml: the PR body links the runs of this
#               workflow on the fix branch, whose summary verifies the fix - #2200),
#               SECURITY_FIX_PR_BASE (default main) and SECURITY_FIX_PUSH_URL (default the
#               repository on GitHub; authentication is the caller's, through git configuration).
#   close-loop  Closes the loop on the merged fix PRs (#2196, decision 18), with GH_TOKEN the App
#               token, before `publish`. Looks at every open `security` issue still `status:wip`
#               that the App opened with a unit marker - no state is kept between runs, so a run
#               picks up whatever an earlier one left, and an issue leaves the list once ready.
#               For the App's PR of the unit's branch into SECURITY_FIX_PR_BASE (default main):
#               * merged, the CI run (SECURITY_FIX_CI_WORKFLOW, default ci.yml) on the base for
#                 the merge commit's own SHA `success` - a later run containing it does not count;
#                 not run, cancelled or not finished: left for the next night - and none of the
#                 findings listed in the issue `OPEN` in Yontrack (read with YONTRACK_READ_TOKEN;
#                 a finding it cannot read is never taken as fixed): `status:wip` -> `status:ready`
#                 in one edit, then closed as completed when the issue has a milestone ("Merged
#                 into `main`, ships with <milestone>."), else left open with a comment that a
#                 milestone is needed. Never sets a milestone;
#               * merged, CI red: left unchanged;
#               * merged, findings still OPEN: one comment per set of open findings, stays wip;
#               * closed without merge: one comment, left for a human;
#               * open, or none: nothing yet.
#               The CI runs are read with SECURITY_FIX_ACTIONS_TOKEN (the job's GITHUB_TOKEN with
#               `actions: read`: the App has no `actions` permission). Comments go through files.
#               Writes the step summary to stdout; fails at the end when anything failed. Needs
#               GITHUB_REPOSITORY, SECURITY_FIX_APP_SLUG and SECURITY_FIX_ACTIONS_TOKEN.
#   verify      The check of a fix branch on its own CI run (#2200), which runs without any
#               credential: no Yontrack, no token. MESSAGE_FILE is the message of the branch's
#               head commit, whose `Security-Fix-Finding` trailers `publish` wrote - the targets
#               travel with the commit, so the run needs neither the PR (which may not exist yet
#               when it starts) nor a token to read it. Each REPORT is the Trivy JSON report of
#               one image this run built, or of its lockfiles (#2214), LABEL its name (`backend`,
#               `ui`, `dependencies`). Writes the *Targeted findings* section of the step summary
#               to stdout: per target, an IMAGE or DEPENDENCIES finding is **still present** (in
#               a report, with where - any report: a finding both scans see is one finding),
#               `unknown` (in no readable report, and a report is missing), accepted by
#               `.trivyignore.yaml`, or `gone`; any other kind is left to CodeQL, which analyses
#               the branch. Then the fixable counts per scan. Exits 1 when a report is missing or unreadable - a scan
#               that did not happen is never a clean image - 2 when a targeted finding is still
#               present, 0 otherwise, including a commit that names no target.
#
# Environment:
#   YONTRACK_URL               the instance the findings are read from
#   YONTRACK_READ_TOKEN        a read-only token, sent as `X-Ontrack-Token` (decision 19). The CI's
#                              YONTRACK_TOKEN is never used. Required: an anonymous read would see
#                              no finding at all and succeed.
#   SECURITY_FIX_PROJECT       the Yontrack project (required)
#   SECURITY_FIX_BRANCHES      comma-separated branch names; a finding is kept only when it is
#                              exposed on one of them (default: main)
#   SECURITY_FIX_SEVERITIES    comma-separated severities, matched against the maximum severity of
#                              the finding (default: CRITICAL,HIGH)
#   SECURITY_FIX_PR_KINDS      comma-separated finding kinds which get a fix PR
#                              (default: IMAGE,CODE,DEPENDENCIES)
#   SECURITY_FIX_ISSUE_KINDS   comma-separated finding kinds which only get a GitHub issue
#                              (default: SECRETS,DAST)
#
#   An unset or empty variable takes its default. Severities and kinds are checked against the
#   values Yontrack knows (CRITICAL HIGH MEDIUM LOW UNKNOWN; IMAGE CODE SECRETS DAST DEPENDENCIES
#   OTHER), and a kind in both lists is an error. A kind in neither list is left out.
#
# Selection:
#   * `Project.findings(filter: {state: OPEN, severity: S})` for each configured severity, every
#     page of it.
#   * An exposure counts only when it is on a configured branch and its state is EXPOSED: one
#     resolved or accepted on that branch leaves nothing to fix there. A finding with no such
#     exposure is left out.
#   * Ordered by severity (CRITICAL first), then by `firstSeen` (oldest first), then by id.
#
# Output - a JSON array, one object per finding, with these fields and no others:
#
#   [
#     {
#       "id": 123,                          // Yontrack ID of the finding (Finding.id)
#       "externalId": "CVE-2026-1234",      // ID given by the scanner: a CVE, a rule ID...
#       "kind": "IMAGE",                    // IMAGE | CODE | SECRETS | DAST | DEPENDENCIES | OTHER
#       "scanner": "trivy",                 // name of the scanner
#       "severity": "CRITICAL",             // maximum severity across the observations
#       "location": "pkg:maven/g/a",        // where the finding is, without a version; a purl for
#                                           // a dependency. May be empty.
#       "installedVersion": "1.0.0",        // from the latest observation on a configured branch,
#       "fixedVersion": "1.0.2",            // else the latest overall; null when unknown or empty. A null
#                                           // fixedVersion means no fix is known.
#       "firstSeen": "2026-11-01T10:00:00", // time of the first observation
#       "url": "https://...",               // link to more information; null unless http(s)
#       "route": "pr",                      // "pr" (SECURITY_FIX_PR_KINDS) or
#                                           // "issue" (SECURITY_FIX_ISSUE_KINDS)
#       "exposures": [                      // the EXPOSED exposures on the configured branches
#         {"branch": "main", "stamp": "SECURITY.IMAGE.BACKEND", "since": "2026-11-01T10:00:00"}
#       ]
#     }
#   ]
#
# No free text, ever (decision 19): no title, no description, no evidence, no acceptance
# statement. Scanner output is untrusted input to an agent, so the query does not even ask for
# them, and a URL that is not a plain http(s) link is dropped.
#
# Requires curl and jq on the PATH (and gh and git for open-prs and fetch-heads). ubuntu-latest
# carries all of them.

set -uo pipefail

SFX_SEVERITIES_KNOWN="CRITICAL HIGH MEDIUM LOW UNKNOWN"
SFX_KINDS_KNOWN="IMAGE CODE SECRETS DAST DEPENDENCIES OTHER"
# Findings per page, and the most pages read per severity before giving up: a guard against an
# answer whose next page never ends, far above any real count.
SFX_PAGE_SIZE=100
SFX_MAX_PAGES=100
# The trailer naming each finding a unit's commit targets, `<KIND> <externalId>`: written by
# `publish`, read by `verify` on the CI run of the fix branch (#2200).
SFX_TRAILER="Security-Fix-Finding"

sfx_fail() { echo "ERROR: $*" >&2; return 1; }

# ---------------------------------------------------------------------------------------------
# Yontrack
# ---------------------------------------------------------------------------------------------

# Runs a GraphQL query against Yontrack and echoes the response body.
#
# Same shape as `srs_graphql` in scripts/security-rescan.sh: it fails when the transport fails,
# when the status is not 2xx, or when the payload carries GraphQL errors - a 200 with an `errors`
# array is how an expired token looks. It authenticates with YONTRACK_READ_TOKEN only.
#
# Usage: sfx_graphql QUERY [VARIABLES_JSON]
#
# The one indirection the tests replace.
sfx_graphql() {
    local query="$1" variables="${2:-}" payload response body status errors
    [ -n "$variables" ] || variables='{}'
    [ -n "${YONTRACK_URL:-}" ] || { sfx_fail "YONTRACK_URL is not set."; return 1; }
    [ -n "${YONTRACK_READ_TOKEN:-}" ] || { sfx_fail "YONTRACK_READ_TOKEN is not set."; return 1; }
    payload="$(jq -nc --arg q "$query" --argjson v "$variables" '{query: $q, variables: $v}')" || return 1

    response="$(curl -sS --max-time 60 -w '\n%{http_code}' \
        -X POST "${YONTRACK_URL%/}/graphql" \
        -H 'Content-Type: application/json' \
        -H "X-Ontrack-Token: ${YONTRACK_READ_TOKEN}" \
        -d "$payload" 2>&1)" || {
        sfx_fail "Could not reach ${YONTRACK_URL%/}/graphql: $response"
        return 1
    }

    status="${response##*$'\n'}"
    body="${response%$'\n'*}"

    case "$status" in
        2*) ;;
        *) sfx_fail "Yontrack answered HTTP $status: $body"; return 1 ;;
    esac

    errors="$(printf '%s' "$body" | jq -r '(.errors // []) | map(.message) | join("; ")' 2>/dev/null)" || {
        sfx_fail "Yontrack answered with something that is not JSON: $body"
        return 1
    }
    [ -n "$errors" ] && { sfx_fail "Yontrack answered with errors: $errors"; return 1; }

    printf '%s\n' "$body"
}

# ---------------------------------------------------------------------------------------------
# Configuration
# ---------------------------------------------------------------------------------------------

# Splits a comma-separated list into a JSON array of trimmed, non-empty strings.
sfx_list() {
    jq -nc --arg v "$1" '$v | split(",") | map(gsub("^\\s+|\\s+$"; "")) | map(select(. != "")) | unique'
}

# Checks that every item of the JSON array LIST is one of the space-separated KNOWN values.
# Usage: sfx_check_values WHAT LIST KNOWN
sfx_check_values() {
    local what="$1" list="$2" known="$3" unknown
    unknown="$(jq -nr --argjson list "$list" --arg known "$known" \
        '$list - ($known | split(" ")) | join(", ")')"
    [ -z "$unknown" ] || { sfx_fail "$what: unknown value(s) $unknown - expected among $known"; return 1; }
}

# ---------------------------------------------------------------------------------------------
# Findings
# ---------------------------------------------------------------------------------------------

# Only structured fields are asked for: no title, no description (decision 19). The observations
# carry their branch, so that the versions can be read from one on a configured branch.
# shellcheck disable=SC2016  # deliberate: the $ are GraphQL variables, not shell ones
SFX_QUERY='query SecurityFixFindings($project: String!, $filter: FindingFilter, $offset: Int, $size: Int) {
    projects(name: $project) {
        findings(filter: $filter, offset: $offset, size: $size) {
            pageInfo {
                nextPage {
                    offset
                    size
                }
            }
            pageItems {
                id
                externalId
                kind
                scanner
                maxSeverity
                location
                firstSeen
                url
                exposures {
                    state
                    since
                    branch {
                        name
                    }
                    validationStamp {
                        name
                    }
                }
                observations(size: 20) {
                    pageItems {
                        installedVersion
                        fixedVersion
                        validationRun {
                            validationStamp {
                                branch {
                                    name
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}'

# Every open finding of PROJECT with the maximum SEVERITY, every page, as one JSON array.
# Usage: sfx_fetch PROJECT SEVERITY
sfx_fetch() {
    local project="$1" severity="$2" offset=0 pages=0 all='[]' answer findings next
    while :; do
        pages=$((pages + 1))
        [ "$pages" -le "$SFX_MAX_PAGES" ] \
            || { sfx_fail "More than $SFX_MAX_PAGES pages of $severity findings: giving up"; return 1; }
        answer="$(sfx_graphql "$SFX_QUERY" "$(jq -nc --arg project "$project" --arg severity "$severity" \
            --argjson offset "$offset" --argjson size "$SFX_PAGE_SIZE" '{
            project: $project,
            filter: {state: "OPEN", severity: $severity},
            offset: $offset,
            size: $size
        }')")" || return 1
        printf '%s' "$answer" | jq -e '.data.projects | type == "array" and length > 0' > /dev/null 2>&1 \
            || { sfx_fail "No project $project in Yontrack, or it cannot be seen with this token"; return 1; }
        findings="$(printf '%s' "$answer" | jq -e -c '.data.projects[0].findings | select(type == "object")' 2>/dev/null)" \
            || { sfx_fail "Could not read the findings of $project out of the answer"; return 1; }
        all="$(jq -nc --argjson all "$all" --argjson page "$findings" '$all + ($page.pageItems // [])')" || return 1
        next="$(printf '%s' "$findings" | jq -r '.pageInfo.nextPage.offset // empty')"
        [ -n "$next" ] || break
        offset="$next"
    done
    printf '%s\n' "$all"
}

# The pure half of `findings`: turns the raw findings read from stdin into the output array.
# Usage: sfx_select BRANCHES_JSON PR_KINDS_JSON ISSUE_KINDS_JSON
sfx_select() {
    jq -c --argjson branches "$1" --argjson pr "$2" --argjson issue "$3" '
        def rank: {"CRITICAL": 0, "HIGH": 1, "MEDIUM": 2, "LOW": 3, "UNKNOWN": 4}[.] // 5;
        def link: if type == "string" and test("^https?://[^\\s]+$") then . else null end;
        def blank: if . == "" then null else . end;
        def route: if (.kind as $k | $pr | index($k)) then "pr"
                   elif (.kind as $k | $issue | index($k)) then "issue"
                   else null end;
        unique_by(.id)
        | map(
            . as $f
            | ($f | route) as $route
            | [($f.exposures // [])[]
                | select(.state == "EXPOSED" and (.branch.name as $b | $branches | index($b)))
                | {branch: .branch.name, stamp: .validationStamp.name, since: .since}
              ] as $exposures
            | ($f.observations.pageItems // []) as $observations
            | ([$observations[] | select(.validationRun.validationStamp.branch.name as $b | $branches | index($b))][0]
               // $observations[0] // {}) as $observation
            | select($route != null and ($exposures | length) > 0)
            | {
                id: $f.id,
                externalId: $f.externalId,
                kind: $f.kind,
                scanner: $f.scanner,
                severity: $f.maxSeverity,
                location: $f.location,
                installedVersion: ($observation.installedVersion // null | blank),
                fixedVersion: ($observation.fixedVersion // null | blank),
                firstSeen: $f.firstSeen,
                url: ($f.url | link),
                route: $route,
                exposures: $exposures
              }
          )
        | sort_by((.severity | rank), .firstSeen, .id)
    '
}

sfx_findings() {
    local project="${SECURITY_FIX_PROJECT:-}" branches severities pr issue both severity raw all='[]' selected
    [ -n "$project" ] || { sfx_fail "SECURITY_FIX_PROJECT is not set."; return 1; }
    branches="$(sfx_list "${SECURITY_FIX_BRANCHES:-main}")" || return 1
    severities="$(sfx_list "${SECURITY_FIX_SEVERITIES:-CRITICAL,HIGH}")" || return 1
    pr="$(sfx_list "${SECURITY_FIX_PR_KINDS:-IMAGE,CODE,DEPENDENCIES}")" || return 1
    issue="$(sfx_list "${SECURITY_FIX_ISSUE_KINDS:-SECRETS,DAST}")" || return 1

    [ "$(jq -n --argjson b "$branches" '$b | length')" -gt 0 ] \
        || { sfx_fail "SECURITY_FIX_BRANCHES names no branch."; return 1; }
    [ "$(jq -n --argjson s "$severities" '$s | length')" -gt 0 ] \
        || { sfx_fail "SECURITY_FIX_SEVERITIES names no severity."; return 1; }
    sfx_check_values SECURITY_FIX_SEVERITIES "$severities" "$SFX_SEVERITIES_KNOWN" || return 1
    sfx_check_values SECURITY_FIX_PR_KINDS "$pr" "$SFX_KINDS_KNOWN" || return 1
    sfx_check_values SECURITY_FIX_ISSUE_KINDS "$issue" "$SFX_KINDS_KNOWN" || return 1
    both="$(jq -nr --argjson pr "$pr" --argjson issue "$issue" '$pr - ($pr - $issue) | join(", ")')"
    [ -z "$both" ] \
        || { sfx_fail "Kind(s) $both both in SECURITY_FIX_PR_KINDS and SECURITY_FIX_ISSUE_KINDS"; return 1; }

    for severity in $(jq -nr --argjson s "$severities" '$s[]'); do
        raw="$(sfx_fetch "$project" "$severity")" || return 1
        all="$(jq -nc --argjson all "$all" --argjson raw "$raw" '$all + $raw')" || return 1
    done

    selected="$(printf '%s' "$all" | sfx_select "$branches" "$pr" "$issue")" \
        || { sfx_fail "Could not select the findings"; return 1; }
    echo "$(printf '%s' "$selected" | jq 'length') open finding(s) of $project to propose fixes for" >&2
    printf '%s\n' "$selected"
}

# ---------------------------------------------------------------------------------------------
# Open pull requests
# ---------------------------------------------------------------------------------------------

# The pure half of `open-prs`: keeps the PRs of the agent's input from the `gh pr list` JSON read
# from stdin, with the four fields of the skill's contract and no others. A `security/*` head
# counts only from this repository: a fork's branch of that name is not one of ours.
sfx_select_prs() {
    jq -c '
        map(select(
            ((.headRefName | startswith("security/")) and (.isCrossRepository | not))
            or (.author.login == "app/dependabot")
        ))
        | map({number, headRefName, author, title})
        | sort_by(.number)
    '
}

sfx_open_prs() {
    local repo="${GITHUB_REPOSITORY:-}" raw selected
    [ -n "$repo" ] || { sfx_fail "GITHUB_REPOSITORY is not set."; return 1; }
    raw="$(gh pr list --repo "$repo" --state open --limit 1000 \
        --json number,headRefName,author,title,isCrossRepository)" \
        || { sfx_fail "Could not list the open pull requests of $repo"; return 1; }
    selected="$(printf '%s' "$raw" | sfx_select_prs)" \
        || { sfx_fail "Could not read the open pull requests of $repo"; return 1; }
    echo "$(printf '%s' "$selected" | jq 'length') open security/* or Dependabot pull request(s) in $repo" >&2
    printf '%s\n' "$selected"
}

# Usage: sfx_fetch_heads OPEN_PRS_FILE
sfx_fetch_heads() {
    local file="${1:-}" heads head fetched=0 missing=0
    [ -n "$file" ] && [ -f "$file" ] || { sfx_fail "fetch-heads: no such file: ${file:-<none>}"; return 1; }
    heads="$(jq -r '.[].headRefName' "$file")" || { sfx_fail "fetch-heads: $file is not a PR list"; return 1; }
    while IFS= read -r head; do
        [ -n "$head" ] || continue
        if ! printf '%s' "$head" | grep -Eq '^[A-Za-z0-9._/-]+$' || [[ "$head" == *..* ]] || [[ "$head" == -* ]]; then
            sfx_fail "fetch-heads: refusing the head name $head"
            return 1
        fi
        if git fetch --no-tags --quiet origin "+refs/heads/$head:refs/remotes/origin/$head"; then
            fetched=$((fetched + 1))
        else
            echo "WARNING: could not fetch $head - left to be judged by its title" >&2
            missing=$((missing + 1))
        fi
    done <<< "$heads"
    echo "Fetched $fetched PR head(s), $missing missing" >&2
}

# ---------------------------------------------------------------------------------------------
# Manifest
# ---------------------------------------------------------------------------------------------

# Usage: sfx_summary MANIFEST_FILE [FINDINGS_FILE]
sfx_summary() {
    local file="${1:-}" findings="${2:-}" coverage
    [ -n "$file" ] && [ -f "$file" ] || { sfx_fail "summary: no manifest at ${file:-<none>}"; return 1; }
    jq -e '
        type == "object" and .version == 1 and (.base | type == "string")
        and all(.units, .unchanged, .skipped, .waiting, .obsoletePrs, .issues; type == "array")
    ' "$file" > /dev/null 2>&1 \
        || { sfx_fail "summary: $file is not a version 1 manifest with all its arrays"; return 1; }
    if [ -n "$findings" ]; then
        [ -f "$findings" ] || { sfx_fail "summary: no findings at $findings"; return 1; }
        coverage="$(jq -r --slurpfile f "$findings" '
            ([.units[], .unchanged[], .skipped[], .waiting[] | .findingIds[]] + [.issues[].findingId]) as $ids
            | [$f[0][].id] as $all
            | [($all - $ids)[] | "missing \(.)"]
              + [($ids - $all)[] | "unknown \(.)"]
              + [$ids | group_by(.)[] | select(length > 1) | "duplicated \(.[0])"]
            | join(", ")
        ' "$file" 2>/dev/null)" \
            || { sfx_fail "summary: could not compare $file with $findings"; return 1; }
        [ -z "$coverage" ] \
            || { sfx_fail "summary: every finding id must appear exactly once: $coverage"; return 1; }
    fi
    jq -r '
        def n(a): a | length;
        "| Fix units | Count |",
        "|---|---|",
        "| New | \(n([.units[] | select(.status == "new")])) |",
        "| Refreshed | \(n([.units[] | select(.status == "refresh")])) |",
        "| Unchanged | \(n(.unchanged)) |",
        "| Skipped (Dependabot) | \(n(.skipped)) |",
        "| Waiting | \(n(.waiting)) |",
        "| Obsolete PRs | \(n(.obsoletePrs)) |",
        "| Issues | \(n(.issues)) |",
        "",
        "Base: `\(.base)`."
    ' "$file"
}

# ---------------------------------------------------------------------------------------------
# Publishing (#2195)
# ---------------------------------------------------------------------------------------------

# The only refs the publishing job ever pushes. Anything else - `main` first of all - is refused:
# the App's `contents: write` cannot be scoped to branches, so this check is what keeps it off them.
SFX_REF_PATTERN='^security/(gradle|npm|image|code)-[a-z0-9][a-z0-9.-]*[a-z0-9]$'
# Where publish-check imports the unit branches of the bundle, out of refs/heads.
SFX_UNIT_NS='refs/security-fix/units'

# jq definitions shared by the check and the rendering.
# shellcheck disable=SC2016  # deliberate: the $ are jq variables, not shell ones
SFX_JQ_DEFS='
def norm: ascii_downcase | gsub("[^a-z0-9.]"; "-") | gsub("-+"; "-") | gsub("^[-.]+|[-.]+$"; "");
def normpkg: norm | .[0:60] | gsub("[-.]+$"; "");
def rank: {"CRITICAL": 0, "HIGH": 1, "MEDIUM": 2, "LOW": 3, "UNKNOWN": 4}[.] // 5;
def isapp($slug): (.author.login // "") as $l | $l == "app/\($slug)" or $l == $slug or $l == "\($slug)[bot]";
# A scanner-given value, rendered literally: in a code span, without what could end it or a cell.
def lit: if . == null or . == "" then "-" else tostring | gsub("[`|<>\r\n]"; "") | .[0:120] | "`\(.)`" end;
# A scanner-given id in a title or a commit subject: plain characters only, or nothing.
def plainid: if type == "string" and test("^[A-Za-z0-9._:/-]{1,64}$") then . else empty end;
def link: if type == "string" and test("^https?://[^\\s()<>`]+$") then . else null end;
# The problems of an agent-written text: MANIFEST.md, "Agent-written text".
def textproblems($what; $max):
  if . == null then empty
  elif type != "string" then "\($what) is not a string"
  else
    (gsub("\\\\`"; "") | gsub("```[\\s\\S]*?```"; "") | gsub("`[^`\n]*`"; "")) as $plain
    | (if length > $max then "\($what) is longer than \($max) characters" else empty end),
      (if gsub("[\n\r\t]"; "") | test("[[:cntrl:]]") then "\($what) holds a control character" else empty end),
      (if $plain | test("<[A-Za-z!/?]") then "\($what) holds HTML" else empty end),
      (if $plain | test("(^|[^A-Za-z0-9_])@[A-Za-z0-9]") then "\($what) holds an @mention" else empty end),
      (if test("\\b(close[sd]?|fix(e[sd])?|resolve[sd]?)\\b\\s*:?\\s*([A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+#[0-9]+|#[0-9]+|https?://github\\.com/\\S+/(issues|pull)/[0-9]+)"; "i")
       then "\($what) holds an issue-closing keyword" else empty end)
  end;
'

# The rules of MANIFEST.md, "Rules the publishing job checks", plus those on agent-written text.
# Reads the manifest; writes one line per problem, nothing when it passes.
# shellcheck disable=SC2016  # deliberate: the $ are jq variables, not shell ones
SFX_JQ_CHECK='
($f[0] | map({key: (.id | tostring), value: .}) | from_entries) as $F
| ($p[0] | map(select((.headRefName // "") | startswith("security/")))) as $sprs
| def refok: type == "string" and test($re);
  def shown: tojson | .[0:100];
  def prof($branch): . as $n | ($n | type == "number") and ($sprs | any(.number == $n and .headRefName == $branch));
  def idsok($w):
    if (type == "array" and length > 0 and all(.[]; type == "number")) | not then "\($w): findingIds must be a non-empty array of ids"
    else (.[] | select($F[tostring] == null) | "\($w): unknown finding id \(.)") end;
  def finding: $F[tostring];
. as $m
| [ (if .version == 1 then empty else "the manifest is not version 1" end),
    (if (.base | type == "string" and test("^[0-9a-f]{40}$")) then empty else "base is not a commit SHA" end),
    ("units", "unchanged", "skipped", "waiting", "obsoletePrs", "issues"
     | select(($m[.] | type) != "array") | "\(.) is not an array") ] as $shape
| if ($shape | length) > 0 then $shape[] else
    ( .units | to_entries[] | .key as $i | .value as $u | "units[\($i)]" as $w
      | ($u.findingIds | if type == "array" then . else [] end) as $ids
      | (if ($u.branch | refok) then empty else "\($w): refusing the ref \($u.branch | shown)" end),
        (if (["gradle", "npm", "image", "code"] | index([$u.ecosystem])) then empty
         else "\($w): unknown ecosystem \($u.ecosystem | shown)" end),
        ($u.findingIds | idsok($w)),
        ($ids[] | select(finding != null and finding.route != "pr") | "\($w): finding \(.) is not one for a PR"),
        (if ($u.package | type == "string" and test("^[A-Za-z0-9@/._+-]{1,100}$")) then empty
         else "\($w): package \($u.package | shown) is not a package name" end),
        (if ($u.commit | type == "string" and test("^[0-9a-f]{40}$")) then empty else "\($w): commit is not a commit SHA" end),
        (if $u.ecosystem == "code" then
            ($ids[0] | finding) as $c
            | (if ($ids | length) == 1 then empty else "\($w): a code unit closes exactly one finding" end),
              (if $c == null then empty else
                (if $c.kind == "CODE" then empty else "\($w): a code unit for a finding of kind \($c.kind | shown)" end),
                (if $u.package == $c.externalId then empty else "\($w): package is not the rule of finding \($ids[0])" end),
                (if $u.path == $c.location then empty else "\($w): path is not the location of finding \($ids[0])" end)
              end),
              (if ($u.path | type == "string" and test("^[A-Za-z0-9@/._+-]{1,200}$") and (test("\\.\\.") | not)) then empty
               else "\($w): path \($u.path | shown) is not a plain path" end),
              (if $u.fromVersion == null and $u.targetVersion == null then empty
               else "\($w): a code unit has no versions" end),
              (if ($ids[0] | type) == "number" and $u.branch == "security/code-\($u.package | tostring | normpkg)-f\($ids[0])"
               then empty else "\($w): the branch is not the one of its rule and finding" end)
         else
              ($ids[] | finding | select(. != null and .kind == "CODE") | "\($w): a \($u.ecosystem) unit for a CODE finding"),
              (if ($u.targetVersion | type == "string" and test("^[A-Za-z0-9._+-]{1,64}$")) then empty
               else "\($w): targetVersion \($u.targetVersion | shown) is not a version" end),
              (if $u.fromVersion == null or ($u.fromVersion | type == "string" and test("^[A-Za-z0-9._+-]{1,64}$")) then empty
               else "\($w): fromVersion \($u.fromVersion | shown) is not a version" end),
              (if $u.path == null then empty else "\($w): only a code unit has a path" end),
              (if $u.branch == "security/\($u.ecosystem)-\($u.package | tostring | normpkg)-\($u.targetVersion | tostring | norm)"
               then empty else "\($w): the branch is not the one of its ecosystem, package and target" end)
         end),
        (if $u.status == "new" then
            (if $u.prNumber == null then empty else "\($w): a new unit has no PR" end),
            (if ($p[0] | any(.headRefName == $u.branch)) then "\($w): a new unit whose branch already has an open PR" else empty end)
         elif $u.status == "refresh" then
            (if ($u.prNumber | prof($u.branch)) then empty else "\($w): the PR of a refresh unit is not the open PR of its branch" end)
         else "\($w): unknown status \($u.status | shown)" end),
        ($u.body | textproblems("\($w).body"; 4000)),
        ($u.build.command? | textproblems("\($w).build.command"; 300))
    ),
    ( .unchanged | to_entries[] | .key as $i | .value as $u | "unchanged[\($i)]" as $w
      | (if ($u.branch | refok) then empty else "\($w): refusing the ref \($u.branch | shown)" end),
        (if ($u.prNumber | prof($u.branch)) then empty else "\($w): not the open PR of its branch" end),
        ($u.findingIds | idsok($w)) ),
    ( .skipped | to_entries[] | .key as $i | .value as $u | "skipped[\($i)]" as $w
      | (if ($u.branch | refok) then empty else "\($w): refusing the ref \($u.branch | shown)" end),
        (if ($u.dependabotPr | type) == "number" then empty else "\($w): dependabotPr is not a PR number" end),
        ($u.findingIds | idsok($w)) ),
    ( .waiting | to_entries[] | .key as $i | .value as $u | "waiting[\($i)]" as $w
      | (if ($u.branch | refok) then empty else "\($w): refusing the ref \($u.branch | shown)" end),
        ($u.findingIds | idsok($w)) ),
    ( .obsoletePrs | to_entries[] | .key as $i | .value as $u | "obsoletePrs[\($i)]" as $w
      | (if ($u.branch | refok) then empty else "\($w): refusing the ref \($u.branch | shown)" end),
        (if ($u.prNumber | prof($u.branch)) then empty else "\($w): not the open PR of its branch" end),
        (if (["resolved", "superseded", "dependabot"] | index([$u.reason])) then empty
         else "\($w): unknown reason \($u.reason | shown)" end),
        (if $u.supersededBy == null or ($u.supersededBy | refok) then empty
         else "\($w): refusing the ref \($u.supersededBy | shown)" end) ),
    ( .issues | to_entries[] | .key as $i | .value as $u | "issues[\($i)]" as $w
      | (if ($u.findingId | type) == "number" and $F[$u.findingId | tostring] != null then
            (if $F[$u.findingId | tostring].kind == $u.kind then empty else "\($w): kind is not the kind of finding \($u.findingId)" end)
         else "\($w): unknown finding id \($u.findingId | shown)" end),
        (if (["issue-kind", "no-fix", "too-invasive", "base-image", "not-in-repo", "needs-judgement", "build-failure"]
             | index([$u.reason])) then empty else "\($w): unknown reason \($u.reason | shown)" end),
        ($u.body | textproblems("\($w).body"; 4000)),
        ($u.proposedStatement | textproblems("\($w).proposedStatement"; 500)),
        (if $u.proposedExpiresAt == null then empty
         elif ($u.proposedExpiresAt | type == "string" and test("^[0-9]{4}-[0-9]{2}-[0-9]{2}$"))
              and $u.proposedExpiresAt >= $today and $u.proposedExpiresAt <= $limit then empty
         else "\($w): proposedExpiresAt must be a date between \($today) and \($limit)" end),
        (if ($u.proposedStatement == null) == ($u.proposedExpiresAt == null) then empty
         else "\($w): a proposed statement goes with a proposed expiry, and the other way round" end) ),
    ( [.units[].branch] | group_by(.)[] | select(length > 1) | "units: the branch \(.[0] | shown) is there twice" ),
    ( ([.units[], .unchanged[], .skipped[], .waiting[] | .findingIds | arrays | .[]] + [.issues[].findingId]) as $all
      | ([$all[] | select(type == "number")] | group_by(.)[] | select(length > 1) | "finding \(.[0]) appears more than once"),
        ([$F | keys[] | tonumber] - $all | .[] | "finding \(.) appears nowhere") ),
    ( [.units[] | select(.status == "new")] | length | . as $new
      | (if $new > $maxNew then "\($new) new unit(s), more than SECURITY_FIX_MAX_NEW_UNITS (\($maxNew))" else empty end),
        (if ($sprs | length) + $new > $maxOpen
         then "\($sprs | length) open security PR(s) and \($new) new unit(s), more than SECURITY_FIX_MAX_OPEN_PRS (\($maxOpen))"
         else empty end) )
  end
'

# The git half of the check: the bundle holds exactly the units' branches, each one commit on the
# base, touching nothing it must not. Imports each branch as SFX_UNIT_NS/<branch>, where the
# publishing reads it. Run in the checkout of the base.
# Usage: sfx_check_units MANIFEST_FILE BUNDLE_FILE
sfx_check_units() {
    local manifest="$1" bundle="$2" base head units heads expected branch commit got parents meta path problems=0 changes
    base="$(jq -r '.base' "$manifest")"
    head="$(git rev-parse --verify --quiet 'HEAD^{commit}')"
    [ "$base" = "$head" ] \
        || { sfx_fail "publish-check: the base $base is not the commit this job checked out (${head:-none})"; return 1; }
    units="$(jq -r '.units[] | "\(.branch) \(.commit)"' "$manifest")"
    if [ -z "$units" ]; then
        if [ -n "$bundle" ] && [ -e "$bundle" ]; then
            sfx_fail "publish-check: a bundle of branches, and no unit in the manifest"
            return 1
        fi
        return 0
    fi
    [ -n "$bundle" ] && [ -f "$bundle" ] || { sfx_fail "publish-check: the manifest has units, and there is no bundle"; return 1; }
    git bundle verify --quiet "$bundle" > /dev/null 2>&1 \
        || { sfx_fail "publish-check: the bundle cannot be read on top of this checkout"; return 1; }
    heads="$(git bundle list-heads "$bundle" | awk '{print $2}' | LC_ALL=C sort)"
    expected="$(jq -r '.units[] | "refs/heads/\(.branch)"' "$manifest" | LC_ALL=C sort)"
    [ "$heads" = "$expected" ] \
        || { sfx_fail "publish-check: the refs of the bundle are not the branches of the units"; return 1; }

    while read -r branch commit; do
        git fetch --quiet --no-tags --no-write-fetch-head "$bundle" "+refs/heads/$branch:$SFX_UNIT_NS/$branch" \
            || { sfx_fail "publish-check: could not import $branch"; return 1; }
        got="$(git rev-parse --verify --quiet "$SFX_UNIT_NS/$branch^{commit}")"
        if [ "$got" != "$commit" ]; then
            echo "ERROR: $branch: its head is ${got:-none}, not the commit $commit of the manifest" >&2
            problems=$((problems + 1))
            continue
        fi
        parents="$(git rev-list --parents -n 1 "$commit")"
        if [ "$parents" != "$commit $base" ]; then
            echo "ERROR: $branch: its commit must have one parent, the base" >&2
            problems=$((problems + 1))
            continue
        fi
        changes=0
        while IFS= read -r -d '' meta && IFS= read -r -d '' path; do
            changes=$((changes + 1))
            case "$path" in
                .github/*|.claude/*|.trivyignore.yaml|*/.trivyignore.yaml|.gitmodules)
                    echo "ERROR: $branch: refusing a change to $(jq -nr --arg p "$path" '$p | tojson | .[0:200]')" >&2
                    problems=$((problems + 1))
                    ;;
            esac
            case "$meta" in
                :120000*|:160000*|:??????\ 120000*|:??????\ 160000*)
                    echo "ERROR: $branch: refusing a symbolic link or a submodule at $(jq -nr --arg p "$path" '$p | tojson | .[0:200]')" >&2
                    problems=$((problems + 1))
                    ;;
            esac
        done < <(git diff-tree -r --no-renames --no-commit-id --raw -z "$base" "$commit")
        if [ "$changes" -eq 0 ]; then
            echo "ERROR: $branch: its commit changes nothing" >&2
            problems=$((problems + 1))
        fi
    done <<< "$units"
    [ "$problems" -eq 0 ] || { sfx_fail "publish-check: $problems problem(s) in the unit branches"; return 1; }
}

# Usage: sfx_publish_check MANIFEST_FILE FINDINGS_FILE OPEN_PRS_FILE [BUNDLE_FILE]
sfx_publish_check() {
    local manifest="${1:-}" findings="${2:-}" prs="${3:-}" bundle="${4:-}" file max_new max_open today limit problems
    for file in "$manifest" "$findings" "$prs"; do
        [ -n "$file" ] && [ -f "$file" ] || { sfx_fail "publish-check: no such file: ${file:-<none>}"; return 1; }
        jq -se 'length == 1' "$file" > /dev/null 2>&1 || { sfx_fail "publish-check: $file is not one JSON document"; return 1; }
    done
    jq -e 'type == "array" and all(.[]; (.id | type) == "number")' "$findings" > /dev/null \
        || { sfx_fail "publish-check: $findings is not a findings array"; return 1; }
    jq -e 'type == "array"' "$prs" > /dev/null || { sfx_fail "publish-check: $prs is not a PR list"; return 1; }
    jq -e 'type == "object"' "$manifest" > /dev/null || { sfx_fail "publish-check: $manifest is not a manifest"; return 1; }
    max_new="${SECURITY_FIX_MAX_NEW_UNITS:-}"
    max_open="${SECURITY_FIX_MAX_OPEN_PRS:-}"
    case "$max_new" in ''|*[!0-9]*) sfx_fail "publish-check: SECURITY_FIX_MAX_NEW_UNITS is not a number"; return 1 ;; esac
    case "$max_open" in ''|*[!0-9]*) sfx_fail "publish-check: SECURITY_FIX_MAX_OPEN_PRS is not a number"; return 1 ;; esac
    today="${SECURITY_FIX_TODAY:-$(date -u +%Y-%m-%d)}"
    limit="$(jq -nr --arg t "$today" '($t + "T00:00:00Z" | fromdateiso8601) + 90 * 86400 | strftime("%Y-%m-%d")')" \
        || { sfx_fail "publish-check: $today is not a date"; return 1; }

    problems="$(jq -r --slurpfile f "$findings" --slurpfile p "$prs" --arg re "$SFX_REF_PATTERN" \
        --argjson maxNew "$max_new" --argjson maxOpen "$max_open" --arg today "$today" --arg limit "$limit" \
        "$SFX_JQ_DEFS $SFX_JQ_CHECK" "$manifest")" \
        || { sfx_fail "publish-check: could not check $manifest"; return 1; }
    if [ -n "$problems" ]; then
        printf '%s\n' "$problems" | sed 's/^/ERROR: /' >&2
        sfx_fail "publish-check: the manifest is refused, nothing is published"
        return 1
    fi
    sfx_check_units "$manifest" "$bundle" \
        || { sfx_fail "publish-check: the manifest is refused, nothing is published"; return 1; }
    echo "publish-check: the manifest passes: $(jq -r '"\(.units | length) unit(s), \(.issues | length) issue(s)"' "$manifest")" >&2
}

# ---------------------------------------------------------------------------------------------
# Rendering - every title, subject and header from structured fields; agent text only in bodies
# ---------------------------------------------------------------------------------------------

# shellcheck disable=SC2016  # deliberate: the $ are jq variables, not shell ones
SFX_JQ_RENDER='
($f[0] | map({key: (.id | tostring), value: .}) | from_entries) as $F
| def fs($ids): [$ids[] | $F[tostring] | select(. != null)];
  def cves($ids): [fs($ids)[] | .externalId | plainid] | unique
    | if length > 5 then (.[0:5] + ["+\(length - 5) more"]) else . end | join(", ");
  def subject($u):
    if $u.ecosystem == "code" then "Fix \($u.package) in \($u.path)"
    else "Bump \($u.package) to \($u.targetVersion)" + (cves($u.findingIds) | if . == "" then "" else " (\(.))" end) end;
  def edit($u):
    if $u.ecosystem == "code" then "fixes \($u.package | lit) in \($u.path | lit)"
    elif $u.fromVersion != null then "bumps \($u.package | lit) from \($u.fromVersion | lit) to \($u.targetVersion | lit)"
    else "bumps \($u.package | lit) to \($u.targetVersion | lit)" end;
  def table($ids):
    "| Finding | Kind | Severity | Location | Installed | Fixed | Exposed on |",
    "|---|---|---|---|---|---|---|",
    (fs($ids) | sort_by((.severity | rank), .firstSeen, .id)[]
     | "| \(.externalId | lit)\(if (.url | link) != null then " ([advisory](\(.url | link)))" else "" end) (Yontrack \(.id))"
       + " | \(.kind | lit) | \(.severity | lit) | \(.location | lit) | \(.installedVersion | lit) | \(.fixedVersion | lit)"
       + " | \([.exposures[]? | "\(.branch | lit) \(.stamp | lit)"] | join(", ")) |");
  def cirun($b): "\($server)/\($repo)/actions/workflows/\($workflow)?query=branch%3A\($b | @uri)";
  def run: if $run == "" then "the nightly security-fix workflow" else "[a run of the nightly security-fix workflow](\($run))" end;
  def notes($text):
    "### Agent notes (untrusted)",
    "",
    "> Written by the agent, from untrusted inputs. The publishing job only checked its length and that it holds no HTML, mention or closing keyword: read it as a claim, and check the diff.",
    "",
    ($text // "_None._");
  def reason:
    {"issue-kind": "findings of this kind are never fixed by a pull request",
     "no-fix": "no fixed version is known",
     "too-invasive": "the fix is too invasive for an automated pull request",
     "base-image": "the fix needs a new base image",
     "not-in-repo": "the vulnerable component is not declared in this repository",
     "needs-judgement": "it needs a human judgement",
     "build-failure": "the fix did not build"}[.] // "-";
  def obsolete:
    {"resolved": "every finding it fixes is gone from Yontrack",
     "superseded": "another fix unit now holds its findings",
     "dependabot": "a Dependabot pull request covers it"}[.] // "-";
  def marker($kind; $value): "<!-- security-fix:\($kind)=\($value) -->";

if $what == "unit-subject" then .units[$i] | subject(.)
elif $what == "unit-body" then .units[$i] as $u
  | "Fix unit \($u.branch) of the nightly security-fix workflow: it closes the Yontrack finding(s) \($u.findingIds | map(tostring) | join(", ")).",
    (if $run == "" then empty else "", "Run: \($run)" end)
elif $what == "unit-trailers" then .units[$i] as $u
  | [fs($u.findingIds)[] | "\(.kind | plainid) \(.externalId | plainid)"] | unique[] | "\($trailer): \(.)"
elif $what == "unit-issue" then .units[$i] as $u
  | marker("unit"; $u.branch),
    "Fix unit `\($u.branch)`: \(edit($u)), for the open security finding(s) below, which Yontrack reports on the configured branches.",
    "",
    table($u.findingIds),
    "",
    "Opened by \(run). Its pull request carries this issue number in its commit. No milestone is set: a human sets it."
elif $what == "unit-pr" then .units[$i] as $u
  | marker("unit"; $u.branch),
    "This pull request \(edit($u)). Issue: #\($issue).",
    "",
    table($u.findingIds),
    "",
    "**Check it on the CI run of this branch**: like a pull request, [it](\(cirun($u.branch))) runs without any credential and is not registered in Yontrack. It scans the images it builds with Trivy, and the *Targeted findings* section of its summary says, for each finding above, whether it is still present. Yontrack checks it again once it is merged into `main`.",
    "",
    "Proposed by \(run). The publishing job checked the branch (one commit on `main`, nothing under `.github/` or `.claude/`) and wrote the commit message; the edit itself is the agent'"'"'s.",
    "",
    "---",
    "",
    notes(
      (if ($u.build.command? | type) == "string" then "Local build, as reported by the agent: `\($u.build.command | gsub("[`\r\n]"; ""))`\n\n" else "" end)
      + ($u.body // "")
    )
elif $what == "finding-title" then .issues[$i] as $u | $F[$u.findingId | tostring] as $x
  | "Security finding \($x.externalId | plainid // "#\($x.id)") (\($x.severity | plainid // "?")) in \($x.location | plainid // "?")"
    | .[0:200]
elif $what == "finding-issue" then .issues[$i] as $u | $F[$u.findingId | tostring] as $x
  | marker("finding"; $x.id),
    "Open security finding \($x.externalId | lit) (Yontrack \($x.id)). No pull request is proposed: \($u.reason | reason).",
    "",
    table([$x.id]),
    "",
    (if $u.proposedStatement != null then
      "### Proposed acceptance (a draft)",
      "",
      "Accepting a risk is a human decision, recorded in `.trivyignore.yaml` with a statement and an expiry. Nothing has been accepted: below is the agent'"'"'s draft, untrusted like its notes.",
      "",
      ($u.proposedStatement | split("\n") | map("> " + .) | join("\n")),
      "",
      "Proposed expiry: \($u.proposedExpiresAt | lit)",
      ""
     else empty end),
    "Opened by \(run). No milestone is set: a human sets it.",
    "",
    "---",
    "",
    notes($u.body)
elif $what == "obsolete-comment" then .obsoletePrs[$i] as $u
  | marker("obsolete"; "\($u.reason)\(if $u.supersededBy != null then ":\($u.supersededBy)" else "" end)"),
    "The nightly security-fix workflow no longer matches this pull request to a fix unit: \($u.reason | obsolete)"
    + (if $u.supersededBy != null then " (`\($u.supersededBy)`)" else "" end) + ".",
    "",
    "It is left open for a human to close."
elif $what == "obsolete-marker" then .obsoletePrs[$i] as $u
  | marker("obsolete"; "\($u.reason)\(if $u.supersededBy != null then ":\($u.supersededBy)" else "" end)")
else error("unknown rendering \($what)") end
'

# Usage: sfx_render WHAT INDEX [ISSUE_NUMBER]
# Reads SFX_P_MANIFEST and SFX_P_FINDINGS.
sfx_render() {
    jq -r --slurpfile f "$SFX_P_FINDINGS" --arg what "$1" --argjson i "$2" --arg issue "${3:-}" \
        --arg run "${SFX_P_RUN_URL:-}" --arg server "${GITHUB_SERVER_URL:-https://github.com}" --arg repo "${SFX_P_REPO:-}" \
        --arg workflow "${SECURITY_FIX_CI_WORKFLOW:-ci.yml}" --arg trailer "$SFX_TRAILER" \
        "$SFX_JQ_DEFS $SFX_JQ_RENDER" "$SFX_P_MANIFEST"
}

# The Co-Authored-By name of the agent's model: claude-sonnet-5-5 -> Claude Sonnet 5.5.
# Usage: sfx_model_name MODEL
sfx_model_name() {
    local model="$1" family version
    if printf '%s' "$model" | grep -Eq '^claude-[a-z]+-[0-9]+(-[0-9]+)*$'; then
        model="${model#claude-}"
        family="${model%%-*}"
        version="${model#*-}"
        echo "Claude $(printf '%s' "${family:0:1}" | tr '[:lower:]' '[:upper:]')${family:1} ${version//-/.}"
    else
        echo "Claude"
    fi
}

# ---------------------------------------------------------------------------------------------
# Publishing - with the App token, after publish-check
# ---------------------------------------------------------------------------------------------

# One line of the step summary: SECTION<TAB>TEXT.
sfx_record() { printf '%s\t%s\n' "$1" "$2" >> "$SFX_P_WORK/results"; }

# The issue holding MARKER, opened by the App, as "NUMBER STATE"; nothing when there is none.
sfx_find_issue() {
    jq -r --arg m "$1" --arg slug "$SFX_P_SLUG" "$SFX_JQ_DEFS"'
        map(select(isapp($slug) and ((.body // "") | contains($m)))) | sort_by(.number) | last // empty
        | "\(.number) \(.state)"' "$SFX_P_WORK/issues.json"
}

# Finds the issue of MARKER, or creates it; an open one is updated when its title or body changed,
# a closed one is left as it is. Echoes "NUMBER ACTION", ACTION one of created, updated,
# unchanged, closed.
# Usage: sfx_upsert_issue MARKER TITLE BODY_FILE LABEL...
sfx_upsert_issue() {
    local marker="$1" title="$2" body="$3" found number state url same label args=()
    shift 3
    found="$(sfx_find_issue "$marker")" || return 1
    if [ -z "$found" ]; then
        for label in "$@"; do args+=(--label "$label"); done
        url="$(gh issue create --repo "$SFX_P_REPO" --title "$title" --body-file "$body" "${args[@]}")" || return 1
        number="${url##*/}"
        case "$number" in ''|*[!0-9]*) sfx_fail "Unexpected answer from gh issue create: $url"; return 1 ;; esac
        echo "$number created"
        return 0
    fi
    number="${found% *}"
    state="${found#* }"
    if [ "$state" != "OPEN" ]; then
        echo "$number closed"
        return 0
    fi
    same="$(jq -r --argjson n "$number" --arg t "$title" --rawfile b "$body" '
        def clean: gsub("\r"; "") | sub("\\s+$"; "");
        .[] | select(.number == $n) | (.title == $t and ((.body // "") | clean) == ($b | clean))' "$SFX_P_WORK/issues.json")"
    if [ "$same" = "true" ]; then
        echo "$number unchanged"
        return 0
    fi
    gh issue edit "$number" --repo "$SFX_P_REPO" --title "$title" --body-file "$body" > /dev/null || return 1
    echo "$number updated"
}

# Usage: sfx_publish_unit INDEX
sfx_publish_unit() {
    local i="$1" branch status pr commit imported info lease head_oid title upsert issue action sha url number name
    branch="$(jq -r --argjson i "$i" '.units[$i].branch' "$SFX_P_MANIFEST")"
    status="$(jq -r --argjson i "$i" '.units[$i].status' "$SFX_P_MANIFEST")"
    pr="$(jq -r --argjson i "$i" '.units[$i].prNumber // ""' "$SFX_P_MANIFEST")"
    commit="$(jq -r --argjson i "$i" '.units[$i].commit' "$SFX_P_MANIFEST")"
    # Defence in depth: publish-check refused any other ref, and imported the branch.
    printf '%s' "$branch" | grep -Eq "$SFX_REF_PATTERN" || { sfx_fail "Refusing the ref $branch"; return 1; }
    imported="$(git rev-parse --verify --quiet "$SFX_UNIT_NS/$branch^{commit}")"
    [ "$imported" = "$commit" ] || { sfx_fail "$branch was not imported by publish-check"; return 1; }

    # A refresh is a forced push, allowed only on the App's own open PR, and only over the head
    # that PR has now.
    lease="refs/heads/$branch:"
    if [ "$status" = "refresh" ]; then
        info="$(gh pr view "$pr" --repo "$SFX_P_REPO" --json state,headRefName,headRefOid,author,isCrossRepository)" \
            || { sfx_fail "$branch: could not read PR #$pr"; return 1; }
        head_oid="$(printf '%s' "$info" | jq -r --arg b "$branch" --arg slug "$SFX_P_SLUG" "$SFX_JQ_DEFS"'
            if .state == "OPEN" and .headRefName == $b and (.isCrossRepository | not) and isapp($slug)
            then .headRefOid else empty end')"
        printf '%s' "$head_oid" | grep -Eq '^[0-9a-f]{40}$' \
            || { sfx_fail "$branch: PR #$pr is not an open PR of the App on this branch any more"; return 1; }
        lease="refs/heads/$branch:$head_oid"
    fi

    title="$(sfx_render unit-subject "$i")" || return 1
    sfx_render unit-issue "$i" > "$SFX_P_WORK/issue.md" || return 1
    upsert="$(sfx_upsert_issue "<!-- security-fix:unit=$branch -->" "$title" "$SFX_P_WORK/issue.md" \
        security status:wip "initiative: security-autofix")" || { sfx_fail "$branch: could not open its issue"; return 1; }
    issue="${upsert% *}"
    action="${upsert#* }"

    # The commit: the agent's tree on the base, with a message rendered here.
    name="$(sfx_model_name "${SECURITY_FIX_MODEL:-}")"
    {
        echo "#$issue $title"
        echo
        sfx_render unit-body "$i"
        echo
        sfx_render unit-trailers "$i"
        echo "Co-Authored-By: $name <noreply@anthropic.com>"
    } > "$SFX_P_WORK/message.txt"
    sha="$(GIT_AUTHOR_NAME="$SECURITY_FIX_GIT_NAME" GIT_AUTHOR_EMAIL="$SECURITY_FIX_GIT_EMAIL" \
        GIT_COMMITTER_NAME="$SECURITY_FIX_GIT_NAME" GIT_COMMITTER_EMAIL="$SECURITY_FIX_GIT_EMAIL" \
        git commit-tree "$commit^{tree}" -p "$(jq -r '.base' "$SFX_P_MANIFEST")" -F "$SFX_P_WORK/message.txt")" \
        || { sfx_fail "$branch: could not write its commit"; return 1; }

    git push --quiet --force-with-lease="$lease" "$SFX_P_PUSH_URL" "$sha:refs/heads/$branch" \
        || { sfx_fail "$branch: the push was refused"; return 1; }

    sfx_render unit-pr "$i" "$issue" > "$SFX_P_WORK/pr.md" || return 1
    if [ "$status" = "new" ]; then
        url="$(gh pr create --repo "$SFX_P_REPO" --base "$SFX_P_BASE" --head "$branch" \
            --title "#$issue $title" --body-file "$SFX_P_WORK/pr.md" --label security)" \
            || { sfx_fail "$branch: could not open its PR"; return 1; }
        number="${url##*/}"
        sfx_record opened "PR #$number \`$branch\`, issue #$issue ($action)"
    else
        gh pr edit "$pr" --repo "$SFX_P_REPO" --title "#$issue $title" --body-file "$SFX_P_WORK/pr.md" > /dev/null \
            || { sfx_fail "$branch: could not update PR #$pr"; return 1; }
        sfx_record refreshed "PR #$pr \`$branch\`, issue #$issue ($action)"
    fi
}

# Usage: sfx_publish_obsolete INDEX
sfx_publish_obsolete() {
    local i="$1" branch pr info marker ok
    branch="$(jq -r --argjson i "$i" '.obsoletePrs[$i].branch' "$SFX_P_MANIFEST")"
    pr="$(jq -r --argjson i "$i" '.obsoletePrs[$i].prNumber' "$SFX_P_MANIFEST")"
    marker="$(sfx_render obsolete-marker "$i")" || return 1
    info="$(gh pr view "$pr" --repo "$SFX_P_REPO" --json state,headRefName,author,comments)" \
        || { sfx_fail "$branch: could not read PR #$pr"; return 1; }
    ok="$(printf '%s' "$info" | jq -r --arg b "$branch" --arg slug "$SFX_P_SLUG" --arg m "$marker" "$SFX_JQ_DEFS"'
        if .state != "OPEN" or .headRefName != $b or (isapp($slug) | not) then "foreign"
        elif any(.comments[]?; (.body // "") | contains($m)) then "done"
        else "comment" end')"
    case "$ok" in
        done) sfx_record obsolete "PR #$pr \`$branch\`: already commented" ;;
        comment)
            sfx_render obsolete-comment "$i" > "$SFX_P_WORK/comment.md" || return 1
            gh pr comment "$pr" --repo "$SFX_P_REPO" --body-file "$SFX_P_WORK/comment.md" > /dev/null \
                || { sfx_fail "$branch: could not comment PR #$pr"; return 1; }
            sfx_record obsolete "PR #$pr \`$branch\`: commented, left open"
            ;;
        *) sfx_record obsolete "PR #$pr \`$branch\`: not an open PR of the App any more, left alone" ;;
    esac
}

# Usage: sfx_publish_finding INDEX
sfx_publish_finding() {
    local i="$1" id title upsert
    id="$(jq -r --argjson i "$i" '.issues[$i].findingId' "$SFX_P_MANIFEST")"
    title="$(sfx_render finding-title "$i")" || return 1
    sfx_render finding-issue "$i" > "$SFX_P_WORK/finding.md" || return 1
    upsert="$(sfx_upsert_issue "<!-- security-fix:finding=$id -->" "$title" "$SFX_P_WORK/finding.md" security)" \
        || { sfx_fail "finding $id: could not open its issue"; return 1; }
    sfx_record issues "Issue #${upsert% *} for finding $id: ${upsert#* }"
}

# The step summary, as Markdown, from the results and the manifest.
sfx_publish_summary() {
    local results="$SFX_P_WORK/results"
    count() { awk -F '\t' -v s="$1" '$1 == s' "$results" | wc -l | tr -d ' '; }
    count_action() { awk -F '\t' -v a="$1" '$1 == "issues" && $2 ~ (": " a "$")' "$results" | wc -l | tr -d ' '; }
    echo "### Security fix publishing"
    echo
    echo "| | Count |"
    echo "|---|---|"
    echo "| Units opened | $(count opened) |"
    echo "| Units refreshed | $(count refreshed) |"
    echo "| Units unchanged | $(jq '.unchanged | length' "$SFX_P_MANIFEST") |"
    echo "| Units skipped (Dependabot) | $(jq '.skipped | length' "$SFX_P_MANIFEST") |"
    echo "| Units waiting | $(jq '.waiting | length' "$SFX_P_MANIFEST") |"
    echo "| Obsolete PRs | $(count obsolete) |"
    echo "| Issues opened | $(count_action created) |"
    echo "| Issues updated | $(count_action updated) |"
    echo "| Failures | $(count failed) |"
    for section in opened refreshed obsolete issues failed; do
        if [ "$(count "$section")" -gt 0 ]; then
            echo
            echo "**$section**"
            echo
            awk -F '\t' -v s="$section" '$1 == s { print "- " $2 }' "$results"
        fi
    done
    jq -r --slurpfile f "$SFX_P_FINDINGS" "$SFX_JQ_DEFS"'
        ($f[0] | map({key: (.id | tostring), value: .}) | from_entries) as $F
        | def ids: [.findingIds[]? | $F[tostring] | select(. != null)];
        (if (.skipped | length) > 0 then
            "", "**skipped**", "",
            (.skipped[] | "- `\(.branch)`: Dependabot PR #\(.dependabotPr)")
         else empty end),
        (if (.unchanged | length) > 0 then
            "", "**unchanged**", "",
            (.unchanged[] | "- PR #\(.prNumber) `\(.branch)`")
         else empty end),
        (if (.waiting | length) > 0 then
            "", "**waiting** (by severity, then first seen)", "",
            (.waiting
             | map(. as $w | ids as $x | {branch: $w.branch, reason: ($w.reason // "-"),
                   rank: ([$x[].severity | rank] | min // 5),
                   severity: ([$x[] | {s: .severity, r: (.severity | rank)}] | min_by(.r) | .s // "-"),
                   firstSeen: ([$x[].firstSeen | strings] | min // "-"),
                   ids: [$x[].externalId | plainid]})
             | sort_by(.rank, .firstSeen, .branch)[]
             | "- `\(.branch)`: \(.severity | lit), first seen \(.firstSeen | lit), \(.ids | join(", ")) (\(if (.reason | IN("cap", "time")) then .reason else "-" end))")
         else empty end)
    ' "$SFX_P_MANIFEST"
}

# Usage: sfx_publish MANIFEST_FILE FINDINGS_FILE
sfx_publish() {
    local manifest="${1:-}" findings="${2:-}" var failures=0 n i
    [ -n "$manifest" ] && [ -f "$manifest" ] || { sfx_fail "publish: no manifest at ${manifest:-<none>}"; return 1; }
    [ -n "$findings" ] && [ -f "$findings" ] || { sfx_fail "publish: no findings at ${findings:-<none>}"; return 1; }
    for var in GITHUB_REPOSITORY SECURITY_FIX_APP_SLUG SECURITY_FIX_GIT_NAME SECURITY_FIX_GIT_EMAIL; do
        [ -n "${!var:-}" ] || { sfx_fail "publish: $var is not set."; return 1; }
    done
    SFX_P_MANIFEST="$manifest"
    SFX_P_FINDINGS="$findings"
    SFX_P_REPO="$GITHUB_REPOSITORY"
    SFX_P_SLUG="$SECURITY_FIX_APP_SLUG"
    SFX_P_BASE="${SECURITY_FIX_PR_BASE:-main}"
    SFX_P_PUSH_URL="${SECURITY_FIX_PUSH_URL:-${GITHUB_SERVER_URL:-https://github.com}/$GITHUB_REPOSITORY.git}"
    SFX_P_RUN_URL=""
    if [ -n "${GITHUB_RUN_ID:-}" ]; then
        SFX_P_RUN_URL="${GITHUB_SERVER_URL:-https://github.com}/$GITHUB_REPOSITORY/actions/runs/$GITHUB_RUN_ID"
    fi
    SFX_P_WORK="$(mktemp -d "${TMPDIR:-/tmp}/security-fix-publish.XXXXXX")" || return 1
    : > "$SFX_P_WORK/results"

    gh issue list --repo "$SFX_P_REPO" --label security --state all --limit 1000 \
        --json number,title,body,state,author > "$SFX_P_WORK/issues.json" \
        || { sfx_fail "publish: could not list the security issues"; rm -rf "$SFX_P_WORK"; return 1; }

    n="$(jq '.units | length' "$manifest")"
    for ((i = 0; i < n; i++)); do
        sfx_publish_unit "$i" \
            || { failures=$((failures + 1)); sfx_record failed "unit $(jq -r --argjson i "$i" '.units[$i].branch' "$manifest")"; }
    done
    n="$(jq '.obsoletePrs | length' "$manifest")"
    for ((i = 0; i < n; i++)); do
        sfx_publish_obsolete "$i" \
            || { failures=$((failures + 1)); sfx_record failed "obsolete PR #$(jq -r --argjson i "$i" '.obsoletePrs[$i].prNumber' "$manifest")"; }
    done
    n="$(jq '.issues | length' "$manifest")"
    for ((i = 0; i < n; i++)); do
        sfx_publish_finding "$i" \
            || { failures=$((failures + 1)); sfx_record failed "issue of finding $(jq -r --argjson i "$i" '.issues[$i].findingId' "$manifest")"; }
    done

    sfx_publish_summary
    rm -rf "$SFX_P_WORK"
    [ "$failures" -eq 0 ] || { sfx_fail "publish: $failures failure(s)"; return 1; }
}

# ---------------------------------------------------------------------------------------------
# Closing the loop (#2196) - with the App token, before the publishing
# ---------------------------------------------------------------------------------------------

# One line of the close-loop summary: SECTION<TAB>TEXT.
sfx_cl_record() { printf '%s\t%s\n' "$1" "$2" >> "$SFX_CL_WORK/results"; }

# The state of each finding of IDS (a JSON array of numbers) in Yontrack, as a JSON object
# {"<id>": STATE}: OPEN, RESOLVED or ACCEPTED; NONE when Yontrack gives it no state (exposed on
# disabled branches only); UNKNOWN when the finding cannot be read - which never counts as fixed.
# Usage: sfx_finding_states IDS_JSON
sfx_finding_states() {
    local ids="$1" fields answer
    fields="$(jq -nr --argjson ids "$ids" '[$ids[] | numbers | "f\(.): finding(id: \(.)) { id state }"] | join(" ")')" || return 1
    answer="$(sfx_graphql "query SecurityFixFindingStates { $fields }")" || return 1
    printf '%s' "$answer" | jq -c --argjson ids "$ids" '
        .data as $d
        | [$ids[] | {key: tostring, value: ($d["f\(.)"] as $f
            | if ($f | type) != "object" then "UNKNOWN" else ($f.state // "NONE") end)}]
        | from_entries'
}

# The verdict on the ci.yml runs on `main` for exactly SHA, read with SECURITY_FIX_ACTIONS_TOKEN
# (the App has no `actions` permission): success when one of them succeeded, pending while one is
# not completed, none when there is no run of that commit, else the conclusion of the latest one.
# A later run of a later commit never stands in for it.
# Usage: sfx_cl_ci SHA
sfx_cl_ci() {
    local sha="$1" runs
    runs="$(GH_TOKEN="$SFX_CL_ACTIONS_TOKEN" gh api \
        "repos/$SFX_CL_REPO/actions/workflows/$SFX_CL_WORKFLOW/runs?head_sha=$sha&branch=$SFX_CL_BASE&event=push&per_page=100")" \
        || { sfx_fail "could not read the CI runs of $sha"; return 1; }
    printf '%s' "$runs" | jq -r --arg sha "$sha" '
        [(.workflow_runs // [])[] | select(.head_sha == $sha)] as $r
        | if ($r | length) == 0 then "none"
          elif any($r[]; .conclusion == "success") then "success"
          elif any($r[]; .status != "completed") then "pending"
          else ($r | max_by(.id) | .conclusion // "unknown") end'
}

# Comments ISSUE once with BODY_FILE, whose first line is MARKER: not when a comment of the App
# already holds it. Echoes "commented" or "already".
# Usage: sfx_cl_comment_once ISSUE MARKER BODY_FILE
sfx_cl_comment_once() {
    local issue="$1" marker="$2" body="$3" seen
    seen="$(jq -r --argjson n "$issue" --arg m "$marker" --arg slug "$SFX_CL_SLUG" "$SFX_JQ_DEFS"'
        .[] | select(.number == $n) | any(.comments[]?; isapp($slug) and ((.body // "") | contains($m)))' \
        "$SFX_CL_WORK/issues.json")"
    if [ "$seen" = "true" ]; then
        echo already
        return 0
    fi
    gh issue comment "$issue" --repo "$SFX_CL_REPO" --body-file "$body" > /dev/null || return 1
    echo commented
}

# Usage: sfx_cl_issue NUMBER
sfx_cl_issue() {
    local n="$1" branch prs choice pr sha ci ids states open unknown milestone marker result
    branch="$(jq -r --argjson n "$n" '.[] | select(.number == $n) | .body // ""
        | capture("<!-- security-fix:unit=(?<b>[^ >]+) -->").b // empty' "$SFX_CL_WORK/issues.json")"
    if ! printf '%s' "$branch" | grep -Eq "$SFX_REF_PATTERN"; then
        sfx_cl_record ignored "#$n: its marker names no fix branch"
        return 0
    fi

    prs="$(gh pr list --repo "$SFX_CL_REPO" --head "$branch" --state all --limit 100 \
        --json number,state,headRefName,baseRefName,mergeCommit,author,isCrossRepository)" \
        || { sfx_fail "#$n: could not list the PRs of $branch"; return 1; }
    # The App's PRs of that branch into the base: a merged one first, then an open one, then a
    # closed one.
    choice="$(printf '%s' "$prs" | jq -r --arg b "$branch" --arg base "$SFX_CL_BASE" --arg slug "$SFX_CL_SLUG" "$SFX_JQ_DEFS"'
        [.[] | select(.headRefName == $b and .baseRefName == $base and (.isCrossRepository | not) and isapp($slug))] as $p
        | ([$p[] | select(.state == "MERGED")] | max_by(.number)) as $merged
        | ([$p[] | select(.state == "OPEN")] | max_by(.number)) as $open
        | ([$p[] | select(.state == "CLOSED")] | max_by(.number)) as $closed
        | if $merged != null then "merged \($merged.number) \($merged.mergeCommit.oid // "")"
          elif $open != null then "open \($open.number)"
          elif $closed != null then "closed \($closed.number)"
          else "none" end')" || { sfx_fail "#$n: could not read the PRs of $branch"; return 1; }
    read -r choice pr sha <<< "$choice"

    case "$choice" in
        none)
            sfx_cl_record waiting "#$n \`$branch\`: no PR of the App"
            return 0
            ;;
        open)
            sfx_cl_record waiting "#$n \`$branch\`: PR #$pr still open"
            return 0
            ;;
        closed)
            marker="<!-- security-fix:closed-unmerged=$pr -->"
            {
                echo "$marker"
                echo "Its pull request #$pr was closed without being merged. The nightly security-fix workflow leaves this issue to a human: close it, or let a new fix unit take it up."
            } > "$SFX_CL_WORK/comment.md"
            result="$(sfx_cl_comment_once "$n" "$marker" "$SFX_CL_WORK/comment.md")" \
                || { sfx_fail "#$n: could not comment"; return 1; }
            sfx_cl_record human "#$n \`$branch\`: PR #$pr closed without merge, left for a human ($result)"
            return 0
            ;;
    esac

    printf '%s' "$sha" | grep -Eq '^[0-9a-f]{40}$' || { sfx_fail "#$n: PR #$pr has no merge commit"; return 1; }
    ci="$(sfx_cl_ci "$sha")" || return 1
    case "$ci" in
        success) ;;
        none)
            sfx_cl_record waiting "#$n \`$branch\`: PR #$pr merged as \`${sha:0:10}\`, which has no CI run on \`$SFX_CL_BASE\` (cancelled or superseded?) - left for the next night"
            return 0
            ;;
        pending)
            sfx_cl_record waiting "#$n \`$branch\`: PR #$pr merged as \`${sha:0:10}\`, whose CI run is not finished - left for the next night"
            return 0
            ;;
        cancelled|skipped|stale)
            sfx_cl_record waiting "#$n \`$branch\`: PR #$pr merged as \`${sha:0:10}\`, whose CI run was $ci - re-run it; left for the next night"
            return 0
            ;;
        *)
            sfx_cl_record unchanged "#$n \`$branch\`: PR #$pr merged as \`${sha:0:10}\`, whose CI run ended in $ci - left unchanged"
            return 0
            ;;
    esac

    # The findings, as listed by the publishing job in the issue it wrote: `(Yontrack N)`.
    ids="$(jq -c --argjson n "$n" '.[] | select(.number == $n) | [(.body // "") | scan("\\(Yontrack ([0-9]+)\\)") | .[0] | tonumber] | unique' \
        "$SFX_CL_WORK/issues.json")"
    if [ "$(printf '%s' "$ids" | jq 'length')" -eq 0 ]; then
        sfx_cl_record unchanged "#$n \`$branch\`: no finding listed in the issue - left unchanged"
        return 0
    fi
    states="$(sfx_finding_states "$ids")" || { sfx_fail "#$n: could not read its findings in Yontrack"; return 1; }
    unknown="$(printf '%s' "$states" | jq -r '[to_entries[] | select(.value == "UNKNOWN") | .key] | join(", ")')"
    open="$(printf '%s' "$states" | jq -r '[to_entries[] | select(.value == "OPEN") | .key | tonumber] | sort | map(tostring) | join(", ")')"
    if [ -n "$unknown" ]; then
        sfx_cl_record unchanged "#$n \`$branch\`: finding(s) $unknown cannot be read in Yontrack - left unchanged"
        return 0
    fi
    if [ -n "$open" ]; then
        marker="<!-- security-fix:still-open=${open//, /,} -->"
        {
            echo "$marker"
            echo "Pull request #$pr is merged into \`$SFX_CL_BASE\` (\`$sha\`) and its CI run is green, but Yontrack still reports the finding(s) $open as open. This issue stays \`status:wip\`: the nightly security-fix workflow checks it again."
        } > "$SFX_CL_WORK/comment.md"
        result="$(sfx_cl_comment_once "$n" "$marker" "$SFX_CL_WORK/comment.md")" \
            || { sfx_fail "#$n: could not comment"; return 1; }
        sfx_cl_record open "#$n \`$branch\`: finding(s) $open still open in Yontrack ($result)"
        return 0
    fi

    # Ready. The comment comes first, once: a failure after it is retried on the next night,
    # since the issue is still status:wip, without commenting again.
    milestone="$(jq -r --argjson n "$n" '.[] | select(.number == $n) | .milestone.title // "" | gsub("[`<>@\r\n\\[\\]]"; "") | .[0:100]' \
        "$SFX_CL_WORK/issues.json")"
    if [ -n "$milestone" ]; then
        marker="<!-- security-fix:shipped -->"
        { echo "$marker"; echo "Merged into \`$SFX_CL_BASE\`, ships with $milestone."; } > "$SFX_CL_WORK/comment.md"
    else
        marker="<!-- security-fix:milestone-needed -->"
        {
            echo "$marker"
            echo "Pull request #$pr is merged into \`$SFX_CL_BASE\`, its CI run is green, and Yontrack no longer reports its findings as open: this issue is \`status:ready\`. It has no milestone, so it is left open: a human sets the milestone and closes it."
        } > "$SFX_CL_WORK/comment.md"
    fi
    sfx_cl_comment_once "$n" "$marker" "$SFX_CL_WORK/comment.md" > /dev/null || { sfx_fail "#$n: could not comment"; return 1; }
    gh issue edit "$n" --repo "$SFX_CL_REPO" --add-label status:ready --remove-label status:wip > /dev/null \
        || { sfx_fail "#$n: could not move it to status:ready"; return 1; }
    if [ -n "$milestone" ]; then
        gh issue close "$n" --repo "$SFX_CL_REPO" --reason completed > /dev/null \
            || { sfx_fail "#$n: could not close it"; return 1; }
        sfx_cl_record closed "#$n \`$branch\`: PR #$pr, ready and closed ($milestone)"
    else
        sfx_cl_record ready "#$n \`$branch\`: PR #$pr, ready, left open - no milestone"
    fi
}

sfx_close_loop_summary() {
    local results="$SFX_CL_WORK/results" section
    count() { awk -F '\t' -v s="$1" '$1 == s' "$results" | wc -l | tr -d ' '; }
    echo "### Closing the loop"
    echo
    echo "Open \`status:wip\` issues of fix units looked at: $(jq 'length' "$SFX_CL_WORK/candidates.json")."
    echo
    echo "| | Count |"
    echo "|---|---|"
    echo "| Ready, closed | $(count closed) |"
    echo "| Ready, open (no milestone) | $(count ready) |"
    echo "| Findings still open | $(count open) |"
    echo "| Unchanged | $(count unchanged) |"
    echo "| Waiting | $(count waiting) |"
    echo "| Closed without merge | $(count human) |"
    echo "| Failures | $(count failed) |"
    for section in closed ready open unchanged waiting human ignored failed; do
        if [ "$(count "$section")" -gt 0 ]; then
            echo
            echo "**$section**"
            echo
            awk -F '\t' -v s="$section" '$1 == s { print "- " $2 }' "$results"
        fi
    done
}

# Usage: sfx_close_loop
sfx_close_loop() {
    local var failures=0 n
    for var in GITHUB_REPOSITORY SECURITY_FIX_APP_SLUG SECURITY_FIX_ACTIONS_TOKEN; do
        [ -n "${!var:-}" ] || { sfx_fail "close-loop: $var is not set."; return 1; }
    done
    SFX_CL_REPO="$GITHUB_REPOSITORY"
    SFX_CL_SLUG="$SECURITY_FIX_APP_SLUG"
    SFX_CL_ACTIONS_TOKEN="$SECURITY_FIX_ACTIONS_TOKEN"
    SFX_CL_BASE="${SECURITY_FIX_PR_BASE:-main}"
    SFX_CL_WORKFLOW="${SECURITY_FIX_CI_WORKFLOW:-ci.yml}"
    SFX_CL_WORK="$(mktemp -d "${TMPDIR:-/tmp}/security-fix-close-loop.XXXXXX")" || return 1
    : > "$SFX_CL_WORK/results"

    # Every open issue still `status:wip`: idempotent, with no state kept between runs - an issue
    # leaves the list once it is ready, and one left for the next night stays in it.
    gh issue list --repo "$SFX_CL_REPO" --label security --label status:wip --state open --limit 1000 \
        --json number,body,state,author,milestone,labels,comments > "$SFX_CL_WORK/issues.json" \
        || { sfx_fail "close-loop: could not list the status:wip security issues"; rm -rf "$SFX_CL_WORK"; return 1; }
    jq -c --arg slug "$SFX_CL_SLUG" "$SFX_JQ_DEFS"'
        [.[] | select(isapp($slug) and ((.body // "") | contains("<!-- security-fix:unit="))) | .number] | sort' \
        "$SFX_CL_WORK/issues.json" > "$SFX_CL_WORK/candidates.json" \
        || { sfx_fail "close-loop: could not read the issues"; rm -rf "$SFX_CL_WORK"; return 1; }

    for n in $(jq -r '.[]' "$SFX_CL_WORK/candidates.json"); do
        sfx_cl_issue "$n" || { failures=$((failures + 1)); sfx_cl_record failed "#$n"; }
    done

    sfx_close_loop_summary
    rm -rf "$SFX_CL_WORK"
    [ "$failures" -eq 0 ] || { sfx_fail "close-loop: $failures failure(s)"; return 1; }
}

# ---------------------------------------------------------------------------------------------
# Verifying a fix branch - on its own CI run, without any credential (#2200)
# ---------------------------------------------------------------------------------------------

# One Trivy JSON report, as {image, present, accepted, counts}; fails when it is not a report.
# shellcheck disable=SC2016  # deliberate: the $ are jq variables, not shell ones
SFX_JQ_VERIFY_REPORT='
if type != "object" then error("not a Trivy report") else . end
| [(.Results // [])[] | (.Vulnerabilities // [])[]] as $v
| {image: $image,
   present: [$v[] | {id: .VulnerabilityID, pkg: .PkgName, version: .InstalledVersion}],
   accepted: [(.Results // [])[] | (.ExperimentalModifiedFindings // [])[] | .Finding.VulnerabilityID // empty],
   counts: ([$v[] | .Severity] as $s | ["CRITICAL", "HIGH", "MEDIUM", "LOW"]
            | map(. as $l | [$s[] | select(. == $l)] | length) | map(tostring) | join("/"))}
'

# The section of the step summary. $r: the readable reports; $missing: the labels without one;
# $t: the targets, [{kind, id}].
# shellcheck disable=SC2016  # deliberate: the $ are jq variables, not shell ones
SFX_JQ_VERIFY='
def lit: tostring | gsub("[`|<>\r\n]"; "") | .[0:120] | "`\(.)`";
def result($kind; $id):
  if ($kind | IN("IMAGE", "DEPENDENCIES") | not) then "not checked here: CodeQL analyses this branch"
  else ([$r[] | .image as $l | .present[] | select(.id == $id) | "\($l) \(.pkg | lit) \(.version | lit)"] | unique) as $where
  | if ($where | length) > 0 then "**still present**: \($where | join(", "))"
    elif ($missing | length) > 0 then "unknown: the \($missing | join(", ")) scan did not complete"
    elif any($r[]; .accepted | index($id)) then "accepted by `.trivyignore.yaml`, not fixed"
    else "gone" end
  end;
"### Targeted findings",
"",
"Trivy scan of the images this run built and of its lockfiles, without any credential and without Yontrack (#2200). Yontrack checks the findings again once the fix is merged into `main`.",
"",
(if ($t | length) == 0 then "The head commit names no targeted finding: no `\($trailer)` trailer."
 else
   "| Finding | Kind | Result |",
   "|---|---|---|",
   ($t[] | "| \(.id | lit) | \(.kind | lit) | \(result(.kind; .id)) |")
 end),
"",
"| Scan | Fixable vulnerabilities (critical/high/medium/low) |",
"|---|---|",
($labels[] as $l
 | ([$r[] | select(.image == $l)] | first) as $x
 | "| \($l) | \(if $x == null then "no report" else ($x.counts | lit) end) |")
'

# Usage: sfx_verify MESSAGE_FILE LABEL=REPORT...
sfx_verify() {
    local message="${1:-}" arg label report reports="[]" one missing=() labels=() targets rc=0 out
    [ -n "$message" ] && [ -f "$message" ] || { sfx_fail "verify: no commit message at ${message:-<none>}"; return 1; }
    shift
    [ $# -gt 0 ] || { sfx_fail "verify: no report to read"; return 1; }
    for arg in "$@"; do
        label="${arg%%=*}"
        report="${arg#*=}"
        printf '%s' "$label" | grep -Eq '^[a-z][a-z0-9-]{0,31}$' && [ "$label" != "$arg" ] \
            || { sfx_fail "verify: '$arg' is not LABEL=REPORT, with a lower-case label"; return 1; }
        labels+=("$label")
        if [ -f "$report" ] && one="$(jq -c --arg image "$label" "$SFX_JQ_VERIFY_REPORT" "$report" 2>/dev/null)"; then
            reports="$(jq -c --argjson one "$one" '. + [$one]' <<< "$reports")" || return 1
        else
            echo "ERROR: verify: no readable Trivy report for the $label scan at $report" >&2
            missing+=("$label")
        fi
    done
    # Only the trailers `publish` writes, and only plain ids: anything else in the message is ignored.
    targets="$(sed -nE "s/^$SFX_TRAILER: ([A-Z]+) ([A-Za-z0-9._:\/-]{1,64})[[:space:]]*$/\1 \2/p" "$message" \
        | awk '!seen[$0]++' | jq -Rnc '[inputs | split(" ") | {kind: .[0], id: .[1]}]')" || return 1
    out="$(jq -nr --argjson r "$reports" --argjson t "$targets" --arg trailer "$SFX_TRAILER" \
        --argjson missing "$(printf '%s\n' "${missing[@]}" | jq -Rnc '[inputs | select(. != "")]')" \
        --argjson labels "$(printf '%s\n' "${labels[@]}" | jq -Rnc '[inputs]')" \
        "$SFX_JQ_VERIFY")" || { sfx_fail "verify: could not write the summary"; return 1; }
    printf '%s\n' "$out"
    if [ "${#missing[@]}" -gt 0 ]; then
        rc=1
    elif printf '%s' "$out" | grep -q '\*\*still present\*\*'; then
        echo "verify: a targeted finding is still present in a scan" >&2
        rc=2
    fi
    return "$rc"
}

sfx_main() {
    local command="${1:-}"
    [ $# -gt 0 ] && shift
    case "$command" in
        findings) sfx_findings "$@" ;;
        open-prs) sfx_open_prs "$@" ;;
        fetch-heads) sfx_fetch_heads "$@" ;;
        summary) sfx_summary "$@" ;;
        publish-check) sfx_publish_check "$@" ;;
        publish) sfx_publish "$@" ;;
        close-loop) sfx_close_loop "$@" ;;
        verify) sfx_verify "$@" ;;
        *)
            echo "Usage: $0 findings | open-prs | fetch-heads OPEN_PRS_FILE | summary MANIFEST_FILE [FINDINGS_FILE]" >&2
            echo "       | publish-check MANIFEST_FILE FINDINGS_FILE OPEN_PRS_FILE [BUNDLE_FILE] | publish MANIFEST_FILE FINDINGS_FILE | close-loop" >&2
            echo "       | verify MESSAGE_FILE LABEL=REPORT..." >&2
            return 1
            ;;
    esac
}

if [ -z "${SECURITY_FIX_LIB_ONLY:-}" ]; then
    sfx_main "$@"
    exit $?
fi
