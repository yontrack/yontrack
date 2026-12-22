#!/usr/bin/env bash
#
# Checks that the shards of the `integration` job of .github/workflows/ci.yml run every
# integration test of the repository (#2271).
#
# The shards list their modules by hand, so a module whose `*IT` tests are in none of them is
# simply never tested on CI - and nothing turns red to say so: ontrack-extension-kubernetes went
# unnoticed that way. Run by the `setup` job, so a forgotten module fails the run in seconds
# rather than in a review months later.
#
# Usage: scripts/ci-integration-shards.sh [WORKFLOW [ROOT]]
#
#   WORKFLOW  the workflow to read (default: .github/workflows/ci.yml under ROOT)
#   ROOT      the repository root (default: the parent of this script's directory)
#
# It fails, naming the culprits, when:
#
#   - a module has an `*IT.kt` or `*IT.java` file under its `src/` and is in no shard
#   - a module is in more than one shard - it would run, and be reported, twice
#   - INTEGRATION_SHARDS at the top of the workflow is not the number of legs of the matrix
#     (integration-report reads it to know what a complete set of artefacts is)
#
# The matrix is read with awk rather than a YAML parser, which the runner and a laptop do not
# reliably share. It relies on the layout of the job: `- shard: N` legs, each with a folded
# `modules: >-` scalar holding one module name per line.
#
# Tests: scripts/ci-integration-shards-test.sh

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="${2:-$(dirname "$SCRIPT_DIR")}"
WORKFLOW="${1:-$ROOT/.github/workflows/ci.yml}"

if [ ! -f "$WORKFLOW" ]; then
    echo "ERROR: no workflow at $WORKFLOW" >&2
    exit 1
fi

# The body of the `integration:` job, up to the next job.
job="$(awk '
    /^  integration:[[:space:]]*$/ { in_job = 1; next }
    in_job && /^  [A-Za-z0-9_-]+:/ { exit }
    in_job { print }
' "$WORKFLOW")"

if [ -z "$job" ]; then
    echo "ERROR: no \`integration\` job in $WORKFLOW" >&2
    exit 1
fi

# One module per line, as listed in the shards (duplicates kept).
listed="$(printf '%s\n' "$job" | awk '
    /^[[:space:]]+modules:[[:space:]]*>-?[[:space:]]*$/ { in_modules = 1; next }
    in_modules && /^[[:space:]]*#/ { next }
    in_modules && /^[[:space:]]+[A-Za-z0-9_.-]+[[:space:]]*$/ { gsub(/[[:space:]]/, ""); print; next }
    { in_modules = 0 }
')"

legs="$(printf '%s\n' "$job" | grep -cE '^[[:space:]]+- shard:' || true)"
declared="$(sed -nE 's/^  INTEGRATION_SHARDS:[[:space:]]*"?([0-9]+)"?[[:space:]]*$/\1/p' "$WORKFLOW")"

# The modules holding integration tests: the first directory of every `*IT` source file.
with_its="$(cd "$ROOT" && find . \
        \( -name build -o -name node_modules -o -name .git -o -name '.yontrack-*' \) -prune \
        -o -type f \( -name '*IT.kt' -o -name '*IT.java' \) -path './*/src/*' -print \
    | cut -d/ -f2 | sort -u)"

errors=0

missing="$(comm -23 <(printf '%s\n' "$with_its" | sed '/^$/d') <(printf '%s\n' "$listed" | sed '/^$/d' | sort -u))"
if [ -n "$missing" ]; then
    echo "ERROR: these modules have integration tests but are in no shard of the \`integration\` job:"
    printf '%s\n' "$missing" | sed 's/^/  - /'
    echo "  Add each one to a shard of $WORKFLOW, the shortest of the last green run."
    errors=$((errors + 1))
fi

duplicated="$(printf '%s\n' "$listed" | sed '/^$/d' | sort | uniq -d)"
if [ -n "$duplicated" ]; then
    echo "ERROR: these modules are in more than one shard of the \`integration\` job:"
    printf '%s\n' "$duplicated" | sed 's/^/  - /'
    errors=$((errors + 1))
fi

if [ "$declared" != "$legs" ]; then
    echo "ERROR: INTEGRATION_SHARDS is '${declared}' but the \`integration\` matrix has $legs legs."
    errors=$((errors + 1))
fi

if [ "$errors" -gt 0 ]; then
    exit 1
fi

echo "OK: $(printf '%s\n' "$with_its" | sed '/^$/d' | wc -l | tr -d ' ') modules with integration tests, all in one of the $legs shards."
