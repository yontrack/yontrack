#!/usr/bin/env bash
#
# Nightly security fixes: the open findings to propose fixes for (#2192).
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
#   SECURITY_FIX_PR_KINDS      comma-separated finding kinds which get a fix PR (default: IMAGE,CODE)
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
    pr="$(sfx_list "${SECURITY_FIX_PR_KINDS:-IMAGE,CODE}")" || return 1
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

sfx_main() {
    local command="${1:-}"
    [ $# -gt 0 ] && shift
    case "$command" in
        findings) sfx_findings "$@" ;;
        open-prs) sfx_open_prs "$@" ;;
        fetch-heads) sfx_fetch_heads "$@" ;;
        summary) sfx_summary "$@" ;;
        *)
            echo "Usage: $0 findings | open-prs | fetch-heads OPEN_PRS_FILE | summary MANIFEST_FILE [FINDINGS_FILE]" >&2
            return 1
            ;;
    esac
}

if [ -z "${SECURITY_FIX_LIB_ONLY:-}" ]; then
    sfx_main "$@"
    exit $?
fi
