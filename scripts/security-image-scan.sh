#!/usr/bin/env bash
#
# Scans a Docker image (#1749), or the declared dependencies of a checkout (#2212), with Trivy
# and counts its vulnerabilities per severity.
#
# The Trivy JSON report itself is what the SECURITY.IMAGE.* and SECURITY.DEPENDENCIES stamps
# receive, as a `security-findings` run (#1875): Yontrack computes their status from it. The
# counts are for the job summary.
#
# Called by .github/actions/security-image-scan, which ci.yml's `security-images` and
# `security-dependencies` jobs use on every full run, and which the nightly rescan (#1751) reuses. The logic lives here
# rather than inline in a workflow so that there is exactly one definition of "the count" - the
# CI stamp and the nightly one must never disagree about what they measure - and so that
# scripts/security-image-scan-test.sh can exercise it against a stubbed Trivy.
#
# Usage: scripts/security-image-scan.sh scan|scan-fs|count|check-ignorefile ...
#
#   scan IMAGE OUTDIR       Checks the ignore file, scans IMAGE once to OUTDIR/trivy.json,
#                           converts that same report to OUTDIR/trivy.sarif for the GitHub
#                           Security tab, and prints the counts. When $GITHUB_OUTPUT is set the
#                           counts are also written there as `critical`, `high`, `medium`, `low`.
#   scan-fs DIR OUTDIR      The same, for the lockfiles under DIR (`trivy fs`), dev dependencies
#                           included and test fixtures skipped.
#   count REPORT            Prints the counts of a Trivy JSON report.
#   check-ignorefile FILE   Fails when an entry of a .trivyignore.yaml has no `statement` or no
#                           `expired_at`.
#
# Environment:
#   SECURITY_IMAGE_SCAN_IGNOREFILE   ignore file to apply (default: .trivyignore.yaml at the
#                                    root of the repository)
#   SECURITY_IMAGE_SCAN_TIMEOUT      Trivy's own timeout (default: 15m - the backend image is
#                                    large, and Trivy's 5m default is a scanner error waiting to
#                                    happen)
#
# What is scanned and counted, and why:
#
#   * Only vulnerabilities with a fix available (`--ignore-unfixed`). A finding nobody can make
#     go away by upgrading is noise on a stamp.
#   * CRITICAL, HIGH, MEDIUM and LOW. UNKNOWN is left out of the counts, as the stamp's
#     thresholds have no level for it.
#   * One entry per (vulnerability, package) as Trivy reports it: the same CVE in two packages
#     counts twice, since both have to be upgraded.
#   * Not what the ignore file accepts. The scan keeps those in the report (`--show-suppressed`),
#     but under `ExperimentalModifiedFindings`, which the count does not read: Yontrack reads them
#     as accepted findings, with the statement of the ignore file. Nor does the SARIF: Trivy's
#     SARIF writer reads the vulnerabilities alone, so the Security tab is unchanged.
#
# Findings never fail a scan - they only drive the stamp's status. A scanner *error* does:
# an image that cannot be pulled or a database that cannot be downloaded must not read as an
# image with zero vulnerabilities.
#
# Requires trivy, jq and yq (mikefarah's, v4) on the PATH. ubuntu-latest carries jq and yq.

set -uo pipefail

SIS_REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

sis_fail() { echo "ERROR: $*" >&2; return 1; }

# Prints `critical=N`, `high=N`, `medium=N`, `low=N`, one per line.
#
# `// []` on both levels: Trivy writes `"Vulnerabilities": null` for a target with nothing
# found, and `Results` is absent or null for an image it found no packages in. Both are zero,
# not an error. A report that is missing or not JSON *is* an error.
sis_count() {
    local report="$1"
    [ -f "$report" ] || { sis_fail "No Trivy report at $report"; return 1; }
    jq -r '
        [(.Results // [])[] | (.Vulnerabilities // [])[] | .Severity] as $s
        | ["CRITICAL", "HIGH", "MEDIUM", "LOW"][]
        | . as $level
        | "\($level | ascii_downcase)=\([$s[] | select(. == $level)] | length)"
    ' "$report" || { sis_fail "Could not read the Trivy report $report"; return 1; }
}

# Every entry of every section (vulnerabilities, secrets...) must say why the risk is accepted
# and until when. Trivy itself accepts both as optional, which is exactly what this closes.
sis_check_ignorefile() {
    local file="$1" invalid
    [ -f "$file" ] || { sis_fail "No ignore file at $file"; return 1; }
    invalid="$(yq -o=json '.' "$file" | jq -r '
        (. // {}) | to_entries[]
        | .key as $section
        | (.value // [])[]
        | select(
            ((.statement // "") | tostring | length) == 0
            or ((.expired_at // "") | tostring | length) == 0
          )
        | "\($section): \(.id // "<no id>")"
    ')" || { sis_fail "Could not parse the ignore file $file"; return 1; }
    if [ -n "$invalid" ]; then
        echo "ERROR: every entry of $file needs a statement and an expired_at date. Missing on:" >&2
        while IFS= read -r entry; do
            echo "  - $entry" >&2
        done <<< "$invalid"
        return 1
    fi
}

sis_scan() {
    local image="${1:-}" outdir="${2:-}"
    [ -n "$image" ] || { sis_fail "No image to scan"; return 1; }
    sis_trivy image "$image" "$outdir"
}

# The declared dependencies (#2212): the lockfiles of a checkout - every `gradle.lockfile` and
# `buildscript-gradle.lockfile`, the `package-lock.json` files, the pip requirements.
#
#   * `--include-dev-deps`: Trivy skips the npm dev dependencies by default, and they are the
#     build and test tooling this scan is for - the image scan already sees what ships.
#   * `--skip-dirs **/src/test/resources`: test fixtures, such as the `pom.xml` of the Maven
#     auto-versioning tests, are not dependencies of anything.
#   * `--list-all-pkgs=false`: the JSON report of a file system otherwise lists every package of
#     every lockfile - 8.5 MB for this repository against 34 KB without, for the same findings -
#     and that report is what Yontrack receives, and keeps as evidence.
sis_scan_fs() {
    local dir="${1:-}" outdir="${2:-}"
    [ -n "$dir" ] || { sis_fail "No directory to scan"; return 1; }
    [ -d "$dir" ] || { sis_fail "No directory at $dir"; return 1; }
    sis_trivy fs "$dir" "$outdir" \
        --include-dev-deps \
        --skip-dirs '**/src/test/resources' \
        --list-all-pkgs=false
}

# Scans TARGET once with `trivy SUBCOMMAND`, to OUTDIR/trivy.json and OUTDIR/trivy.sarif, and
# prints the counts. Extra arguments go to the scan, before the target.
sis_trivy() {
    local subcommand="$1" target="$2" outdir="${3:-}" ignorefile counts
    shift 3
    [ -n "$outdir" ] || { sis_fail "No output directory"; return 1; }
    ignorefile="${SECURITY_IMAGE_SCAN_IGNOREFILE:-$SIS_REPO_ROOT/.trivyignore.yaml}"

    sis_check_ignorefile "$ignorefile" || return 1
    mkdir -p "$outdir" || return 1

    echo "Scanning $target"
    # Scanned once. The SARIF is converted from this same report rather than produced by a
    # second scan, so the Security tab and the stamp can never be looking at two databases.
    trivy "$subcommand" \
        --scanners vuln \
        --ignore-unfixed \
        --show-suppressed \
        --ignorefile "$ignorefile" \
        --exit-code 0 \
        --no-progress \
        --timeout "${SECURITY_IMAGE_SCAN_TIMEOUT:-15m}" \
        --format json \
        --output "$outdir/trivy.json" \
        "$@" \
        "$target" || { sis_fail "Trivy could not scan $target"; return 1; }

    trivy convert \
        --format sarif \
        --output "$outdir/trivy.sarif" \
        "$outdir/trivy.json" || { sis_fail "Trivy could not convert the report to SARIF"; return 1; }

    counts="$(sis_count "$outdir/trivy.json")" || return 1
    echo "$counts"
    if [ -n "${GITHUB_OUTPUT:-}" ]; then
        echo "$counts" >> "$GITHUB_OUTPUT"
    fi
}

sis_main() {
    local command="${1:-}"
    [ $# -gt 0 ] && shift
    case "$command" in
        scan) sis_scan "$@" ;;
        scan-fs) sis_scan_fs "$@" ;;
        count) sis_count "${1:-}" ;;
        check-ignorefile) sis_check_ignorefile "${1:-$SIS_REPO_ROOT/.trivyignore.yaml}" ;;
        *)
            echo "Usage: $0 scan|scan-fs|count|check-ignorefile ..." >&2
            return 1
            ;;
    esac
}

if [ -z "${SECURITY_IMAGE_SCAN_LIB_ONLY:-}" ]; then
    sis_main "$@"
    exit $?
fi
