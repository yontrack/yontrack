#!/usr/bin/env bash
#
# Tests for scripts/ci-integration-shards.sh (#2271).
#
# Run by hand: ./scripts/ci-integration-shards-test.sh
#
# Each case builds a throwaway repository - a few modules with or without `*IT` files - and a
# workflow holding an `integration` matrix, then asserts on the verdict of the check.

set -uo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=scripts/shell-test-lib.sh
source "$SCRIPT_DIR/shell-test-lib.sh"

CHECK="$SCRIPT_DIR/ci-integration-shards.sh"

# An explicit template: a bare `mktemp -d` ignores $TMPDIR on macOS.
WORK="$(mktemp -d "${TMPDIR:-/tmp}/ci-integration-shards-test.XXXXXX")"
trap 'rm -rf "$WORK"' EXIT

# A fresh repository with: `a` and `b` holding Kotlin ITs, `c` a Java IT, `d` unit tests only,
# and `e` an IT only under its build directory, which is not a source.
new_repo() {
    local repo="$WORK/$1"
    mkdir -p "$repo/.github/workflows" \
        "$repo/a/src/test/java/x" "$repo/b/src/test/java/x" "$repo/c/src/test/java/x" \
        "$repo/d/src/test/java/x" "$repo/e/build/tmp/src"
    touch "$repo/a/src/test/java/x/FooIT.kt" "$repo/b/src/test/java/x/BarIT.kt" \
        "$repo/c/src/test/java/x/BazIT.java" "$repo/d/src/test/java/x/FooTest.kt" \
        "$repo/e/build/tmp/src/GeneratedIT.kt"
    echo "$repo"
}

# $1 = repo, $2 = INTEGRATION_SHARDS, then one argument per leg: its modules, space-separated.
write_workflow() {
    local repo="$1" declared="$2"
    shift 2
    {
        echo "env:"
        echo "  INTEGRATION_SHARDS: \"$declared\""
        echo "jobs:"
        echo "  build:"
        echo "    runs-on: ubuntu-latest"
        echo "  integration:"
        echo "    strategy:"
        echo "      matrix:"
        echo "        include:"
        local n=0 leg module
        for leg in "$@"; do
            n=$((n + 1))
            echo "          - shard: $n"
            echo "            modules: >-"
            echo "              # a comment inside the list"
            for module in $leg; do
                echo "              $module"
            done
        done
        echo "    steps:"
        echo "      - run: echo"
        echo "  integration-report:"
        echo "    strategy:"
        echo "      matrix:"
        echo "        include:"
        echo "          - shard: 99"
        echo "            modules: >-"
        echo "              f"
    } > "$repo/.github/workflows/ci.yml"
}

run_check() {
    local repo="$1"
    output="$("$CHECK" "$repo/.github/workflows/ci.yml" "$repo" 2>&1)"
    status=$?
}

# --- Every module with ITs is in a shard -----------------------------------------------------
repo="$(new_repo complete)"
write_workflow "$repo" 2 "a c" "b"
run_check "$repo"
assert_eq 0 "$status" "complete shards: success"
assert_contains "$output" "OK: 3 modules with integration tests, all in one of the 2 shards." \
    "complete shards: counts the modules with ITs, not those with unit tests or build output"

# --- A module with ITs in no shard -----------------------------------------------------------
repo="$(new_repo missing)"
write_workflow "$repo" 2 "a" "b"
run_check "$repo"
assert_eq 1 "$status" "missing module: failure"
assert_contains "$output" "in no shard" "missing module: says why"
assert_contains "$output" "  - c" "missing module: names the module"
assert_not_contains "$output" "  - a" "missing module: does not name a listed module"
assert_not_contains "$output" "  - d" "missing module: a module with unit tests only is not needed"
assert_not_contains "$output" "  - e" "missing module: an IT under build/ is not a source"

# --- A module listed only in another job does not count --------------------------------------
repo="$(new_repo other-job)"
touch "$repo/a/src/test/java/x/QuxIT.kt"
mkdir -p "$repo/f/src/test/java/x" && touch "$repo/f/src/test/java/x/QuxIT.kt"
write_workflow "$repo" 2 "a c" "b"
run_check "$repo"
assert_eq 1 "$status" "other job: failure"
assert_contains "$output" "  - f" "other job: a module of integration-report is not in a shard"

# --- A module in two shards ------------------------------------------------------------------
repo="$(new_repo duplicate)"
write_workflow "$repo" 2 "a b c" "b"
run_check "$repo"
assert_eq 1 "$status" "duplicate module: failure"
assert_contains "$output" "more than one shard" "duplicate module: says why"
assert_contains "$output" "  - b" "duplicate module: names the module"

# --- INTEGRATION_SHARDS out of step with the matrix ------------------------------------------
repo="$(new_repo count)"
write_workflow "$repo" 2 "a" "b" "c"
run_check "$repo"
assert_eq 1 "$status" "shard count: failure"
assert_contains "$output" "INTEGRATION_SHARDS is '2' but the \`integration\` matrix has 3 legs." \
    "shard count: names both numbers"

# --- No integration job at all ---------------------------------------------------------------
repo="$(new_repo no-job)"
printf 'jobs:\n  build:\n    runs-on: ubuntu-latest\n' > "$repo/.github/workflows/ci.yml"
run_check "$repo"
assert_eq 1 "$status" "no job: failure rather than a vacuous success"
assert_contains "$output" "no \`integration\` job" "no job: says why"

# --- The real workflow -----------------------------------------------------------------------
output="$("$CHECK" 2>&1)"
status=$?
assert_eq 0 "$status" "this repository: every module with ITs is in a shard ($output)"

report_tests
