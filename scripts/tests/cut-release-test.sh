#!/usr/bin/env bash
#
# cut-release-test.sh — tests for scripts/release/cut-release.sh against REAL git repositories in a
# throwaway directory: one checkout per case and one bare repository as its `origin`. No network, no
# build, nothing outside the mktemp directory.
#
# A release is checked the way a person would check it: the tag's commit, that commit's parent, its
# tree against the source tree, its Source-Commit trailer, the reflog-free branch update, and what
# did or did not reach the bare remote.
#
# Runs under /bin/bash (macOS: 3.2) and bash 5, on macOS and Linux.
#
# Usage: /bin/bash scripts/tests/cut-release-test.sh
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SCRIPT="$ROOT/scripts/release/cut-release.sh"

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
assert_rc() { assert_eq "$1: exit code" "$2" "$RC"; }
assert_stdout_lines() { assert_eq "$1: stdout has only the output lines" "$(wc -l < "$OUT" | tr -d ' ')" "$2"; }

if [ ! -f "$SCRIPT" ]; then echo "FAIL: script not found: $SCRIPT" >&2; exit 1; fi

# g: git with the fixture settings, never recorded or stubbed.
g() { git -c init.defaultBranch=main -c advice.defaultBranchName=false -c protocol.file.allow=always "$@"; }

# new_app NAME: a checkout "$C/app" on main with one commit, and the bare "$C/origin.git" it pushes to.
new_app() {
  C="$TMP/$1"
  APP="$C/app"
  ORIGIN="$C/origin.git"
  mkdir -p "$APP"
  g init -q --bare "$ORIGIN"
  g -C "$ORIGIN" symbolic-ref HEAD refs/heads/main
  g init -q "$APP"
  g -C "$APP" symbolic-ref HEAD refs/heads/main
  printf 'one\n' > "$APP/app.txt"
  g -C "$APP" add app.txt
  g -C "$APP" commit -qm initial
  g -C "$APP" remote add origin "$ORIGIN"
  g -C "$APP" push -q -u origin main
}

# advance_main: one more commit on main, pushed, so the next release has something to release.
advance_main() {
  printf '%s\n' "$1" >> "$APP/app.txt"
  g -C "$APP" commit -qam "$1"
  g -C "$APP" push -q origin main
}

# run_release [args...]: run the script from the app root; sets RC, OUT (stdout) and ERR (stderr).
N=0
run_release() {
  N=$((N + 1))
  OUT="$TMP/out-$N"
  ERR="$TMP/err-$N"
  ( cd "$APP" && "$SCRIPT" "$@" ) > "$OUT" 2> "$ERR"
  RC=$?
}

# Output-line helpers: the value of the `key=value` line in OUT.
out_value() { sed -n "s/^$1=//p" "$OUT"; }

tag_commit() { g -C "$APP" rev-parse --verify --quiet "refs/tags/$1^{commit}" 2>/dev/null; }
tree_of() { g -C "$APP" rev-parse --verify --quiet "$1^{tree}"; }
parents_of() { g -C "$APP" rev-list --parents -n 1 "$1" | awk '{ print NF - 1 }'; }
parent_of() { g -C "$APP" rev-list --parents -n 1 "$1" | awk '{ print $2 }'; }
trailer_of() { g -C "$APP" log -1 --format='%(trailers:key=Source-Commit,valueonly)' "$1" | tr -d '[:space:]'; }
remote_ref() { g -C "$ORIGIN" rev-parse --verify --quiet "$1" 2>/dev/null; }

assert_no_tag() { assert_eq "$1: no tag $2" '' "$(tag_commit "$2")"; }
assert_tag() { if g -C "$APP" rev-parse --verify --quiet "refs/tags/$2" >/dev/null; then ok; else bad "$1: missing tag $2"; fi; }

# ---- the first release: no parent, nothing pushed without --push --------------------------------
new_app first
run_release 1.0.0
assert_rc 'first: succeeds' 0
assert_stdout_lines 'first' 3
assert_eq 'first: version line' '1.0.0' "$(out_value version)"
assert_eq 'first: release-commit line is the tag target' "$(tag_commit 1.0.0)" "$(out_value release-commit)"
assert_eq 'first: source-commit line is the source' "$(g -C "$APP" rev-parse origin/main)" "$(out_value source-commit)"
assert_eq 'first: the tag is on the release commit' "$(out_value release-commit)" "$(g -C "$APP" rev-parse refs/heads/release)"
assert_eq 'first: no parent' '0' "$(parents_of "$(out_value release-commit)")"
assert_eq 'first: the tree is the source tree' "$(tree_of origin/main)" "$(tree_of "$(out_value release-commit)")"
assert_eq 'first: the Source-Commit trailer is the source' "$(g -C "$APP" rev-parse origin/main)" "$(trailer_of "$(out_value release-commit)")"
assert_contains 'first: says it is the first release' "$(cat "$ERR")" 'first release'
assert_contains 'first: prints the push command' "$(cat "$ERR")" 'git push --atomic origin'
assert_eq 'first: nothing pushed to the remote branch' '' "$(remote_ref refs/heads/release)"
assert_eq 'first: nothing pushed to the remote tag' '' "$(remote_ref refs/tags/1.0.0)"

# ---- the second release: parent is the previous release commit ---------------------------------
FIRST="$(out_value release-commit)"
advance_main two
MAIN="$(g -C "$APP" rev-parse origin/main)"
run_release 1.1.0
assert_rc 'second: succeeds' 0
SECOND="$(out_value release-commit)"
assert_eq 'second: parent is the previous release commit' "$FIRST" "$(parent_of "$SECOND")"
assert_eq 'second: the tree is the source tree' "$(tree_of "$MAIN")" "$(tree_of "$SECOND")"
assert_eq 'second: the trailer is the source commit' "$MAIN" "$(trailer_of "$SECOND")"
assert_eq 'second: the tag is on the new release commit' "$SECOND" "$(tag_commit 1.1.0)"
assert_eq 'second: the local branch moved to it' "$SECOND" "$(g -C "$APP" rev-parse refs/heads/release)"
assert_eq 'second: still nothing pushed' '' "$(remote_ref refs/heads/release)"

# ---- a local-only tag survives: the fetch adds tags, it never removes them ----------------------
# Apps run this script locally, where a tag cut by hand but never pushed is still theirs.
new_app localtags
g -C "$APP" tag local-only
g -C "$APP" tag 0.9.0                 # strict, and below the release: it must not block or move
run_release --push 1.0.0
assert_rc 'localtags: succeeds' 0
assert_tag 'localtags: a non-version local tag survives' local-only
assert_tag 'localtags: a local-only version tag survives' 0.9.0
assert_eq 'localtags: neither was pushed' '' "$(remote_ref refs/tags/local-only)"
assert_eq 'localtags: the local-only version tag was not pushed' '' "$(remote_ref refs/tags/0.9.0)"
assert_eq 'localtags: the release tag was pushed' "$(out_value release-commit)" "$(remote_ref 'refs/tags/1.0.0^{commit}')"

# ---- a moved tag on the remote is fetched, not refused ----------------------------------------
# The rolling `nightly` tag moves every night. Plain `git fetch --tags` refuses an update that would
# clobber the local tag and exits non-zero, which would stop the cut from the second night on.
new_app nightlytag
g -C "$APP" tag nightly
g -C "$APP" push -q origin refs/tags/nightly
advance_main two
g -C "$APP" push -q --force origin "$(g -C "$APP" rev-parse main):refs/tags/nightly"
assert_ne 'nightlytag: the local nightly is stale' "$(g -C "$APP" rev-parse main)" "$(tag_commit nightly)"
run_release 1.0.0
assert_rc 'nightlytag: a moved nightly tag does not stop the cut' 0
assert_eq 'nightlytag: the fetch updated the local nightly' "$(g -C "$APP" rev-parse main)" "$(tag_commit nightly)"
assert_tag 'nightlytag' 1.0.0

# ---- versions that are not strict ---------------------------------------------------------------
new_app versions
for v in v1.2.3 1.2 1.2.3-beta01 1.2.3.4 1.2.x 01.2 01.2.3 1.02.3 1.2.03 00.1.0; do
  run_release "$v"
  assert_rc "version '$v' is refused" 1
  assert_contains "version '$v': a strict X.Y.Z error" "$(cat "$ERR")" 'not a strict X.Y.Z release version'
  assert_no_tag "version '$v'" "$v"
done

# ---- minor and patch are one digit each; the major is not limited -------------------------------
run_release 1.10.0
assert_rc 'minor 10 is refused' 1
assert_contains 'minor 10: says which component to bump' "$(cat "$ERR")" 'bump the next component up instead'
assert_no_tag 'minor 10' 1.10.0
run_release 1.2.10
assert_rc 'patch 10 is refused' 1
assert_contains 'patch 10: says which component to bump' "$(cat "$ERR")" 'bump the next component up instead'
assert_no_tag 'patch 10' 1.2.10
run_release 10.0.0
assert_rc 'a major of 10 is allowed' 0

# ---- a major of 0 is not a release version -----------------------------------------------------
# Desktop packaging refuses a major of 0 (macOS: "The first number in an app-version cannot be zero
# or negative"), so a 0.x release packages as 1.x and the first real 1.x release would install as a
# downgrade. The first tag is therefore 1.0.0 or higher.
new_app majorzero
for v in 0.1.0 0.2.3 0.0.1; do
  run_release "$v"
  assert_rc "version '$v' is refused" 1
  assert_contains "version '$v': says it starts below 1.0.0" "$(cat "$ERR")" 'starts below 1.0.0: the first tagged release is 1.0.0 or higher'
  assert_contains "version '$v': says why" "$(cat "$ERR")" 'would then install as a downgrade'
  assert_no_tag "version '$v'" "$v"
done
run_release 1.0.0
assert_rc 'major 1: the first release is allowed' 0
assert_tag 'major 1' 1.0.0

# ---- the version only goes up ------------------------------------------------------------------
C="$TMP/first"; APP="$C/app"; ORIGIN="$C/origin.git"   # 1.0.0 and 1.1.0 are released here
run_release 1.0.5
assert_rc 'a lower version is refused' 1
assert_contains 'a lower version: names the latest tag' "$(cat "$ERR")" 'not greater than the latest release tag, 1.1.0'
assert_no_tag 'a lower version' 1.0.5

# A legacy pre-release tag counts by its numeric prefix: 3.1.0-beta05 shipped a code below 3.1.0, so
# 3.1.0 is the next step up and anything lower would ship below it.
new_app prefix
g -C "$APP" tag 3.1.0-beta05
run_release 3.0.9
assert_rc 'prefix: a version below the pre-release prefix is refused' 1
assert_contains 'prefix: names the pre-release tag' "$(cat "$ERR")" 'not greater than the latest release tag, 3.1.0-beta05'
assert_no_tag 'prefix' 3.0.9
run_release 3.1.0
assert_rc 'prefix: the final release after its pre-release is allowed' 0
assert_tag 'prefix' 3.1.0
C="$TMP/first"; APP="$C/app"; ORIGIN="$C/origin.git"   # back to the app with 1.0.0 and 1.1.0

# ---- a tag that already exists -----------------------------------------------------------------
run_release 1.1.0
assert_rc 'an existing local tag is refused' 1
assert_contains 'an existing local tag: says so' "$(cat "$ERR")" 'already exists'
# A tag only the remote has: the script fetches tags, so it is refused before anything is cut.
g -C "$APP" tag 1.2.0
g -C "$APP" push -q origin refs/tags/1.2.0
g -C "$APP" tag -d 1.2.0 >/dev/null
run_release 1.2.0
assert_rc 'a tag that exists only on the remote is refused' 1
assert_contains 'a remote-only tag: says so' "$(cat "$ERR")" 'already exists'

# ---- the hand-edit guard -----------------------------------------------------------------------
new_app edited
run_release 1.0.0
assert_rc 'edited: the first release succeeds' 0
advance_main two
g -C "$APP" worktree add -q "$C/edit" release
printf 'edited\n' > "$C/edit/app.txt"
g -C "$C/edit" commit -qam 'edit on release' -m "Source-Commit: $(g -C "$APP" rev-parse origin/main)"
HAND="$(g -C "$APP" rev-parse release)"
g -C "$APP" worktree remove "$C/edit"
run_release 1.1.0
assert_rc 'edited: a hand-edited release tip is refused' 1
assert_contains 'edited: says it was edited by hand' "$(cat "$ERR")" 'release was edited by hand; releases are cut only from main'
assert_no_tag 'edited' 1.1.0
run_release --adopt-existing-release 1.1.0
assert_rc 'edited: --adopt-existing-release allows it' 0
assert_eq 'edited: the adopted parent is the hand-edited commit' "$HAND" "$(parent_of "$(out_value release-commit)")"

# A release branch from before this script has no trailer at all.
new_app legacy
g -C "$APP" checkout -q -b release
printf 'legacy\n' > "$APP/legacy.txt"
g -C "$APP" add legacy.txt
g -C "$APP" commit -qm 'a release from before the script'
LEGACY="$(g -C "$APP" rev-parse release)"
g -C "$APP" checkout -q main
run_release 1.0.0
assert_rc 'legacy: a release tip without the trailer is refused' 1
assert_contains 'legacy: names the missing trailer' "$(cat "$ERR")" 'carries no Source-Commit trailer'
assert_no_tag 'legacy' 1.0.0
run_release --adopt-existing-release 1.0.0
assert_rc 'legacy: --adopt-existing-release allows it' 0
assert_eq 'legacy: the adopted parent is the old release commit' "$LEGACY" "$(parent_of "$(out_value release-commit)")"

# ---- nothing to release ------------------------------------------------------------------------
# (still the first app: main has not moved since 1.1.0, and the remote-only 1.2.0 tag is not the tip)
run_release 2.0.0
assert_rc 'nothing to release: refused' 1
assert_contains 'nothing to release: says so' "$(cat "$ERR")" 'nothing to release'
assert_no_tag 'nothing to release' 2.0.0

# ---- release checked out in a worktree ---------------------------------------------------------
new_app worktree
run_release 1.0.0
assert_rc 'worktree: the first release succeeds' 0
advance_main two
g -C "$APP" worktree add -q "$C/wt" release
run_release 1.1.0
assert_rc 'worktree: release checked out in a worktree is refused' 1
assert_contains 'worktree: says the branch is checked out' "$(cat "$ERR")" 'release is checked out in a worktree'
assert_no_tag 'worktree' 1.1.0
g -C "$APP" worktree remove "$C/wt"
run_release 1.1.0
assert_rc 'worktree: succeeds once the worktree is gone' 0

# ---- --push updates the bare remote, atomically ------------------------------------------------
new_app pushy
run_release --push 1.0.0
assert_rc 'push: succeeds' 0
PUSHED="$(out_value release-commit)"
assert_eq 'push: the remote branch is the release commit' "$PUSHED" "$(remote_ref refs/heads/release)"
assert_eq 'push: the remote tag is the release commit' "$PUSHED" "$(g -C "$ORIGIN" rev-parse 'refs/tags/1.0.0^{commit}')"

# A remote that refuses the branch also refuses the tag: one atomic push, and a local rollback so a
# retry does not meet its own tag.
new_app atomic
cat > "$ORIGIN/hooks/pre-receive" <<'HOOK'
#!/bin/sh
status=0
while read -r old new ref; do
  case "$ref" in
    refs/heads/release) echo "release pushes are blocked" >&2; status=1 ;;
  esac
done
exit $status
HOOK
chmod +x "$ORIGIN/hooks/pre-receive"
run_release --push 1.0.0
assert_rc 'atomic: a refused push fails' 1
assert_contains 'atomic: the failure is reported' "$(cat "$ERR")" 'the push failed; the local release ref and tag were removed'
assert_eq 'atomic: the remote has no release branch' '' "$(remote_ref refs/heads/release)"
assert_eq 'atomic: the remote has no tag' '' "$(remote_ref refs/tags/1.0.0)"
assert_no_tag 'atomic: the local tag was rolled back' 1.0.0
assert_eq 'atomic: the local branch was rolled back' '' "$(g -C "$APP" rev-parse --verify --quiet refs/heads/release 2>/dev/null)"
rm -f "$ORIGIN/hooks/pre-receive"
run_release --push 1.0.0
assert_rc 'atomic: a retry after the rollback succeeds' 0
assert_eq 'atomic: the retry reached the remote' "$(out_value release-commit)" "$(remote_ref refs/heads/release)"

# ---- a refused tag leaves the release branch where it was --------------------------------------
# The branch has already moved when the tag is written. The reference-transaction hook refuses the
# tag ref only, so the cut must undo the branch move and a plain retry must then work.
new_app rollback
mkdir -p "$APP/.git/hooks"
cat > "$APP/.git/hooks/reference-transaction" <<'HOOK'
#!/bin/sh
# The state is $1 (prepared, committed, aborted); stdin is "<old> <new> <ref>" lines.
status=0
while read -r old new ref; do
  if [ "$1" = prepared ]; then
    case "$ref" in
      refs/tags/*) echo "tag refs are blocked" >&2; status=1 ;;
    esac
  fi
done
exit $status
HOOK
chmod +x "$APP/.git/hooks/reference-transaction"
run_release 1.0.0
assert_rc 'rollback: a refused tag fails the cut' 1
assert_contains 'rollback: says the branch was not left moved' "$(cat "$ERR")" 'the release branch was not left moved'
assert_eq 'rollback: the release branch is unchanged' '' "$(g -C "$APP" rev-parse --verify --quiet refs/heads/release 2>/dev/null)"
assert_no_tag 'rollback: no tag was left behind' 1.0.0
rm -f "$APP/.git/hooks/reference-transaction"
run_release 1.0.0
assert_rc 'rollback: a retry after the undo succeeds' 0
assert_eq 'rollback: the branch is the new release commit' "$(out_value release-commit)" "$(g -C "$APP" rev-parse refs/heads/release)"
assert_tag 'rollback: the retry tags the release' 1.0.0

# ---- usage -------------------------------------------------------------------------------------
run_release
assert_rc 'no version: usage error' 2
assert_contains 'no version: prints the usage' "$(cat "$ERR")" 'Usage:'
run_release --nonsense 1.0.0
assert_rc 'an unknown option: usage error' 2

echo "bash ${BASH_VERSION}: $PASSED passed, $FAILED failed"
[ "$FAILED" -eq 0 ]
