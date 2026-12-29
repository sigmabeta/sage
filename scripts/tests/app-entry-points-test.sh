#!/usr/bin/env bash
#
# app-entry-points-test.sh — tests for how SAGE's developer scripts serve an app (scripts/README.md):
# finding the app root, the app's .sage/scripts.conf defaults, and the message for a missing SAGE
# submodule. Builds REAL git repositories in a throwaway directory: a SAGE upstream holding a copy of
# the scripts under test, an app (its path has a space in it) with SAGE as a real submodule `sage` and
# a second submodule `other`, the app's entry points in both supported forms (scripts/dev/<name>.sh
# copied from scripts/templates/dev-entry-point.sh, and scripts/links/<name>.sh symlinked into
# sage/scripts/), and a fresh clone of the app whose submodules are not initialised.
# No network, no device, no build: gradle is never run, ImageMagick is stubbed.
#
# Runs under /bin/bash (macOS: 3.2) and bash 5, on macOS and Linux. paparazzi-diff.sh itself needs
# bash 4 or newer as `bash` on PATH; its case is skipped (and said so) when there is none.
#
# Usage: /bin/bash scripts/tests/app-entry-points-test.sh
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SCRIPTS="$(cd "$HERE/.." && pwd)"
TOOLS="paparazzi-diff worktree-add worktree-rm check-worktree-hygiene incremental-build-impact build-timing"

TMP_LOGICAL="$(mktemp -d)"
TMP="$(cd "$TMP_LOGICAL" && pwd -P)"   # physical: /var/folders is a symlink on macOS
trap '/bin/rm -rf "$TMP_LOGICAL"' EXIT
export HOME="$TMP/home"
mkdir -p "$HOME"
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@example.invalid GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@example.invalid
unset GIT_DIR GIT_WORK_TREE GIT_INDEX_FILE WORKTREE_BRANCH_PREFIX WORKTREE_BASE

PASSED=0
FAILED=0
ok() { PASSED=$((PASSED + 1)); }
bad() { FAILED=$((FAILED + 1)); echo "FAIL: $*" >&2; }
assert_eq() { if [ "$2" = "$3" ]; then ok; else bad "$1: expected '$2', got '$3'"; fi; }
assert_contains() { case "$2" in *"$3"*) ok ;; *) bad "$1: expected to contain '$3' in:"$'\n'"$2" ;; esac; }
assert_not_contains() { case "$2" in *"$3"*) bad "$1: expected NOT to contain '$3' in:"$'\n'"$2" ;; *) ok ;; esac; }
assert_file() { if [ -e "$2" ]; then ok; else bad "$1: missing $2"; fi; }
assert_no_file() { if [ -e "$2" ] || [ -L "$2" ]; then bad "$1: unexpected $2"; else ok; fi; }
assert_rc() { assert_eq "$1: exit code" "$2" "$RC"; }

# ImageMagick stubs: paparazzi-diff.sh only checks they exist before it ranks anything.
BIN="$TMP/bin"
mkdir -p "$BIN"
printf '#!/bin/sh\nexit 0\n' >"$BIN/magick"
printf '#!/bin/sh\nexit 0\n' >"$BIN/compare"
chmod +x "$BIN/magick" "$BIN/compare"
export PATH="$BIN:$PATH"

g() { git -c protocol.file.allow=always -c init.defaultBranch=main -c advice.defaultBranchName=false "$@"; }

# run DIR CMD [args...]: runs CMD from DIR (CMD executed directly, so its shebang applies); sets RC,
# OUT, ERR.
run() {
  local dir="$1"
  shift
  (cd "$dir" && "$@") >"$TMP/out" 2>"$TMP/err" </dev/null
  RC=$?
  OUT="$(cat "$TMP/out")"
  ERR="$(cat "$TMP/err")"
}

# ---- fixture -----------------------------------------------------------------------------------
# SAGE: a standalone checkout "$SAGE_SRC" (as when developing SAGE itself) with the scripts under
# test, pushed to "$SAGE_UP". The app "$APP" pins it as submodule `sage`, and `other` as a second one.
SAGE_UP="$TMP/sage-up.git"
SAGE_SRC="$TMP/sage-src"
OTHER_UP="$TMP/other-up.git"
APP="$TMP/main app"
APP_ORIGIN="$TMP/app.git"
WTS="$TMP/work trees"

g init -q --bare "$SAGE_UP"
g init -q "$SAGE_SRC"
mkdir -p "$SAGE_SRC/scripts"
cp -p "$SCRIPTS"/*.sh "$SAGE_SRC/scripts/"
cp -Rp "$SCRIPTS/lib" "$SCRIPTS/templates" "$SAGE_SRC/scripts/"
g -C "$SAGE_SRC" add -A
g -C "$SAGE_SRC" commit -qm sage
g -C "$SAGE_SRC" remote add origin "$SAGE_UP"
g -C "$SAGE_SRC" push -q origin main 2>/dev/null

g init -q --bare "$OTHER_UP"
g init -q "$TMP/other-src"
echo o >"$TMP/other-src/f"
g -C "$TMP/other-src" add f
g -C "$TMP/other-src" commit -qm other
g -C "$TMP/other-src" push -q "$OTHER_UP" main 2>/dev/null

g init -q --bare "$APP_ORIGIN"
g init -q "$APP"
g -C "$APP" remote add origin "$APP_ORIGIN"
mkdir -p "$APP/src" "$APP/scripts/dev" "$APP/scripts/links"
echo "local.properties" >"$APP/.gitignore"
echo s >"$APP/src/app.txt"
echo "sdk.dir=/somewhere" >"$APP/local.properties"
g -C "$APP" submodule add -q "$SAGE_UP" sage 2>/dev/null
g -C "$APP" submodule add -q "$OTHER_UP" other 2>/dev/null
for t in $TOOLS; do
  cp -p "$SCRIPTS/templates/dev-entry-point.sh" "$APP/scripts/dev/$t.sh"
  ln -s "../../sage/scripts/$t.sh" "$APP/scripts/links/$t.sh"
done
g -C "$APP" add -A
g -C "$APP" commit -qm app
g -C "$APP" push -q -u origin main 2>/dev/null

# ============================================================================
# the entry-point template
# ============================================================================
assert_eq "template: two comment lines and one command" 3 "$(wc -l <"$SCRIPTS/templates/dev-entry-point.sh" | tr -d ' ')"
while IFS= read -r line; do
  if grep -qxF -- "$line" "$SCRIPTS/README.md"; then ok; else bad "template: scripts/README.md quotes it as it is: $line"; fi
done <"$SCRIPTS/templates/dev-entry-point.sh"
for t in $TOOLS; do
  assert_eq "template: the copy for $t is byte-identical" "" "$(cmp "$SCRIPTS/templates/dev-entry-point.sh" "$APP/scripts/dev/$t.sh" 2>&1)"
done

# ============================================================================
# sage_app_root
# ============================================================================
root_from() { # root_from <cwd> <script dir>
  (cd "$1" && . "$SCRIPTS/lib/app.sh" && sage_app_root "$2")
}
assert_eq "root: from a subdirectory of the app" "$APP" "$(root_from "$APP/src" "$APP/sage/scripts")"
assert_eq "root: from inside the app's sage/" "$APP" "$(root_from "$APP/sage/scripts" "$APP/sage/scripts")"
assert_eq "root: from outside any checkout" "$APP" "$(root_from "$TMP" "$APP/sage/scripts")"
assert_eq "root: SAGE's own checkout" "$SAGE_SRC" "$(root_from "$SAGE_SRC/scripts" "$SAGE_SRC/scripts")"
assert_eq "root: another checkout's directory wins over the superproject" "$SAGE_SRC" "$(root_from "$SAGE_SRC" "$APP/sage/scripts")"
( cd "$TMP" && . "$SCRIPTS/lib/app.sh" && sage_app_root "$SAGE_SRC/scripts" ) >/dev/null 2>&1
assert_eq "root: neither a checkout nor a superproject fails" 1 "$?"

# ============================================================================
# every entry point finds the app: through a symlink, through the template, and directly
# ============================================================================
for form in links dev; do
  run "$APP/src" "../scripts/$form/check-worktree-hygiene.sh"
  assert_rc "$form hygiene: from a subdirectory of the app" 0
  assert_contains "$form hygiene: checks the app" "$OUT" "worktree: $APP"$'\n'
  run "$APP/sage/scripts" "$APP/scripts/$form/check-worktree-hygiene.sh"
  assert_rc "$form hygiene: from inside sage/" 0
  assert_contains "$form hygiene: from inside sage/ checks the app" "$OUT" "worktree: $APP"$'\n'
  run "$TMP" "$APP/scripts/$form/check-worktree-hygiene.sh"
  assert_contains "$form hygiene: from outside any checkout checks the app" "$OUT" "worktree: $APP"$'\n'
  run "$TMP" "$APP/scripts/$form/check-worktree-hygiene.sh" --help
  assert_contains "$form hygiene: --help reads SAGE's header" "$OUT" "pre-merge and pre-handoff checks"

  run "$APP/sage" "$APP/scripts/$form/incremental-build-impact.sh" --list
  assert_rc "$form incremental-build-impact: no gradlew in the app" 1
  assert_contains "$form incremental-build-impact: looked in the app, not in sage/" "$ERR" "not found/executable in $APP"

  # --repo resolution: error messages name the right directory.
  run "$TMP" "$APP/scripts/$form/incremental-build-impact.sh" --repo "$APP" --list
  assert_rc "$form incr: --repo APP from outside still finds no gradlew" 1
  assert_contains "$form incr: --repo APP names the app root" "$ERR" "not found/executable in $APP"
  run "$TMP" "$APP/scripts/$form/incremental-build-impact.sh" --repo "$TMP/nonexistent" --list
  assert_rc "$form incr: --repo nonexistent fails" 1
  assert_contains "$form incr: --repo nonexistent is not a directory" "$ERR" "$TMP/nonexistent is not a directory"

  WORKTREE_BASE="$WTS" run "$APP/src" "../scripts/$form/worktree-add.sh" "add-$form"
  assert_rc "$form worktree-add: from a subdirectory of the app" 0
  WT="$WTS/add-$form"
  assert_eq "$form worktree-add: a worktree of the app" "$(g -C "$APP" rev-parse HEAD)" "$(g -C "$WT" rev-parse HEAD 2>/dev/null)"
  assert_eq "$form worktree-add: default branch" "worktree/add-$form" "$(g -C "$WT" rev-parse --abbrev-ref HEAD 2>/dev/null)"
  assert_file "$form worktree-add: SAGE populated (no config: every submodule)" "$WT/sage/scripts/worktree-add.sh"
  assert_file "$form worktree-add: other populated (no config: every submodule)" "$WT/other/f"

  run "$WT/sage" "$WT/scripts/$form/check-worktree-hygiene.sh"
  assert_rc "$form hygiene: in the new worktree, from its sage/" 0
  assert_contains "$form hygiene: checks the linked worktree, not the main checkout" "$OUT" "worktree: $WT"$'\n'

  run "$APP" "scripts/$form/worktree-rm.sh" "$WT"
  assert_rc "$form worktree-rm" 0
  assert_no_file "$form worktree-rm: removed" "$WT"
done

run "$SAGE_SRC/scripts" "$SAGE_SRC/scripts/check-worktree-hygiene.sh"
assert_rc "SAGE's own checkout: hygiene" 0
assert_contains "SAGE's own checkout: checks SAGE itself" "$OUT" "worktree: $SAGE_SRC"$'\n'

if bash -c '[ "${BASH_VERSINFO[0]}" -ge 4 ]' 2>/dev/null; then
  mkdir -p "$APP/snapshots/images"
  echo png >"$APP/snapshots/images/new_shot.png"
  run "$APP/sage/scripts" "$APP/scripts/dev/paparazzi-diff.sh" --no-record
  assert_rc "paparazzi-diff: from inside sage/" 0
  assert_contains "paparazzi-diff: reviews the app" "$OUT" "snapshots/images/new_shot.png"
  assert_no_file "paparazzi-diff: the app's new render is cleaned up" "$APP/snapshots/images/new_shot.png"
  echo png >"$APP/snapshots/images/new_shot.png"
  run "$APP/src" "../scripts/links/paparazzi-diff.sh" --no-record
  assert_contains "paparazzi-diff: through a symlink" "$OUT" "snapshots/images/new_shot.png"
  /bin/rm -rf "$APP/snapshots" "$APP/build"

  # --repo tests
  mkdir -p "$APP/snapshots/images"
  echo png >"$APP/snapshots/images/app_shot.png"
  mkdir -p "$SAGE_SRC/snapshots/images"
  echo png >"$SAGE_SRC/snapshots/images/sage_shot.png"
  run "$TMP" "$APP/scripts/dev/paparazzi-diff.sh" --repo "$APP" --no-record
  assert_rc "paparazzi-diff --repo APP" 0
  assert_contains "paparazzi-diff --repo APP: reviews the app" "$OUT" "snapshots/images/app_shot.png"
  assert_not_contains "paparazzi-diff --repo APP: not SAGE" "$OUT" "snapshots/images/sage_shot.png"
  # --repo . from SAGE's own checkout targets SAGE (the script's sage_app_root is SAGE_SRC since
  # SAGE has no superproject).
  run "$SAGE_SRC" "$SAGE_SRC/scripts/paparazzi-diff.sh" --repo . --no-record
  assert_rc "paparazzi-diff --repo . from SAGE's own checkout" 0
  assert_contains "paparazzi-diff --repo .: acts on SAGE itself" "$OUT" "snapshots/images/sage_shot.png"
  /bin/rm -rf "$APP/snapshots" "$APP/build" "$SAGE_SRC/snapshots" "$SAGE_SRC/build"
else
  echo "skip: paparazzi-diff needs bash 4 or newer as 'bash' on PATH"
fi

# ============================================================================
# .sage/scripts.conf: the app's defaults, and flags win over them
# ============================================================================
mkdir -p "$APP/.sage"
cat >"$APP/.sage/scripts.conf" <<'EOF'
# this app's defaults for SAGE's developer scripts
WORKTREE_BRANCH_PREFIX=ticket/
WORKTREE_SUBMODULES=sage
  HYGIENE_CHECKS="stash,stray"
HYGIENE_STRAY='.scratch .tmpwork'
HYGIENE_ALL=1
EOF
g -C "$APP" add .sage/scripts.conf
g -C "$APP" commit -qm "app script defaults"
g -C "$APP" push -q origin main 2>/dev/null

WORKTREE_BASE="$WTS" run "$APP" scripts/dev/worktree-add.sh t1
assert_rc "conf add: t1" 0
WT1="$WTS/t1"
assert_eq "conf add: branch prefix from the config" "ticket/t1" "$(g -C "$WT1" rev-parse --abbrev-ref HEAD 2>/dev/null)"
assert_file "conf add: the configured submodule is populated" "$WT1/sage/scripts/worktree-add.sh"
assert_no_file "conf add: a submodule the config leaves out is not" "$WT1/other/f"
WORKTREE_BASE="$WTS" run "$APP" scripts/dev/worktree-add.sh t2 --branch-prefix x/
assert_eq "conf add: --branch-prefix wins" "x/t2" "$(g -C "$WTS/t2" rev-parse --abbrev-ref HEAD 2>/dev/null)"
WORKTREE_BASE="$WTS" WORKTREE_BRANCH_PREFIX=env/ run "$APP" scripts/dev/worktree-add.sh t3
assert_eq "conf add: the environment wins" "env/t3" "$(g -C "$WTS/t3" rev-parse --abbrev-ref HEAD 2>/dev/null)"
WORKTREE_BASE="$WTS" run "$APP" scripts/dev/worktree-add.sh t4 --submodule other
assert_file "conf add: --submodule wins" "$WTS/t4/other/f"
assert_no_file "conf add: --submodule wins, the configured one is left out" "$WTS/t4/sage/scripts/worktree-add.sh"
WORKTREE_BASE="$WTS" run "$APP" scripts/dev/worktree-add.sh t5 --repo "$APP"
assert_eq "conf add: --repo still works" "ticket/t5" "$(g -C "$WTS/t5" rev-parse --abbrev-ref HEAD 2>/dev/null)"

mkdir -p "$WT1/.scratch" "$WTS/t2/.tmpwork"
echo dirty >"$WT1/dirty"
run "$APP" scripts/dev/check-worktree-hygiene.sh
assert_rc "conf hygiene: a configured stray directory fails" 1
assert_contains "conf hygiene: HYGIENE_ALL checks every worktree" "$OUT" "worktree: $WTS/t4"
assert_contains "conf hygiene: names the first stray directory" "$OUT" "$WT1/.scratch"
assert_contains "conf hygiene: names the second stray directory" "$OUT" "$WTS/t2/.tmpwork"
assert_not_contains "conf hygiene: HYGIENE_CHECKS leaves out the clean check" "$OUT" "working tree is dirty"
run "$APP" scripts/dev/check-worktree-hygiene.sh --stray .nothing
assert_rc "conf hygiene: --stray wins" 0
run "$APP" scripts/dev/check-worktree-hygiene.sh --checks stash,clean
assert_rc "conf hygiene: --checks wins" 1
assert_contains "conf hygiene: --checks wins, the clean check runs" "$OUT" "working tree is dirty"
run "$APP" scripts/dev/check-worktree-hygiene.sh "$APP"
assert_rc "conf hygiene: a dir narrows HYGIENE_ALL to that worktree" 0
assert_not_contains "conf hygiene: only that worktree" "$OUT" "$WT1"
run "$APP" scripts/dev/check-worktree-hygiene.sh --worktree "$WT1"
assert_rc "conf hygiene: --worktree is the dir" 1
assert_contains "conf hygiene: --worktree checks that worktree" "$OUT" "$WT1/.scratch"
assert_not_contains "conf hygiene: --worktree checks only that worktree" "$OUT" "$WTS/t2"
run "$APP" scripts/dev/check-worktree-hygiene.sh --all "$APP"
assert_rc "conf hygiene: --all with a dir checks every worktree" 1
run "$APP" scripts/dev/check-worktree-hygiene.sh --repo "$APP" --all --checks stash,stray --stray .scratch
assert_rc "conf hygiene: the flags an app passes today" 1
assert_not_contains "conf hygiene: --stray replaces the configured list" "$OUT" ".tmpwork"
/bin/rm -rf "$WT1/.scratch" "$WTS/t2/.tmpwork"
run "$APP" scripts/dev/check-worktree-hygiene.sh
assert_rc "conf hygiene: passes once the strays are gone" 0

cp "$APP/.sage/scripts.conf" "$TMP/conf.good"
printf 'HYGEINE_ALL=1\n' >>"$APP/.sage/scripts.conf"
run "$APP" scripts/dev/check-worktree-hygiene.sh
assert_rc "conf: an unknown key is only a warning" 0
assert_contains "conf: names the unknown key and its line" "$ERR" "scripts.conf:7: unknown key HYGEINE_ALL"
printf 'not a setting\n' >>"$APP/.sage/scripts.conf"
run "$APP" scripts/dev/check-worktree-hygiene.sh
assert_rc "conf: a line that is not KEY=value is a usage error" 2
assert_contains "conf: says where" "$ERR" "scripts.conf:8: not KEY=value"
WORKTREE_BASE="$WTS" run "$APP" scripts/dev/worktree-add.sh t6
assert_rc "conf: worktree-add refuses a broken config" 2
assert_no_file "conf: nothing created" "$WTS/t6"
cp "$TMP/conf.good" "$APP/.sage/scripts.conf"
printf 'HYGIENE_STRAY=$(touch %s)\n' "$TMP/pwned" >>"$APP/.sage/scripts.conf"
run "$APP" scripts/dev/check-worktree-hygiene.sh
assert_no_file "conf: is read, never executed" "$TMP/pwned"
cp "$TMP/conf.good" "$APP/.sage/scripts.conf"
g -C "$APP" add .sage/scripts.conf
g -C "$APP" commit -qm "conf: restore"

# ---- trailing comments in scripts.conf -------------------------------------
printf '# comment test\nWORKTREE_BRANCH_PREFIX=ticket/ # trailing\n' >"$APP/.sage/scripts.conf"
g -C "$APP" add .sage/scripts.conf
g -C "$APP" commit -qm "conf: comment test"
WORKTREE_BASE="$WTS" run "$APP" scripts/dev/worktree-add.sh t-c1
assert_rc "conf comment: the prefix is kept, the comment is stripped" 0
assert_eq "conf comment: the branch uses the prefix without the comment" \
  "ticket/t-c1" "$(g -C "$WTS/t-c1" rev-parse --abbrev-ref HEAD 2>/dev/null)"

printf '# unquoted comment\nHYGIENE_ALL=1 # x\n' >"$APP/.sage/scripts.conf"
g -C "$APP" add .sage/scripts.conf
g -C "$APP" commit -qm "conf: unquoted comment"
# Check only the main checkout with --worktree to avoid noise from other worktrees.
run "$APP" scripts/dev/check-worktree-hygiene.sh --worktree "$APP"
assert_rc "conf comment: HYGIENE_ALL=1 # x means on, not off" 0
assert_contains "conf comment: the main checkout is checked" "$OUT" "worktree: $APP"

printf "# quoted value with comment\nWORKTREE_BRANCH_PREFIX='has-ticket/' # trailing\n" >"$APP/.sage/scripts.conf"
g -C "$APP" add .sage/scripts.conf
g -C "$APP" commit -qm "conf: single-quoted with comment"
WORKTREE_BASE="$WTS" run "$APP" scripts/dev/worktree-add.sh t-c2
assert_rc "conf comment: a single-quoted value keeps its content, trailing comment stripped" 0
assert_eq "conf comment: the branch uses the prefix" \
  "has-ticket/t-c2" "$(g -C "$WTS/t-c2" rev-parse --abbrev-ref HEAD 2>/dev/null)"

cp "$TMP/conf.good" "$APP/.sage/scripts.conf"

# ============================================================================
# a SAGE submodule that is not initialised
# ============================================================================
CLONE="$TMP/fresh clone"
g clone -q "$APP_ORIGIN" "$CLONE" 2>/dev/null
assert_no_file "missing: the clone's SAGE is not initialised" "$CLONE/sage/scripts"
for t in $TOOLS; do
  run "$CLONE/src" "../scripts/dev/$t.sh" --help
  assert_rc "missing $t: the entry point stops" 2
  assert_contains "missing $t: says which script is missing" "$ERR" "sage/scripts/$t.sh is missing"
  assert_contains "missing $t: says how to fix it" "$ERR" "run: git submodule update --init sage"
  assert_eq "missing $t: two lines, nothing else" 2 "$(printf '%s\n' "$ERR" | wc -l | tr -d ' ')"
done
# What a symlinked entry point gives instead (scripts/README.md says so): the shell's own error.
run "$CLONE" ./scripts/links/worktree-add.sh foo
assert_rc "missing via a symlink: the shell cannot run it" 127
assert_contains "missing via a symlink: the shell says so" "$ERR" "No such file or directory"

run "$CLONE" "$APP/sage/scripts/worktree-add.sh" t7 --repo "$CLONE" --dir "$WTS/t7"
assert_rc "missing: worktree-add needs the main checkout's SAGE" 1
assert_contains "missing: worktree-add says how to fix it" "$ERR" "run (in $CLONE): git submodule update --init sage"
assert_no_file "missing: worktree-add leaves nothing" "$WTS/t7"
run "$CLONE" "$APP/sage/scripts/check-worktree-hygiene.sh" --checks submodule
assert_rc "missing: hygiene warns" 0
assert_contains "missing: hygiene says so" "$OUT" "submodule sage not initialised"
assert_contains "missing: hygiene says how to fix it" "$OUT" "run (in $CLONE): git submodule update --init sage"

echo "bash ${BASH_VERSION}: $PASSED passed, $FAILED failed"
[ "$FAILED" -eq 0 ]
