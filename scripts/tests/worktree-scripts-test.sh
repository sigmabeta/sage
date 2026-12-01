#!/usr/bin/env bash
#
# worktree-scripts-test.sh — tests for scripts/worktree-add.sh, worktree-rm.sh and
# check-worktree-hygiene.sh, against REAL git repositories built in a throwaway directory: a
# main checkout (its path has a space in it) with one real submodule, a bare upstream for each, and
# linked worktrees made from them. No network, no device, no build.
#
# Everything destructive stays inside the mktemp directory, with a throwaway HOME and no global git
# config. A stub `rm` (as in verify-lib-test.sh) records every call and only really deletes inside
# that directory; a stub `git` records every call and can be told to fail one kind of call, which
# stands in for a git that refuses to remove a worktree that contains a submodule.
#
# Runs under /bin/bash (macOS: 3.2) and bash 5, on macOS and Linux.
#
# Usage: /bin/bash scripts/tests/worktree-scripts-test.sh
#        WORKTREE_SCRIPTS_UNDER_TEST=<dir> ...   run against another copy of the scripts (a directory
#                                                holding the three scripts and worktree-lib.sh); used
#                                                to show the regression tests catch the old behaviour
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SCRIPTS="${WORKTREE_SCRIPTS_UNDER_TEST:-$(cd "$HERE/.." && pwd)}"
REPO_SCRIPTS="$(cd "$HERE/.." && pwd)"
ADD="$SCRIPTS/worktree-add.sh"
RM="$SCRIPTS/worktree-rm.sh"
HYGIENE="$SCRIPTS/check-worktree-hygiene.sh"

TMP_LOGICAL="$(mktemp -d)"
TMP="$(cd "$TMP_LOGICAL" && pwd -P)"   # physical: /var/folders is a symlink on macOS
trap '/bin/rm -rf "$TMP_LOGICAL"' EXIT
export HOME="$TMP/home"                # a throwaway HOME: nothing below may touch the real one
mkdir -p "$HOME"
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@example.invalid GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@example.invalid
unset GIT_DIR GIT_WORK_TREE GIT_INDEX_FILE

PASSED=0
FAILED=0
ok() { PASSED=$((PASSED + 1)); }
bad() { FAILED=$((FAILED + 1)); echo "FAIL: $*" >&2; }
assert_eq() { if [ "$2" = "$3" ]; then ok; else bad "$1: expected '$2', got '$3'"; fi; }
assert_ne() { if [ "$2" != "$3" ]; then ok; else bad "$1: expected something other than '$2'"; fi; }
assert_contains() { case "$2" in *"$3"*) ok ;; *) bad "$1: expected to contain '$3' in:"$'\n'"$2" ;; esac; }
assert_not_contains() { case "$2" in *"$3"*) bad "$1: expected NOT to contain '$3' in:"$'\n'"$2" ;; *) ok ;; esac; }
assert_file() { if [ -e "$2" ]; then ok; else bad "$1: missing $2"; fi; }
assert_no_file() { if [ -e "$2" ] || [ -L "$2" ]; then bad "$1: unexpected $2"; else ok; fi; }
assert_rc() { assert_eq "$1: exit code" "$2" "$RC"; }

for s in "$ADD" "$RM" "$HYGIENE"; do
  if [ ! -f "$s" ]; then echo "FAIL: script not found: $s" >&2; FAILED=$((FAILED + 1)); fi
done

# ---- stubs -----------------------------------------------------------------
REAL_GIT="$(command -v git)"
BIN="$TMP/bin"
export STUB_DIR="$TMP/stub" STUB_RM_SAFE="$TMP" STUB_REAL_GIT="$REAL_GIT"
mkdir -p "$BIN" "$STUB_DIR"
cp "$HERE/stubs/rm" "$HERE/stubs/git" "$BIN/"
chmod +x "$BIN/rm" "$BIN/git"
PATH="$BIN:$PATH"
export PATH

# g: the real git, for building fixtures (not recorded, never stubbed).
g() { "$REAL_GIT" -c protocol.file.allow=always -c init.defaultBranch=main -c advice.defaultBranchName=false "$@"; }

# ---- fixture ---------------------------------------------------------------
# fixture NAME: a main checkout "$C/main app" (a space in the path) with the submodule `lib`, the
# upstream of each as a bare repository, and two branches: `main` pins the newer submodule commit
# (PINB), `old` pins the older one (PINA).
fixture() {
  C="$TMP/$1"
  MAIN="$C/main app"
  UP="$C/up.git"
  ORIGIN="$C/origin.git"
  BASE="$C/work trees"
  mkdir -p "$C"
  g init -q --bare "$UP" 2>/dev/null
  g init -q --bare "$ORIGIN" 2>/dev/null
  g -C "$UP" symbolic-ref HEAD refs/heads/main
  g -C "$ORIGIN" symbolic-ref HEAD refs/heads/main
  g init -q "$C/upw" 2>/dev/null
  g -C "$C/upw" symbolic-ref HEAD refs/heads/main
  echo a >"$C/upw/f"
  g -C "$C/upw" add f
  g -C "$C/upw" commit -qm A
  PINA="$(g -C "$C/upw" rev-parse HEAD)"
  g -C "$C/upw" remote add origin "$UP"
  g -C "$C/upw" push -q origin main 2>/dev/null
  g init -q "$MAIN" 2>/dev/null
  g -C "$MAIN" symbolic-ref HEAD refs/heads/main
  g -C "$MAIN" remote add origin "$ORIGIN"
  echo "local.properties" >"$MAIN/.gitignore"
  echo s >"$MAIN/app.txt"
  g -C "$MAIN" add .gitignore app.txt
  g -C "$MAIN" submodule add -q "$UP" lib 2>/dev/null
  g -C "$MAIN" commit -qm "pin A"
  g -C "$MAIN" branch old
  echo b >"$C/upw/f"
  g -C "$C/upw" commit -qam B
  g -C "$C/upw" push -q origin main 2>/dev/null
  PINB="$(g -C "$C/upw" rev-parse HEAD)"
  g -C "$MAIN/lib" fetch -q origin
  g -C "$MAIN/lib" checkout -q "$PINB"
  g -C "$MAIN" add lib
  g -C "$MAIN" commit -qm "pin B"
  g -C "$MAIN" push -q -u origin main old 2>/dev/null
  echo "sdk.dir=/somewhere" >"$MAIN/local.properties"
  : >"$STUB_DIR/git.log"
  : >"$STUB_DIR/rm.log"
}

# mkwt NAME [BRANCH]: a linked worktree "$BASE/NAME" made with plain git, submodule populated.
mkwt() {
  WT="$BASE/$1"
  mkdir -p "$BASE"
  g -C "$MAIN" worktree add -q -b "${2:-wt-$1}" "$WT" 2>/dev/null
  g -C "$WT" submodule update -q --init 2>/dev/null
}

# run DIR SCRIPT [args...]: runs the script from DIR; sets RC, OUT, ERR; resets the stub logs.
run() {
  local dir="$1" script="$2"
  shift 2
  : >"$STUB_DIR/git.log"
  : >"$STUB_DIR/rm.log"
  /bin/rm -f "$STUB_DIR/hook.done"
  (cd "$dir" && /bin/bash "$script" "$@") >"$TMP/out" 2>"$TMP/err"
  RC=$?
  OUT="$(cat "$TMP/out")"
  ERR="$(cat "$TMP/err")"
  ALL="$OUT"$'\n'"$ERR"
}

wt_list() { g -C "$MAIN" worktree list --porcelain | grep -c '^worktree '; }

# The main checkout's submodule must be exactly as it was: initialised, its config in the shared
# .git/config present, its files intact and at the pinned commit, nothing modified.
main_intact() {
  local what="$1"
  assert_eq "$what: main submodule status is initialised and at the pin" " " "$(g -C "$MAIN" submodule status | cut -c1)"
  assert_eq "$what: main submodule url config present" "$UP" "$(g -C "$MAIN" config submodule.lib.url)"
  assert_eq "$what: main submodule active config present" "true" "$(g -C "$MAIN" config submodule.lib.active)"
  assert_eq "$what: main submodule files intact" "b" "$(cat "$MAIN/lib/f" 2>/dev/null)"
  assert_eq "$what: main submodule at the pinned commit" "$PINB" "$(g -C "$MAIN/lib" rev-parse HEAD 2>/dev/null)"
  assert_eq "$what: main checkout clean" "" "$(g -C "$MAIN" status --porcelain)"
  assert_file "$what: main submodule git dir kept" "$MAIN/.git/modules/lib/HEAD"
}

no_deinit() { # what: no git call recorded this run mentions the submodule being deinitialised
  assert_not_contains "$1: never deinitialises a submodule" "$(cat "$STUB_DIR/git.log")" "dei""nit"
}

# ============================================================================
# worktree-add
# ============================================================================
fixture add
cp "$MAIN/.git/config" "$TMP/main-config.before"
WORKTREE_BASE="$BASE" run "$MAIN" "$ADD" feat1
assert_rc "add: from the main checkout" 0
WT="$BASE/feat1"
assert_file "add: worktree created" "$WT/app.txt"
assert_eq "add: default branch is worktree/<name>" "worktree/feat1" "$(g -C "$WT" rev-parse --abbrev-ref HEAD)"
assert_eq "add: local.properties copied" "sdk.dir=/somewhere" "$(cat "$WT/local.properties" 2>/dev/null)"
assert_eq "add: submodule at the pinned commit" "$PINB" "$(g -C "$WT/lib" rev-parse HEAD 2>/dev/null)"
assert_eq "add: submodule file checked out" "b" "$(cat "$WT/lib/f" 2>/dev/null)"
assert_eq "add: submodule status is initialised" " " "$(g -C "$WT" submodule status | cut -c1)"
assert_eq "add: submodule has the real remote" "$UP" "$(g -C "$WT/lib" config remote.origin.url)"
GD="$(g -C "$WT" rev-parse --absolute-git-dir)"
assert_contains "add: submodule borrows the main checkout's objects" "$(cat "$GD/modules/lib/objects/info/alternates" 2>/dev/null)" "$MAIN/.git/modules/lib/objects"
assert_eq "add: shared git config untouched" "" "$(diff "$TMP/main-config.before" "$MAIN/.git/config" 2>&1)"
assert_eq "add: worktree is clean" "" "$(g -C "$WT" status --porcelain)"
main_intact "add"
no_deinit "add"

# a base ref: the submodule is at the commit THAT ref pins, not the main checkout's
WORKTREE_BASE="$BASE" run "$MAIN" "$ADD" oldie old
assert_rc "add old: base ref" 0
assert_eq "add old: submodule at the commit the base ref pins" "$PINA" "$(g -C "$BASE/oldie/lib" rev-parse HEAD 2>/dev/null)"
assert_eq "add old: file content of the older commit" "a" "$(cat "$BASE/oldie/lib/f" 2>/dev/null)"
main_intact "add old"

# parameters an app's wrapper sets: branch prefix, explicit branch, explicit dir, extra copied file
echo "extra" >"$MAIN/extra.cfg"
WORKTREE_BASE="$BASE" run "$MAIN" "$ADD" t7 --branch-prefix ticket/ --copy extra.cfg
assert_rc "add: branch prefix" 0
assert_eq "add: branch prefix applied" "ticket/t7" "$(g -C "$BASE/t7" rev-parse --abbrev-ref HEAD)"
assert_eq "add: extra file copied" "extra" "$(cat "$BASE/t7/extra.cfg" 2>/dev/null)"
assert_eq "add: default file still copied" "sdk.dir=/somewhere" "$(cat "$BASE/t7/local.properties" 2>/dev/null)"
WORKTREE_BASE="$BASE" WORKTREE_BRANCH_PREFIX=chore/ run "$MAIN" "$ADD" t8
assert_eq "add: branch prefix from the environment" "chore/t8" "$(g -C "$BASE/t8" rev-parse --abbrev-ref HEAD 2>/dev/null)"
run "$MAIN" "$ADD" t9 --branch my-branch --dir "$C/elsewhere dir/t9"
assert_rc "add: explicit branch and dir" 0
assert_eq "add: explicit branch" "my-branch" "$(g -C "$C/elsewhere dir/t9" rev-parse --abbrev-ref HEAD)"
assert_file "add: explicit dir" "$C/elsewhere dir/t9/lib/f"

# the default directory is a sibling of the main checkout
run "$MAIN" "$ADD" sib
assert_rc "add: default dir" 0
assert_file "add: default dir is <main>-worktrees/<name>" "$MAIN-worktrees/sib/app.txt"

# --no-submodule leaves the submodule uninitialised and creates no git dir for it
WORKTREE_BASE="$BASE" run "$MAIN" "$ADD" nosub --no-submodule
assert_rc "add: --no-submodule" 0
assert_no_file "add: --no-submodule leaves the submodule empty" "$BASE/nosub/lib/f"

# a missing local.properties is a warning, not a failure
/bin/rm -f "$MAIN/local.properties"
WORKTREE_BASE="$BASE" run "$MAIN" "$ADD" noprops
assert_rc "add: no local.properties" 0
assert_contains "add: warns about local.properties" "$ERR" "local.properties"
echo "sdk.dir=/somewhere" >"$MAIN/local.properties"

# run from inside a linked worktree: the main checkout's properties and submodule are used
WORKTREE_BASE="$BASE" run "$BASE/feat1" "$ADD" from-wt
assert_rc "add: from inside a linked worktree" 0
assert_eq "add: from a linked worktree, properties copied" "sdk.dir=/somewhere" "$(cat "$BASE/from-wt/local.properties" 2>/dev/null)"
assert_eq "add: from a linked worktree, submodule at the pin" "$PINB" "$(g -C "$BASE/from-wt/lib" rev-parse HEAD 2>/dev/null)"
assert_contains "add: from a linked worktree, objects from the main checkout" "$(cat "$(g -C "$BASE/from-wt" rev-parse --absolute-git-dir)/modules/lib/objects/info/alternates" 2>/dev/null)" "$MAIN/.git/modules/lib/objects"

# a symlinked base directory
mkdir -p "$C/real base"
ln -s "$C/real base" "$C/linked base"
WORKTREE_BASE="$C/linked base" run "$MAIN" "$ADD" viasym
assert_rc "add: symlinked base" 0
assert_file "add: symlinked base used" "$C/real base/viasym/lib/f"

# an existing path is never reused
mkdir -p "$BASE/taken"
echo keep >"$BASE/taken/keep"
WORKTREE_BASE="$BASE" run "$MAIN" "$ADD" taken
assert_rc "add: existing path" 2
assert_eq "add: existing path untouched" "keep" "$(cat "$BASE/taken/keep")"
assert_eq "add: existing path creates no branch" "" "$(g -C "$MAIN" branch --list worktree/taken)"

# a branch that already exists is checked out, and is still there after a later failure
g -C "$MAIN" branch pre-existing
WORKTREE_BASE="$BASE" run "$MAIN" "$ADD" usepre --branch pre-existing
assert_rc "add: existing branch" 0
assert_eq "add: existing branch checked out" "pre-existing" "$(g -C "$BASE/usepre" rev-parse --abbrev-ref HEAD)"

# ---- failure leaves nothing behind -----------------------------------------
fixture addfail
g -C "$MAIN/lib" remote set-url origin "$C/does-not-exist.git"
cp "$MAIN/.git/config" "$TMP/main-config.before"
WORKTREE_BASE="$C/fresh base/deeper" run "$MAIN" "$ADD" doomed
assert_ne "add failure: exits non-zero" "0" "$RC"
assert_no_file "add failure: no worktree directory" "$C/fresh base/deeper/doomed"
assert_no_file "add failure: no directories it created are left" "$C/fresh base"
assert_eq "add failure: no worktree registered" "1" "$(wt_list)"
assert_eq "add failure: no registration left in the git dir" "" "$(ls "$MAIN/.git/worktrees" 2>/dev/null)"
assert_eq "add failure: the branch it created is gone" "" "$(g -C "$MAIN" branch --list worktree/doomed)"
assert_eq "add failure: shared git config untouched" "" "$(diff "$TMP/main-config.before" "$MAIN/.git/config" 2>&1)"
g -C "$MAIN" branch keep-me
WORKTREE_BASE="$BASE" run "$MAIN" "$ADD" doomed2 --branch keep-me
assert_ne "add failure: with an existing branch exits non-zero" "0" "$RC"
assert_eq "add failure: an existing branch is not deleted" "keep-me" "$(g -C "$MAIN" branch --list keep-me | tr -d ' *')"
assert_no_file "add failure: existing-branch case leaves no directory" "$BASE/doomed2"
# a worktree directory that existed before (empty parent) is left; only what was created is removed
mkdir -p "$C/pre base"
WORKTREE_BASE="$C/pre base" run "$MAIN" "$ADD" doomed3
assert_ne "add failure: third" "0" "$RC"
assert_file "add failure: a base directory that existed stays" "$C/pre base"
assert_no_file "add failure: but not the worktree in it" "$C/pre base/doomed3"
# a submodule the main checkout has not initialised cannot be borrowed from
fixture addbare
/bin/rm -rf "$MAIN/lib/.git" "$MAIN/lib/f"   # the main checkout's submodule is no longer checked out
WORKTREE_BASE="$BASE" run "$MAIN" "$ADD" noref
assert_ne "add: main submodule not initialised fails" "0" "$RC"
assert_contains "add: says to initialise it in the main checkout" "$ALL" "main checkout"
assert_no_file "add: nothing left for an uninitialised main submodule" "$BASE/noref"

# ---- a lost race or a concurrent add must not cost anyone else their work ----
# Another add puts its worktree under the same new base directory while this one is running, then
# this one fails: only this one's own directory goes, and the base directory stays with its tenant.
fixture addrace
STUB_GIT_FAIL=" clone " STUB_GIT_HOOK="\"\$STUB_REAL_GIT\" -C \"$MAIN\" worktree add -q -b second-wt \"$C/shared base/second\"" \
  WORKTREE_BASE="$C/shared base" run "$MAIN" "$ADD" first
assert_ne "add race: the failing add exits non-zero" "0" "$RC"
assert_file "add race: the other add's worktree survives" "$C/shared base/second/app.txt"
assert_eq "add race: the other add's worktree is still registered" "2" "$(wt_list)"
assert_no_file "add race: the failing add's own directory is gone" "$C/shared base/first"
assert_eq "add race: the failing add's branch is gone" "" "$(g -C "$MAIN" branch --list worktree/first)"
assert_eq "add race: the other add's branch is kept" "second-wt" "$(g -C "$MAIN" branch --list second-wt | tr -d " *+")"
assert_eq "add race: the other worktree is healthy" "" "$(g -C "$C/shared base/second" status --porcelain)"

# the branch is created by someone else between the check and `git worktree add -b`: it is not ours to delete
fixture addbranchrace
STUB_GIT_FAIL="worktree add" STUB_GIT_HOOK="\"\$STUB_REAL_GIT\" -C \"$MAIN\" branch racey old" \
  WORKTREE_BASE="$BASE" run "$MAIN" "$ADD" racey --branch racey
assert_ne "add branch race: exits non-zero" "0" "$RC"
assert_eq "add branch race: a branch someone else created is not deleted" "racey" "$(g -C "$MAIN" branch --list racey | tr -d ' *')"
# the branch this run created has since moved: it is not deleted either
fixture addbranchmoved
STUB_GIT_FAIL=" clone " STUB_GIT_HOOK="\"\$STUB_REAL_GIT\" -C \"$MAIN\" update-ref refs/heads/worktree/moved \"$(g -C "$MAIN" rev-parse old)\"" \
  WORKTREE_BASE="$BASE" run "$MAIN" "$ADD" moved
assert_ne "add branch moved: exits non-zero" "0" "$RC"
assert_eq "add branch moved: a branch that no longer points at the base is not deleted" "worktree/moved" "$(g -C "$MAIN" branch --list worktree/moved | tr -d ' *')"
assert_no_file "add branch moved: the directory is gone" "$BASE/moved"

# ---- `git worktree add` itself failing part-way ------------------------------------------------
# A post-checkout hook that fails leaves git's directory, registration and branch behind.
fixture addpartial
printf '#!/bin/sh\nexit 1\n' >"$MAIN/.git/hooks/post-checkout"
chmod +x "$MAIN/.git/hooks/post-checkout"
WORKTREE_BASE="$C/fresh base" run "$MAIN" "$ADD" hooked
assert_ne "add hook failure: exits non-zero" "0" "$RC"
assert_no_file "add hook failure: no directory" "$C/fresh base"
assert_eq "add hook failure: no registration" "" "$(ls "$MAIN/.git/worktrees" 2>/dev/null)"
assert_eq "add hook failure: no branch" "" "$(g -C "$MAIN" branch --list worktree/hooked)"
g -C "$MAIN" branch kept-branch
WORKTREE_BASE="$BASE" run "$MAIN" "$ADD" hooked2 --branch kept-branch
assert_ne "add hook failure, existing branch: exits non-zero" "0" "$RC"
assert_no_file "add hook failure, existing branch: no directory" "$BASE/hooked2"
assert_eq "add hook failure, existing branch: no registration" "" "$(ls "$MAIN/.git/worktrees" 2>/dev/null)"
assert_eq "add hook failure: an existing branch is kept" "kept-branch" "$(g -C "$MAIN" branch --list kept-branch | tr -d ' *')"
# the same hook, which also locks the worktree: a locked worktree is never removed
printf '#!/bin/sh\n"%s" worktree lock "$PWD"\nexit 1\n' "$REAL_GIT" >"$MAIN/.git/hooks/post-checkout"
WORKTREE_BASE="$BASE" run "$MAIN" "$ADD" hooklocked
assert_ne "add hook failure, locked: exits non-zero" "0" "$RC"
assert_file "add hook failure, locked: the directory is kept" "$BASE/hooklocked/app.txt"
assert_contains "add hook failure, locked: says so" "$ERR" "locked"
assert_eq "add hook failure, locked: still registered" "2" "$(wt_list)"

# a filter that fails during the checkout: git takes back the directory, but not the branch
fixture addfilter
echo "app.txt filter=broken" >"$MAIN/.git/info/attributes"
g -C "$MAIN" config filter.broken.smudge false
g -C "$MAIN" config filter.broken.clean cat
g -C "$MAIN" config filter.broken.required true
WORKTREE_BASE="$BASE" run "$MAIN" "$ADD" smudged
assert_ne "add filter failure: exits non-zero" "0" "$RC"
assert_no_file "add filter failure: no directory" "$BASE/smudged"
assert_eq "add filter failure: no registration" "" "$(ls "$MAIN/.git/worktrees" 2>/dev/null)"
assert_eq "add filter failure: no branch" "" "$(g -C "$MAIN" branch --list worktree/smudged)"

# someone else creates the branch at the very commit this run starts from: it is still not ours to delete
fixture addbranchsame
STUB_GIT_FAIL="worktree add" STUB_GIT_HOOK="\"\$STUB_REAL_GIT\" -C \"$MAIN\" branch same main" \
  WORKTREE_BASE="$BASE" run "$MAIN" "$ADD" same --branch same
assert_ne "add branch race, same commit: exits non-zero" "0" "$RC"
assert_eq "add branch race, same commit: the other's branch is kept" "same" "$(g -C "$MAIN" branch --list same | tr -d ' *')"
# it appears after the checkout: the add fails rather than taking it over
printf '#!/bin/sh\n"%s" branch late old\n' "$REAL_GIT" >"$MAIN/.git/hooks/post-checkout"
chmod +x "$MAIN/.git/hooks/post-checkout"
WORKTREE_BASE="$BASE" run "$MAIN" "$ADD" late --branch late
assert_ne "add branch appears late: exits non-zero" "0" "$RC"
assert_eq "add branch appears late: it is untouched" "$(g -C "$MAIN" rev-parse old)" "$(g -C "$MAIN" rev-parse late)"
assert_no_file "add branch appears late: no directory" "$BASE/late"
run "$MAIN" "$ADD" badname --branch "not a branch"
assert_rc "add: an invalid branch name is a usage error" 2

# A failing add must not unregister a worktree whose directory is only missing for now (a disk that
# is not mounted): its admin dir holds its HEAD, its index and its submodules' git dirs.
fixture addkeepsothers
mkwt away
AWAY="$WT"
AWAYGIT="$(g -C "$WT" rev-parse --absolute-git-dir)"
mv "$AWAY" "$AWAY.unmounted"
STUB_GIT_FAIL=" clone " WORKTREE_BASE="$BASE" run "$MAIN" "$ADD" doomed
assert_ne "add keeps others: exits non-zero" "0" "$RC"
assert_file "add keeps others: the missing worktree's git dir is kept" "$AWAYGIT/HEAD"
assert_eq "add keeps others: only the missing worktree is still registered" "2" "$(wt_list)"
mv "$AWAY.unmounted" "$AWAY"
assert_eq "add keeps others: it works once it is back" "" "$(g -C "$AWAY" status --porcelain)"

# ============================================================================
# worktree-rm
# ============================================================================
fixture rm
mkwt one
WT1="$WT"
mkwt two
WT2="$WT"
echo keep >"$WT2/keepfile-in-two"
g -C "$WT2" add keepfile-in-two
g -C "$WT2" commit -qm "two work"
g -C "$WT2" push -q origin wt-two 2>/dev/null
run "$MAIN" "$RM" "$WT1"
assert_rc "rm: removes a clean linked worktree" 0
assert_no_file "rm: directory gone" "$WT1"
assert_eq "rm: worktree unregistered (main and two remain)" "2" "$(wt_list)"
assert_eq "rm: branch kept" "wt-one" "$(g -C "$MAIN" branch --list wt-one | tr -d ' *')"
main_intact "rm one of two"
assert_eq "rm: the other worktree's submodule is intact" "b" "$(cat "$WT2/lib/f" 2>/dev/null)"
assert_eq "rm: the other worktree is intact" "keep" "$(cat "$WT2/keepfile-in-two")"
assert_eq "rm: the other worktree's submodule status" " " "$(g -C "$WT2" submodule status | cut -c1)"
no_deinit "rm"

# REGRESSION: when the first removal attempt fails, the fallback must not deinitialise anything.
# The shared config is common to every linked worktree and the main checkout, so doing it from a
# linked worktree strips the main checkout's submodule too.
fixture rmfallback
mkwt one
STUB_GIT_FAIL="worktree remove" run "$MAIN" "$RM" "$WT"
assert_rc "rm fallback: still removes" 0
assert_no_file "rm fallback: directory gone" "$WT"
assert_eq "rm fallback: worktree unregistered" "1" "$(wt_list)"
main_intact "rm fallback after a failed git worktree remove"
no_deinit "rm fallback"
assert_not_contains "rm fallback: git was asked to remove first" "$(cat "$STUB_DIR/git.log")" "dei""nit"

# two linked worktrees: remove both in one call, then each alone
fixture rm2
mkwt a
WA="$WT"
mkwt b
WB="$WT"
run "$MAIN" "$RM" "$WA" "$WB"
assert_rc "rm: two paths" 0
assert_no_file "rm: first of two gone" "$WA"
assert_no_file "rm: second of two gone" "$WB"
main_intact "rm two paths"

# ---- refusals ----------------------------------------------------------------
fixture rmrefuse
mkwt keep
WK="$WT"
run "$WK" "$RM" "$MAIN"
assert_rc "rm refuse: main checkout from a linked worktree" 1
assert_contains "rm refuse: says why" "$ALL" "main checkout"
run "$C" "$RM" "$MAIN"
assert_rc "rm refuse: main checkout from elsewhere" 1
run "$MAIN" "$RM" "$MAIN" --force
assert_rc "rm refuse: main checkout even with --force" 1
run "$MAIN" "$RM" .
assert_rc "rm refuse: main checkout as ." 1
run "$MAIN/lib" "$RM" ..
assert_rc "rm refuse: main checkout as .. from inside" 1
assert_eq "rm refuse: nothing deleted for the main checkout" "" "$(cat "$STUB_DIR/rm.log")"
assert_file "rm refuse: main checkout still there" "$MAIN/app.txt"
main_intact "rm refuse main"

run "$WK" "$RM" "$WK"
assert_rc "rm refuse: the current directory's worktree" 1
assert_contains "rm refuse: says why" "$ALL" "current directory"
run "$WK" "$RM" .
assert_rc "rm refuse: the current directory as ." 1
run "$WK/lib" "$RM" "$WK"
assert_rc "rm refuse: a subdirectory of it" 1
run "$WK" "$RM" "$WK" --force
assert_rc "rm refuse: the current directory's worktree even with --force" 1
assert_file "rm refuse: current worktree kept" "$WK/app.txt"
assert_eq "rm refuse: nothing deleted for the current worktree" "" "$(cat "$STUB_DIR/rm.log")"

# not a linked worktree
mkdir -p "$C/plain dir/sub"
echo precious >"$C/plain dir/file"
run "$MAIN" "$RM" "$C/plain dir"
assert_rc "rm refuse: a plain directory" 1
assert_contains "rm refuse: says it is not a linked worktree" "$ALL" "not a linked worktree"
run "$MAIN" "$RM" "$C/plain dir" --force
assert_rc "rm refuse: a plain directory even with --force" 1
assert_eq "rm refuse: plain directory intact" "precious" "$(cat "$C/plain dir/file")"
run "$MAIN" "$RM" "$WK/lib"
assert_rc "rm refuse: a directory inside a worktree" 1
assert_contains "rm refuse: inside a worktree says not a linked worktree" "$ALL" "not a linked worktree"
run "$MAIN" "$RM" "$MAIN/lib"
assert_rc "rm refuse: the main checkout's submodule" 1
g init -q "$C/other repo" 2>/dev/null
run "$MAIN" "$RM" "$C/other repo" --force
assert_rc "rm refuse: a different repository" 1
assert_file "rm refuse: different repository intact" "$C/other repo/.git/HEAD"
run "$MAIN" "$RM" "$C/nonexistent"
assert_rc "rm refuse: a path that does not exist" 1
assert_eq "rm refuse: nothing deleted for any of the above" "" "$(cat "$STUB_DIR/rm.log")"
run "$C" "$RM"
assert_rc "rm: no arguments is a usage error" 2
run "$C" "$RM" --bogus
assert_rc "rm: an unknown option is a usage error" 2
run "$C" "$RM" --help
assert_rc "rm: --help" 0
assert_contains "rm: --help describes usage" "$OUT" "Usage"

# symlinks
ln -s "$WK" "$C/link to wt"
ln -s "$MAIN" "$C/link to main"
ln -s "$C/plain dir" "$C/link to plain"
run "$C" "$RM" "$C/link to main"
assert_rc "rm refuse: a symlink to the main checkout" 1
run "$C" "$RM" "$C/link to plain"
assert_rc "rm refuse: a symlink to a plain directory" 1
assert_file "rm refuse: the symlink's target intact" "$C/plain dir/file"
run "$C" "$RM" "$C/link to wt" --force
assert_rc "rm: a symlink to a linked worktree removes the worktree" 0
assert_no_file "rm: real worktree removed through the symlink" "$WK"
assert_eq "rm: worktree unregistered after removal through a symlink" "1" "$(wt_list)"
main_intact "rm via symlink"
/bin/rm -f "$C/link to wt" "$C/link to main" "$C/link to plain"
# a worktree reached through a symlinked parent directory
mkwt viaparent
ln -s "$BASE" "$C/base link"
run "$C" "$RM" "$C/base link/viaparent"
assert_rc "rm: a worktree under a symlinked directory" 0
assert_no_file "rm: removed under a symlinked directory" "$WT"
/bin/rm -f "$C/base link"
# cwd given through a symlink is still recognised
mkwt cwdlink
ln -s "$WT" "$C/cwd link"
run "$C/cwd link" "$RM" "$WT"
assert_rc "rm refuse: current directory entered through a symlink" 1
assert_file "rm refuse: kept" "$WT/app.txt"
/bin/rm -f "$C/cwd link"
g -C "$MAIN" worktree remove --force "$WT"

# dirty, untracked, unpushed
fixture rmdirty
mkwt d
echo changed >>"$WT/app.txt"
run "$MAIN" "$RM" "$WT"
assert_rc "rm refuse: tracked changes" 1
assert_contains "rm refuse: tracked changes, says why" "$ALL" "uncommitted"
assert_file "rm refuse: tracked changes kept" "$WT/app.txt"
assert_eq "rm refuse: nothing deleted for tracked changes" "" "$(cat "$STUB_DIR/rm.log")"
g -C "$WT" checkout -q -- app.txt
echo new >"$WT/untracked.txt"
run "$MAIN" "$RM" "$WT"
assert_rc "rm refuse: untracked files" 1
assert_contains "rm refuse: untracked, says why" "$ALL" "untracked"
assert_file "rm refuse: untracked file kept" "$WT/untracked.txt"
/bin/rm -f "$WT/untracked.txt"
echo staged >"$WT/staged.txt"
g -C "$WT" add staged.txt
run "$MAIN" "$RM" "$WT"
assert_rc "rm refuse: staged changes" 1
g -C "$WT" reset -q staged.txt
/bin/rm -f "$WT/staged.txt"
echo "sdk.dir=/ignored" >"$WT/local.properties"
echo x >"$WT/lib/untracked-in-sub"
run "$MAIN" "$RM" "$WT"
assert_rc "rm refuse: untracked file inside the submodule" 1
assert_file "rm refuse: submodule file kept" "$WT/lib/untracked-in-sub"
/bin/rm -f "$WT/lib/untracked-in-sub"
run "$MAIN" "$RM" "$WT"
assert_rc "rm: ignored files (local.properties) do not block removal" 0
assert_no_file "rm: removed with ignored files" "$WT"
main_intact "rm ignored files"

fixture rmunpushed
mkwt u
echo work >"$WT/work.txt"
g -C "$WT" add work.txt
g -C "$WT" commit -qm work
run "$MAIN" "$RM" "$WT"
assert_rc "rm refuse: a commit that is neither pushed nor merged" 1
assert_contains "rm refuse: unpushed, says why" "$ALL" "unpushed"
assert_file "rm refuse: unpushed work kept" "$WT/work.txt"
assert_eq "rm refuse: nothing deleted for unpushed work" "" "$(cat "$STUB_DIR/rm.log")"
run "$MAIN" "$RM" "$WT" --force
assert_rc "rm: --force removes unpushed work" 0
assert_no_file "rm: --force removed it" "$WT"
main_intact "rm force"

fixture rmpushed
mkwt p
echo work >"$WT/work.txt"
g -C "$WT" add work.txt
g -C "$WT" commit -qm work
g -C "$WT" push -q origin wt-p 2>/dev/null
run "$MAIN" "$RM" "$WT"
assert_rc "rm: a pushed commit is safe" 0
assert_no_file "rm: pushed worktree removed" "$WT"

fixture rmmerged
mkwt m
echo work >"$WT/work.txt"
g -C "$WT" add work.txt
g -C "$WT" commit -qm work
g -C "$MAIN" merge -q wt-m 2>/dev/null
run "$MAIN" "$RM" "$WT"
assert_rc "rm: a commit merged into another local branch is safe" 0
assert_no_file "rm: merged worktree removed" "$WT"

fixture rmdetached
mkwt det
g -C "$WT" checkout -q --detach
echo work >"$WT/work.txt"
g -C "$WT" add work.txt
g -C "$WT" commit -qm work
run "$MAIN" "$RM" "$WT"
assert_rc "rm refuse: a commit only on a detached HEAD" 1
assert_file "rm refuse: detached work kept" "$WT/work.txt"

# the submodule's own commits: the super repository is clean and pushed, the submodule's are not
fixture rmsub
mkwt s
g -C "$WT/lib" commit -q --allow-empty -m "local sub work"
g -C "$WT" add lib
g -C "$WT" commit -qm "pin local sub work"
g -C "$WT" push -q origin wt-s 2>/dev/null
run "$MAIN" "$RM" "$WT"
assert_rc "rm refuse: submodule commits that no remote has" 1
assert_contains "rm refuse: names the submodule" "$ALL" "lib"
assert_file "rm refuse: kept" "$WT/lib/f"
run "$MAIN" "$RM" "$WT" --force
assert_rc "rm: --force discards them" 0
assert_no_file "rm: --force removed the submodule's worktree" "$WT"
main_intact "rm submodule commits, force"

# a locked worktree is never removed, with or without --force
fixture rmlock
mkwt l
g -C "$MAIN" worktree lock "$WT"
run "$MAIN" "$RM" "$WT" --force
assert_rc "rm refuse: a locked worktree, even with --force" 1
assert_contains "rm refuse: says it is locked" "$ALL" "locked"
assert_file "rm refuse: locked worktree kept" "$WT/app.txt"
g -C "$MAIN" worktree unlock "$WT"

# ---- fail closed: a git error while checking is a refusal, never "clean" ---------------------
fixture rmfailclosed
mkwt fc
for failing in "status --porcelain" "rev-list" "ls-files" "stash list" "worktree list"; do
  mkwt "fc-$(printf %s "$failing" | tr -c a-z _)"
  STUB_GIT_FAIL="$failing" run "$MAIN" "$RM" "$WT"
  assert_rc "rm fail closed: git '$failing' failing" 1
  assert_file "rm fail closed: '$failing' failing leaves the worktree" "$WT/app.txt"
  assert_eq "rm fail closed: '$failing' failing deletes nothing" "" "$(cat "$STUB_DIR/rm.log")"
done
STUB_GIT_FAIL="status --porcelain" run "$MAIN" "$RM" "$WT"
assert_contains "rm fail closed: says what could not be checked" "$ALL" "could not check"
assert_contains "rm fail closed: names the way out" "$ALL" "--force"
run "$MAIN" "$RM" "$WT"
assert_rc "rm fail closed: the worktree is removable once git works" 0

# ---- worktrees and repositories nested inside the target -----------------------------------
fixture rmnested
mkwt outer
OUTER="$WT"
echo ".worktrees/" >>"$MAIN/.git/info/exclude"
g -C "$MAIN" worktree add -q -b inner-wt "$OUTER/.worktrees/inner" 2>/dev/null
echo precious >"$OUTER/.worktrees/inner/inner-work"
run "$MAIN" "$RM" "$OUTER"
assert_rc "rm refuse: a linked worktree nested in an ignored directory" 1
assert_contains "rm refuse: names the nested worktree" "$ALL" ".worktrees/inner"
run "$MAIN" "$RM" "$OUTER" --force
assert_rc "rm refuse: a nested linked worktree even with --force" 1
assert_eq "rm refuse: the nested worktree's file survives" "precious" "$(cat "$OUTER/.worktrees/inner/inner-work")"
assert_eq "rm refuse: nothing deleted for a nested worktree" "" "$(cat "$STUB_DIR/rm.log")"
/bin/rm -f "$OUTER/.worktrees/inner/inner-work"
run "$MAIN" "$RM" "$OUTER/.worktrees/inner" "$OUTER"
assert_rc "rm: the nested worktree first, then the outer one that no longer contains it" 0
assert_no_file "rm: nested worktree removed" "$OUTER/.worktrees/inner"
assert_no_file "rm: outer worktree removed after it" "$OUTER"
assert_eq "rm: only the main checkout is left" "1" "$(wt_list)"

# any other repository with commits under the target: ignored ones are not in git status, so they are looked for
fixture rmnestedrepo
mkwt host
echo ".cache/" >>"$MAIN/.git/info/exclude"
mkdir -p "$WT/.cache"
g init -q "$WT/.cache/other repo" 2>/dev/null
echo mine >"$WT/.cache/other repo/work"
g -C "$WT/.cache/other repo" add work
g -C "$WT/.cache/other repo" commit -qm "only commit"
assert_eq "rm nested repo: git status does not show the ignored repository" "" "$(g -C "$WT" status --porcelain)"
run "$MAIN" "$RM" "$WT"
assert_rc "rm refuse: an ignored nested git repository" 1
assert_contains "rm refuse: says it is another repository" "$ALL" "another git repository"
assert_file "rm refuse: the nested repository's work is kept" "$WT/.cache/other repo/work"
run "$MAIN" "$RM" "$WT" --force
assert_rc "rm: --force removes a worktree with an ignored nested repository" 0
assert_no_file "rm: --force removed it" "$WT"
# an ignored directory without a repository in it is just build output
fixture rmignored
mkwt plain
echo ".build/" >>"$MAIN/.git/info/exclude"
mkdir -p "$WT/.build/x"
echo o >"$WT/.build/x/out"
run "$MAIN" "$RM" "$WT"
assert_rc "rm: ignored build output without a repository does not block removal" 0

# ---- submodule work: every branch, the stash, and changes the superproject's settings hide --
fixture rmsubwork
mkwt sb
g -C "$WT/lib" branch side
g -C "$WT/lib" checkout -q side
g -C "$WT/lib" commit -q --allow-empty -m "work on a branch"
g -C "$WT/lib" checkout -q --detach "$PINB"
run "$MAIN" "$RM" "$WT"
assert_rc "rm refuse: a submodule branch that is not HEAD holds commits no remote has" 1
assert_contains "rm refuse: names the submodule" "$ALL" "lib"
assert_file "rm refuse: kept" "$WT/lib/f"
g -C "$WT/lib" branch -q -D side

mkwt sb1
echo more >>"$WT/lib/f"
g -C "$WT/lib" stash -q
assert_eq "rm stash: the superproject sees nothing" "" "$(g -C "$WT" status --porcelain)"
run "$MAIN" "$RM" "$WT"
assert_rc "rm refuse: a stash in the submodule's own git dir" 1
assert_contains "rm refuse: says stash" "$ALL" "stash"
g -C "$WT/lib" stash drop -q

mkwt sb2
g -C "$MAIN" config submodule.lib.ignore all
g -C "$MAIN" config status.showUntrackedFiles no
echo untracked >"$WT/lib/untracked-in-sub"
assert_eq "rm hidden: the superproject's settings hide the submodule's untracked file" "" "$(g -C "$WT" status --porcelain)"
run "$MAIN" "$RM" "$WT"
assert_rc "rm refuse: an untracked file in the submodule, hidden by submodule.<name>.ignore" 1
assert_file "rm refuse: kept" "$WT/lib/untracked-in-sub"
/bin/rm -f "$WT/lib/untracked-in-sub"
mkwt sb3
echo changed >>"$WT/lib/f"
run "$MAIN" "$RM" "$WT"
assert_rc "rm refuse: a tracked change in the submodule, hidden by submodule.<name>.ignore" 1
g -C "$WT/lib" checkout -q -- f
mkwt sb4
echo untracked >"$WT/untracked-in-super"
run "$MAIN" "$RM" "$WT"
assert_rc "rm refuse: an untracked file in the superproject, hidden by status.showUntrackedFiles" 1
/bin/rm -f "$WT/untracked-in-super"
g -C "$MAIN" config --unset submodule.lib.ignore
g -C "$MAIN" config --unset status.showUntrackedFiles

mkwt sb5
# a submodule with no remote at all cannot count as pushed
g -C "$WT/lib" remote remove origin
run "$MAIN" "$RM" "$WT"
assert_rc "rm refuse: a submodule with no remotes is not silently pushed" 1
assert_file "rm refuse: no-remote submodule kept" "$WT/lib/f"
run "$MAIN" "$RM" "$WT" --force
assert_rc "rm: --force removes it" 0

# ---- a submodule whose checkout is gone, but whose git dir is not ----------------------------------
# Emptying the submodule's directory leaves its git dir among the worktree's own, and the removal
# would take the commits in it.
fixture rmsubgone
mkwt gone
g -C "$WT/lib" commit -q --allow-empty -m "only here"
ADMIN="$(g -C "$WT" rev-parse --absolute-git-dir)"
/bin/rm -rf "$WT/lib"
mkdir "$WT/lib"
assert_eq "rm sub gone: git status shows nothing" "" "$(g -C "$WT" status --porcelain)"
run "$MAIN" "$RM" "$WT"
assert_rc "rm refuse: commits in the git dir of a submodule with no checkout" 1
assert_contains "rm refuse: names the submodule" "$ALL" "submodule lib has 1 unpushed"
assert_file "rm refuse: its git dir is kept" "$ADMIN/modules/lib/HEAD"
run "$MAIN" "$RM" "$WT" --force
assert_rc "rm: --force removes it" 0
mkwt goneb
g -C "$WT/lib" checkout -q -b side
g -C "$WT/lib" commit -q --allow-empty -m "on a branch"
g -C "$WT/lib" checkout -q --detach "$PINB"
/bin/rm -rf "$WT/lib"
run "$MAIN" "$RM" "$WT"
assert_rc "rm refuse: a branch in the git dir of a submodule with no checkout, directory and all" 1
mkwt gones
echo more >>"$WT/lib/f"
g -C "$WT/lib" stash -q
/bin/rm -rf "$WT/lib"
mkdir "$WT/lib"
run "$MAIN" "$RM" "$WT"
assert_rc "rm refuse: a stash in the git dir of a submodule with no checkout" 1
assert_contains "rm refuse: says stash" "$ALL" "lib has stashed"
mkwt gonebroken
ADMIN="$(g -C "$WT" rev-parse --absolute-git-dir)"
/bin/rm -rf "$WT/lib"
mkdir "$WT/lib"
echo nonsense >"$ADMIN/modules/lib/HEAD"
run "$MAIN" "$RM" "$WT"
assert_rc "rm refuse: a submodule git dir that cannot be read" 1
assert_contains "rm refuse: says it could not check" "$ALL" "could not check submodule lib"
mkwt gonepushed
/bin/rm -rf "$WT/lib"
mkdir "$WT/lib"
run "$MAIN" "$RM" "$WT"
assert_rc "rm: a submodule with no checkout and nothing unpushed does not block removal" 0

# a submodule nested in the submodule, present or not
nest() { # puts a nested submodule's git dir and checkout where git would, with a commit no remote has
  ADMIN="$(g -C "$WT" rev-parse --absolute-git-dir)"
  mkdir -p "$ADMIN/modules/lib/modules/deep"
  g clone -q --separate-git-dir "$ADMIN/modules/lib/modules/deep/inner" "$UP" "$WT/lib/inner" 2>/dev/null
  echo "inner" >>"$ADMIN/modules/lib/info/exclude"
}
fixture rmsubnested
mkwt nest1
nest
g -C "$WT/lib/inner" commit -q --allow-empty -m "nested work"
run "$MAIN" "$RM" "$WT"
assert_rc "rm refuse: commits in a nested submodule" 1
assert_contains "rm refuse: names the nested submodule" "$ALL" "inner has 1 unpushed"
/bin/rm -rf "$WT/lib/inner"
run "$MAIN" "$RM" "$WT"
assert_rc "rm refuse: commits in a nested submodule with no checkout" 1
assert_contains "rm refuse: names the nested submodule, no checkout" "$ALL" "inner has 1 unpushed"
mkwt nest2
nest
run "$MAIN" "$RM" "$WT"
assert_rc "rm: a nested submodule with nothing unpushed does not block removal" 0
# a repository of its own inside a submodule, ignored there
mkwt nest3
echo ".cache" >>"$(g -C "$WT/lib" rev-parse --absolute-git-dir)/info/exclude"
g init -q "$WT/lib/.cache/own" 2>/dev/null
run "$MAIN" "$RM" "$WT"
assert_rc "rm refuse: an ignored repository inside a submodule" 1
assert_contains "rm refuse: says it is another repository" "$ALL" "another git repository"
# a submodule that keeps its git dir in its own checkout
mkwt nest4
/bin/rm -rf "$WT/lib"
g clone -q "$UP" "$WT/lib" 2>/dev/null
g -C "$WT/lib" commit -q --allow-empty -m "embedded work"
g -C "$WT/lib" branch side
g -C "$WT/lib" reset -q --hard "$PINB"
run "$MAIN" "$RM" "$WT"
assert_rc "rm refuse: commits in a submodule whose git dir is in its checkout" 1
assert_contains "rm refuse: names it" "$ALL" "lib"

# ---- what changes between the checks and the fallback delete ----------------------------------------
fixture rmfallbackrace
mkwt away
AWAY="$WT"
AWAYGIT="$(g -C "$WT" rev-parse --absolute-git-dir)"
mv "$AWAY" "$AWAY.unmounted"
mkwt gone
GONEGIT="$(g -C "$WT" rev-parse --absolute-git-dir)"
STUB_GIT_FAIL="worktree remove" run "$MAIN" "$RM" "$WT"
assert_rc "rm fallback keeps others: removes its own" 0
assert_no_file "rm fallback keeps others: its own directory is gone" "$WT"
assert_no_file "rm fallback keeps others: its own registration is gone" "$GONEGIT"
assert_file "rm fallback keeps others: a worktree whose directory is missing stays registered" "$AWAYGIT/HEAD"
mv "$AWAY.unmounted" "$AWAY"
assert_eq "rm fallback keeps others: it works once it is back" "" "$(g -C "$AWAY" status --porcelain)"
mkwt lockrace
LOCKED="$WT"
STUB_GIT_FAIL="worktree remove" STUB_GIT_HOOK="\"\$STUB_REAL_GIT\" -C \"$MAIN\" worktree lock \"$WT\"" \
  run "$MAIN" "$RM" "$WT" --force
assert_rc "rm fallback: locked in the meantime, even with --force" 1
assert_file "rm fallback: locked in the meantime is kept" "$WT/app.txt"
assert_not_contains "rm fallback: locked in the meantime, nothing deleted" "$(cat "$STUB_DIR/rm.log")" "$WT"
mkwt dirtyrace
STUB_GIT_FAIL="worktree remove" STUB_GIT_HOOK="echo work >\"$WT/new-work\"" run "$MAIN" "$RM" "$WT"
assert_rc "rm fallback: work that appeared in the meantime" 1
assert_file "rm fallback: work that appeared in the meantime is kept" "$WT/new-work"
assert_contains "rm fallback: says why" "$ALL" "untracked"
/bin/rm -f "$WT/new-work"
STUB_GIT_FAIL="worktree remove" STUB_GIT_HOOK="echo work >\"$WT/new-work\"" run "$MAIN" "$RM" "$WT" --force
assert_rc "rm fallback: --force discards it" 0
assert_no_file "rm fallback: --force removed it" "$WT"
# git before 2.31 does not list the lock: it is read from the worktree's git dir
STUB_GIT_NO_LOCKED=1 STUB_GIT_FAIL="worktree remove" run "$MAIN" "$RM" "$LOCKED" --force
assert_rc "rm refuse: a locked worktree under a git that does not list locks" 1
assert_contains "rm refuse: says locked under such a git" "$ALL" "locked"
assert_file "rm refuse: kept under such a git" "$LOCKED/app.txt"

# ---- only ever remove what git still lists as a linked worktree ------------------------------
fixture rmreverify
mkwt rv
ADMIN="$(g -C "$WT" rev-parse --absolute-git-dir)"
# git refuses to remove it, and by then its registration has gone (another process pruned it):
# the directory is no longer ours to delete
STUB_GIT_FAIL="worktree remove" STUB_GIT_HOOK="/bin/rm -rf \"$ADMIN\"" run "$MAIN" "$RM" "$WT"
assert_rc "rm reverify: a worktree git no longer lists is not deleted" 1
assert_file "rm reverify: the directory is kept" "$WT/app.txt"
assert_not_contains "rm reverify: no recursive delete of it" "$(cat "$STUB_DIR/rm.log")" "$WT"

# HOME, an ancestor of HOME, and an ancestor of the main checkout are never removed, even with --force
fixture rmhome
g -C "$MAIN" worktree add -q -b at-home "$HOME-wt" 2>/dev/null
g -C "$MAIN" worktree add -q -b at-home2 "$HOME-wt2" 2>/dev/null
ln -s "$HOME-wt" "$C/home-link"
HOME="$HOME-wt" run "$C" "$RM" "$HOME-wt" --force
assert_rc "rm refuse: HOME" 1
assert_contains "rm refuse: says HOME" "$ALL" "HOME"
HOME="$HOME-wt" run "$C" "$RM" "$C/home-link" --force
assert_rc "rm refuse: a symlink to HOME" 1
assert_file "rm refuse: HOME kept" "$HOME-wt/app.txt"
HOME="$HOME-wt2/sub/dir" run "$C" "$RM" "$HOME-wt2" --force
assert_rc "rm refuse: an ancestor of HOME" 1
assert_file "rm refuse: the ancestor of HOME is kept" "$HOME-wt2/app.txt"
assert_eq "rm refuse: nothing deleted for HOME" "" "$(cat "$STUB_DIR/rm.log")"
g -C "$MAIN" worktree remove --force "$HOME-wt"

# several paths: refused ones are reported, the rest still go
fixture rmmany
mkwt ok1
W1="$WT"
mkwt dirty1
W2="$WT"
echo x >>"$W2/app.txt"
mkwt ok2
W3="$WT"
run "$MAIN" "$RM" "$W1" "$W2" "$W3"
assert_rc "rm: several paths, one refused" 1
assert_no_file "rm: first removed" "$W1"
assert_file "rm: dirty one kept" "$W2/app.txt"
assert_no_file "rm: third removed after the refusal" "$W3"
main_intact "rm several"

# every rm the scripts made was inside the throwaway directory (the stub would have ignored others)
# and the scripts' text never mentions deinitialising a submodule, anywhere in the repo's scripts or docs
for f in "$REPO_SCRIPTS/worktree-add.sh" "$REPO_SCRIPTS/worktree-rm.sh" "$REPO_SCRIPTS/check-worktree-hygiene.sh" "$REPO_SCRIPTS/worktree-lib.sh" "$REPO_SCRIPTS/worktree-scripts.md"; do
  if [ -f "$f" ] && grep -q "dei""nit" "$f"; then bad "$f mentions the submodule being deinitialised"; else ok; fi
done

# ============================================================================
# check-worktree-hygiene
# ============================================================================
fixture hyg
mkwt h
run "$WT" "$HYGIENE"
assert_rc "hygiene: a clean worktree" 0
assert_contains "hygiene: says OK" "$OUT" "hygiene: OK"
assert_contains "hygiene: names the worktree" "$OUT" "$WT"
run "$MAIN" "$HYGIENE" "$WT"
assert_rc "hygiene: directory argument" 0
run "$MAIN" "$HYGIENE"
assert_rc "hygiene: defaults to the current checkout" 0
run "$C" "$HYGIENE" "$WT"
assert_rc "hygiene: directory argument from outside any repository" 0
run "$C" "$HYGIENE" "$C/does-not-exist"
assert_rc "hygiene: missing directory" 2
run "$C" "$HYGIENE" "$C"
assert_rc "hygiene: not a git directory" 2
run "$C" "$HYGIENE" --bogus
assert_rc "hygiene: unknown option" 2

echo more >>"$WT/app.txt"
run "$WT" "$HYGIENE"
assert_rc "hygiene: dirty tree fails" 1
assert_contains "hygiene: says dirty" "$OUT" "working tree is dirty"
assert_contains "hygiene: says FAILED" "$OUT" "hygiene: FAILED"
g -C "$WT" checkout -q -- app.txt
echo u >"$WT/untracked"
run "$WT" "$HYGIENE"
assert_rc "hygiene: untracked file fails" 1
/bin/rm -f "$WT/untracked"

echo st >>"$WT/app.txt"
g -C "$WT" stash -q
run "$MAIN" "$HYGIENE"
assert_rc "hygiene: a stash (shared) fails from the main checkout" 1
assert_contains "hygiene: says stash" "$OUT" "stash"
run "$MAIN" "$HYGIENE" --allow-stash
assert_rc "hygiene: --allow-stash" 0
run "$MAIN" "$HYGIENE" --checks clean
assert_rc "hygiene: a stash is ignored when stash is not among the checks" 0
g -C "$WT" stash drop -q

g -C "$WT" checkout -q --detach
run "$WT" "$HYGIENE"
assert_rc "hygiene: detached HEAD is a warning, not a failure" 0
assert_contains "hygiene: warns about detached HEAD" "$OUT" "detached HEAD"
g -C "$WT" checkout -q wt-h

g -C "$WT/lib" checkout -q "$PINA"
run "$WT" "$HYGIENE"
assert_rc "hygiene: submodule at another commit fails" 1
assert_contains "hygiene: says submodule out of date" "$OUT" "out of date"
g -C "$WT/lib" checkout -q "$PINB"

# REGRESSION: a pinned submodule commit that no remote branch contains must fail. (git branch -r
# --contains exits 0 with no output for such a commit, so testing only its exit status passes.)
fixture hygpin
g -C "$MAIN/lib" commit -q --allow-empty -m "local only"
g -C "$MAIN" add lib
g -C "$MAIN" commit -qm "pin local-only commit"
run "$MAIN" "$HYGIENE"
assert_rc "hygiene: pinned submodule commit on no remote branch fails" 1
assert_contains "hygiene: says so" "$OUT" "not on any remote branch"
g -C "$MAIN/lib" push -q origin HEAD:refs/heads/main 2>/dev/null
run "$MAIN" "$HYGIENE"
assert_rc "hygiene: passes once the commit is on a remote branch" 0
assert_contains "hygiene: says it is" "$OUT" "pinned submodule commit is on a remote branch"

# submodule not initialised: a warning
fixture hygnosub
g -C "$MAIN" worktree add -q -b nosub "$BASE/nosub" 2>/dev/null
run "$BASE/nosub" "$HYGIENE"
assert_rc "hygiene: uninitialised submodule is a warning" 0
assert_contains "hygiene: warns" "$OUT" "not initialised"

# stray directories an app names, across every worktree
fixture hygstray
mkwt s1
mkdir -p "$WT/.scratch"
run "$MAIN" "$HYGIENE" --all
assert_rc "hygiene: --all without --stray ignores .scratch" 0
run "$MAIN" "$HYGIENE" --all --stray .scratch
assert_rc "hygiene: --all --stray finds the directory in a linked worktree" 1
assert_contains "hygiene: names the stray directory" "$OUT" "$WT/.scratch"
run "$MAIN" "$HYGIENE" --stray .scratch
assert_rc "hygiene: --stray alone checks only the one worktree" 0
run "$WT" "$HYGIENE" --stray .scratch
assert_rc "hygiene: the stray directory in the checked worktree" 1
mkdir -p "$MAIN/.scratch"
/bin/rm -rf "$WT/.scratch"
run "$MAIN" "$HYGIENE" --all --stray .scratch
assert_rc "hygiene: the main checkout's own copy is allowed" 0
echo x >"$WT/untracked-here"
run "$MAIN" "$HYGIENE" --all --checks stash,stray --stray .scratch
assert_rc "hygiene: --checks limits what --all looks at" 0
run "$MAIN" "$HYGIENE" --all
assert_rc "hygiene: --all runs the per-worktree checks on every worktree" 1
assert_contains "hygiene: --all names the dirty worktree" "$OUT" "$WT"

# ---- it fails closed -----------------------------------------------------------------------------
fixture hygclosed
mkwt h
for list in stsh stash,bogus "" stash,,clean stash, "stash clean"; do
  [ -n "$list" ] || list=","
  run "$WT" "$HYGIENE" --checks "$list"
  assert_rc "hygiene: --checks '$list' is a usage error" 2
  assert_not_contains "hygiene: --checks '$list' does not say OK" "$OUT" "hygiene: OK"
done
for failing in "stash list" "status --porcelain" "submodule status" "branch -r" "ls-files" "ls-files -s --"; do
  STUB_GIT_FAIL="$failing" run "$WT" "$HYGIENE"
  assert_rc "hygiene fail closed: git '$failing' failing" 1
  assert_contains "hygiene fail closed: '$failing' says FAILED" "$OUT" "hygiene: FAILED"
done
STUB_GIT_FAIL="symbolic-ref" STUB_GIT_FAIL_RC=128 run "$WT" "$HYGIENE"   # 1 would say detached
assert_rc "hygiene fail closed: git 'symbolic-ref' failing" 1
STUB_GIT_FAIL="worktree list" run "$WT" "$HYGIENE" --all --checks stash,stray --stray .scratch
assert_rc "hygiene fail closed: git 'worktree list' failing with --all" 1
STUB_GIT_FAIL="worktree list" run "$WT" "$HYGIENE" --checks stray --stray .scratch
assert_rc "hygiene fail closed: git 'worktree list' failing for the stray check" 1
run "$WT" "$HYGIENE"
assert_rc "hygiene fail closed: passes once git works" 0
mkwt missing
mv "$WT" "$WT.unmounted"
run "$MAIN" "$HYGIENE" --all --checks stash,stray --stray .scratch
assert_rc "hygiene: a listed worktree whose directory is missing fails" 1
assert_contains "hygiene: says it is missing" "$OUT" "missing"

echo "bash ${BASH_VERSION}: $PASSED passed, $FAILED failed"
[ "$FAILED" -eq 0 ]
