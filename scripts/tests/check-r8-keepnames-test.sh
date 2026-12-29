#!/usr/bin/env bash
#
# check-r8-keepnames-test.sh — tests for scripts/check-r8-keepnames.sh against small mapping fixtures:
# a compliant mapping (kept, removed and synthesized classes; a member line that mentions a first-party
# type), one first-party class renamed, a library class renamed (must not fail), the 20-line report cap,
# a gzipped mapping, a file that is not a mapping, the package prefix and mapping path parameters, and
# usage errors. No network, no build.
#
# Runs under /bin/bash (macOS: 3.2) and bash 5, on macOS and Linux.
#
# Usage: /bin/bash scripts/tests/check-r8-keepnames-test.sh
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SCRIPTS="$(cd "$HERE/.." && pwd)"
SCRIPT="$SCRIPTS/check-r8-keepnames.sh"
FIXTURES="$HERE/fixtures/r8-keepnames"
PACKAGE="com.example.app."

TMP_LOGICAL="$(mktemp -d)"
TMP="$(cd "$TMP_LOGICAL" && pwd -P)"   # physical: /var/folders is a symlink on macOS
trap '/bin/rm -rf "$TMP_LOGICAL"' EXIT
export HOME="$TMP/home"                # a throwaway HOME: nothing below may touch the real one
mkdir -p "$HOME"

PASSED=0
FAILED=0
ok() { PASSED=$((PASSED + 1)); }
bad() { FAILED=$((FAILED + 1)); echo "FAIL: $*" >&2; }
assert_eq() { if [ "$2" = "$3" ]; then ok; else bad "$1: expected '$2', got '$3'"; fi; }
assert_rc() { if [ "$2" = "$3" ]; then ok; else bad "$1: expected exit $2, got $3"; fi; }
assert_contains() { case "$2" in *"$3"*) ok ;; *) bad "$1: expected to contain '$3' in:"$'\n'"$2" ;; esac; }
assert_not_contains() { case "$2" in *"$3"*) bad "$1: expected NOT to contain '$3' in:"$'\n'"$2" ;; *) ok ;; esac; }

if [ ! -f "$SCRIPT" ]; then
  echo "FAIL: script not found: $SCRIPT" >&2
  exit 1
fi

# run [<arg>...]: run the script, leaving the exit code in $RC, stdout in $OUT and stderr in $ERR.
run() {
  OUT="$(/bin/bash "$SCRIPT" "$@" 2>"$TMP/stderr.txt")"
  RC=$?
  ERR="$(cat "$TMP/stderr.txt")"
}

# renamed_then_kept <n>: a mapping with <n> renamed first-party classes and one kept one, for the
# report cap. Generated rather than a fixture so the 20-line rule is the only thing it can fail on.
renamed_then_kept() {
  local i
  for i in $(seq 1 "$1"); do
    echo "com.example.app.gen.Type$i -> g$i:"
  done
  echo "com.example.app.ok.Kept -> com.example.app.ok.Kept:"
}

# ---- a compliant mapping: kept, removed and synthesized classes all pass --------------------------
run --package "$PACKAGE" "$FIXTURES/pass.txt"
assert_rc "pass: exit 0" 0 "$RC"
assert_contains "pass: counts the first-party classes, not their members" "$OUT" \
  "4 first-party class(es) checked"
assert_contains "pass: counts the removed class" "$OUT" "1 removed"
assert_contains "pass: counts the synthesized class" "$OUT" "1 synthesized"
assert_contains "pass: says nothing was renamed" "$OUT" "none renamed"
assert_eq "pass: stderr is quiet" "" "$ERR"

# ---- the same mapping gzipped, which is how the release task writes it ---------------------------
gzip -c "$FIXTURES/pass.txt" >"$TMP/pass.txt.gz"
run --package "$PACKAGE" "$TMP/pass.txt.gz"
assert_rc "gzip: exit 0" 0 "$RC"
assert_contains "gzip: the same counts" "$OUT" "4 first-party class(es) checked"

# ---- one first-party class renamed: the check fails and names it ---------------------------------
run --package "$PACKAGE" "$FIXTURES/fail.txt"
assert_rc "fail: exit 1" 1 "$RC"
assert_contains "fail: names the renamed class" "$ERR" \
  "com.example.app.logging.RealLogger -> gf4"
assert_contains "fail: names the holding rule" "$ERR" "keepnames rule in the app's proguard-rules.pro"
assert_contains "fail: counts renamed of checked" "$ERR" "1 of 3 first-party class(es) renamed"
assert_eq "fail: stdout is quiet" "" "$OUT"

# ---- a library class renamed is none of the check's business --------------------------------------
run --package "$PACKAGE" "$FIXTURES/foreign.txt"
assert_rc "foreign: exit 0" 0 "$RC"
assert_contains "foreign: the first-party class is still counted" "$OUT" "1 first-party class(es) checked"

# ---- more than 20 renamed classes: 20 lines and the remainder as a count -------------------------
renamed_then_kept 25 >"$TMP/many.txt"
run --package "$PACKAGE" "$TMP/many.txt"
assert_rc "many: exit 1" 1 "$RC"
assert_eq "many: 20 classes are listed" 20 "$(printf '%s\n' "$ERR" | grep -c ' -> ')"
assert_contains "many: the rest are counted" "$ERR" "… and 5 more"
assert_contains "many: the total is reported" "$ERR" "25 of 26 first-party class(es) renamed"

# ---- several mappings: one bad one fails the run, and its file is named ---------------------------
run --package "$PACKAGE" "$FIXTURES/pass.txt" "$FIXTURES/fail.txt"
assert_rc "multiple: exit 1" 1 "$RC"
assert_contains "multiple: the offending file is named" "$ERR" \
  "fail.txt: com.example.app.logging.RealLogger"
assert_contains "multiple: the total is reported" "$ERR" "1 of 7 first-party class(es) renamed"

# ---- the package prefix is a parameter: another prefix finds no first-party classes ---------------
run --package "org.other." "$FIXTURES/pass.txt"
assert_rc "other package: exit 2" 2 "$RC"
assert_contains "other package: says no class matched" "$ERR" "no org.other. class line"

# ---- a prefix without its trailing dot is accepted ------------------------------------------------
run --package "com.example.app" "$FIXTURES/pass.txt"
assert_rc "no trailing dot: exit 0" 0 "$RC"
assert_contains "no trailing dot: counts the classes" "$OUT" "4 first-party class(es) checked"

# ---- a named file that is missing, or is not a mapping, is a usage error -------------------------
run --package "$PACKAGE" "$TMP/nope.txt"
assert_rc "missing: exit 2" 2 "$RC"
assert_contains "missing: names the file" "$ERR" "not a readable mapping file: $TMP/nope.txt"
echo "# not a mapping" >"$TMP/not-a-mapping.txt"
run --package "$PACKAGE" "$TMP/not-a-mapping.txt"
assert_rc "not a mapping: exit 2" 2 "$RC"
assert_contains "not a mapping: says why" "$ERR" "is it an R8 mapping?"

# ---- usage errors and --help ----------------------------------------------------------------------
run "$FIXTURES/pass.txt"
assert_rc "missing --package: exit 2" 2 "$RC"
assert_contains "missing --package: says so" "$ERR" "--package is required"
run --package
assert_rc "--package without a value: exit 2" 2 "$RC"
assert_contains "--package without a value: says so" "$ERR" "--package needs a package prefix"
run --package "$PACKAGE"
assert_rc "no mapping: exit 2" 2 "$RC"
assert_contains "no mapping: says to pass one" "$ERR" "no mapping given"
run --package "$PACKAGE" --nonsense "$FIXTURES/pass.txt"
assert_rc "unknown option: exit 2" 2 "$RC"
run --help
assert_rc "--help exits 0" 0 "$RC"
assert_contains "--help prints the usage" "$ERR" "usage: scripts/check-r8-keepnames.sh"

echo "check-r8-keepnames-test: $PASSED passed, $FAILED failed"
[ "$FAILED" -eq 0 ]
