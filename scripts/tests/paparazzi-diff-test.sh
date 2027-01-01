#!/usr/bin/env bash
#
# paparazzi-diff-test.sh — tests for scripts/paparazzi-diff.sh and its --changes folder.
#
# Runs the script in throwaway git repositories with a fake ./gradlew that applies the recording
# (writes, adds and removes goldens) and can fail. ImageMagick is stubbed: the fixture "images" are
# two-line text files the stubs read sizes and pixel differences from. One case uses real ImageMagick,
# when it is installed, for the 2/255 rounding-noise threshold.
#
# Runs under /bin/bash (macOS: 3.2) and bash 5, on macOS and Linux. paparazzi-diff.sh needs bash 4 or
# newer as `bash` on PATH; the cases are skipped (and said so) when there is none.
#
# Usage: /bin/bash scripts/tests/paparazzi-diff-test.sh
set -uo pipefail

STOP_SIGNALS="HUP INT QUIT PIPE ALRM TERM USR1 USR2"
if [ "${1:-}" != --default-signals ]; then
  exec perl -e '$SIG{$_} = "DEFAULT" for split " ", shift; exec @ARGV; die "exec: $!\n"' \
    "$STOP_SIGNALS" "$BASH" "${BASH_SOURCE[0]}" --default-signals
  echo "FATAL: this test needs perl" >&2
  exit 1
fi

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SCRIPTS="$(cd "$HERE/.." && pwd)"
PAPARAZZI="$SCRIPTS/paparazzi-diff.sh"

TMP_LOGICAL="$(mktemp -d)"
TMP="$(cd "$TMP_LOGICAL" && pwd -P)"
trap '/bin/rm -rf "$TMP_LOGICAL"' EXIT
export HOME="$TMP/home"
mkdir -p "$HOME"
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@example.invalid GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@example.invalid
unset GIT_DIR GIT_WORK_TREE GIT_INDEX_FILE

PASSED=0
FAILED=0
ok() { PASSED=$((PASSED + 1)); }
bad() { FAILED=$((FAILED + 1)); echo "FAIL: $*" >&2; }
assert_eq() { if [ "$2" = "$3" ]; then ok; else bad "$1: expected '$2', got '$3'"; fi; }
assert_contains() { case "$2" in *"$3"*) ok ;; *) bad "$1: expected to contain '$3' in:"$'\n'"$2" ;; esac; }
assert_not_contains() { case "$2" in *"$3"*) bad "$1: expected NOT to contain '$3' in:"$'\n'"$2" ;; *) ok ;; esac; }
assert_file() { if [ -f "$2" ]; then ok; else bad "$1: missing $2"; fi; }
assert_no_file() { if [ -e "$2" ] || [ -L "$2" ]; then bad "$1: unexpected $2"; else ok; fi; }
assert_same() {
  if [ ! -f "$2" ]; then bad "$1: missing $2"
  elif [ ! -f "$3" ]; then bad "$1: missing $3"
  elif cmp -s "$2" "$3"; then ok
  else bad "$1: $2 and $3 differ"; fi
}
assert_rc() { assert_eq "$1: exit code" "$2" "$RC"; }

g() { git -c protocol.file.allow=always -c init.defaultBranch=main -c advice.defaultBranchName=false "$@"; }

assert_file "paparazzi-diff.sh exists" "$PAPARAZZI"
command -v jq >/dev/null 2>&1 || { echo "FATAL: jq is required" >&2; exit 1; }

if ! bash -c '[ "${BASH_VERSINFO[0]}" -ge 4 ]' 2>/dev/null; then
  echo "skip: paparazzi-diff needs bash 4 or newer as 'bash' on PATH"
  echo "paparazzi-diff-test: $PASSED passed, $FAILED failed"
  [ "$FAILED" -eq 0 ]
  exit $?
fi

# ---- stubs ------------------------------------------------------------------------------------
ORIG_PATH="$PATH"
REAL_CP="$(command -v cp)"
REAL_MAGICK="$(command -v magick 2>/dev/null || true)"
REAL_COMPARE="$(command -v compare 2>/dev/null || true)"
STUB_BIN="$TMP/bin"
mkdir -p "$STUB_BIN" "$TMP/lfs"
export FAKE_LFS_DIR="$TMP/lfs"

# Fixture image files: line 1 is "<width> <height>", line 2 is space-separated pixel values.
cat >"$STUB_BIN/magick" <<'STUB'
#!/bin/sh
if [ "$1" = "identify" ]; then
  for a in "$@"; do f="$a"; done
  awk 'NR == 1 { print $1, $2; exit }' "$f"
  exit 0
fi
if [ "$1" = "montage" ]; then
  for a in "$@"; do out="$a"; done
  printf 'montage\n' > "$out"
  exit 0
fi
old="$1"; new="$2"; threshold="0.9%"
prev=""
for a in "$@"; do
  [ "$prev" = "-threshold" ] && threshold="$a"
  prev="$a"
done
paste "$old" "$new" | awk -F '\t' -v thr="$threshold" '
  BEGIN { p = thr; sub(/%$/, "", p); lim = p * 255 / 100 }
  NR == 1 { next }
  {
    n1 = split($1, a, " "); n2 = split($2, b, " ");
    n = n1 > n2 ? n1 : n2;
    for (i = 1; i <= n; i++) {
      va = a[i] + 0; vb = b[i] + 0; d = va - vb; if (d < 0) d = -d;
      if (d > lim) cnt++;
    }
  }
  END { print cnt + 0 }
'
STUB
cat >"$STUB_BIN/compare" <<'STUB'
#!/bin/sh
for a in "$@"; do out="$a"; done
printf 'diff\n' > "$out"
exit 0
STUB
cat >"$STUB_BIN/git-lfs" <<'STUB'
#!/bin/sh
if [ "$1" = "smudge" ]; then
  tmp="$(mktemp "${TMPDIR:-/tmp}/fake-lfs.XXXXXX")"
  cat > "$tmp"
  first="$(sed -n '1p' "$tmp")"
  if [ "$first" = "version https://git-lfs.github.com/spec/v1" ]; then
    oid="$(sed -n 's/^oid sha256://p' "$tmp" | head -n 1)"
    if [ -n "${FAKE_LFS_DIR:-}" ] && [ -n "$oid" ] && [ -f "$FAKE_LFS_DIR/$oid" ]; then
      cat "$FAKE_LFS_DIR/$oid"
    else
      cat "$tmp"
    fi
  else
    cat "$tmp"
  fi
  rm -f "$tmp"
  exit 0
fi
cat
STUB
chmod +x "$STUB_BIN/magick" "$STUB_BIN/compare" "$STUB_BIN/git-lfs"
export PATH="$STUB_BIN:$ORIG_PATH"

# ---- fixture helpers --------------------------------------------------------------------------
HOME_IMG="features/home/screenshot/src/test/snapshots/images"
OTHER_IMG="features/other/screenshot/src/test/snapshots/images"
CHANGES_REL="build/changes"

CASE_N=0
new_repo() {
  CASE_N=$((CASE_N + 1))
  REPO="$TMP/repo$CASE_N"
  GRADLE_LOG="$TMP/repo$CASE_N.gradle.log"
  RECORD_ACTIONS="$TMP/repo$CASE_N.record.sh"
  : >"$GRADLE_LOG"
  : >"$RECORD_ACTIONS"
  mkdir -p "$REPO"
  cat >"$REPO/gradlew" <<'GW'
#!/bin/sh
printf '%s\n' "$*" >> "$GRADLE_LOG"
if [ -n "${FAKE_GRADLE_ACTIONS:-}" ] && [ -f "$FAKE_GRADLE_ACTIONS" ]; then
  . "$FAKE_GRADLE_ACTIONS"
fi
exit "${FAKE_GRADLE_RC:-0}"
GW
  chmod +x "$REPO/gradlew"
  printf 'build/\n' >"$REPO/.gitignore"
  g init -q "$REPO"
  export REPO GRADLE_LOG FAKE_GRADLE_ACTIONS="$RECORD_ACTIONS" FAKE_GRADLE_RC=0
}
commit_all() {
  g -C "$REPO" add -A
  g -C "$REPO" commit -qm "${1:-fixture}"
}
put_img() { # relpath width height pixelvalue
  mkdir -p "$REPO/$(dirname "$1")"
  printf '%s %s\n%s\n' "$2" "$3" "$4" >"$REPO/$1"
}
put_pointer() { # relpath oid size
  mkdir -p "$REPO/$(dirname "$1")"
  printf 'version https://git-lfs.github.com/spec/v1\noid sha256:%s\nsize %s\n' "$2" "$3" >"$REPO/$1"
}
store_lfs() { # oid width height pixelvalue
  printf '%s %s\n%s\n' "$2" "$3" "$4" >"$TMP/lfs/$1"
}
expected_img() { # outfile width height pixelvalue
  printf '%s %s\n%s\n' "$2" "$3" "$4" >"$1"
}
run_from() { # cwd args...
  local dir="$1"
  shift
  ( cd "$dir" && bash "$PAPARAZZI" "$@" ) >"$TMP/out" 2>"$TMP/err" </dev/null
  RC=$?
  OUT="$(cat "$TMP/out")"
  ERR="$(cat "$TMP/err")"
}
run_repo() { run_from "$REPO" --repo "$REPO" "$@"; }
assert_repo_clean() {
  local st
  st="$(g -C "$REPO" status --porcelain 2>/dev/null | LC_ALL=C sort)"
  assert_eq "$1: working tree and index restored" "" "$st"
}
assert_jq() { # label expected jq-filter (manifest is $MANIFEST)
  local v
  v="$(jq -r "$3" "$MANIFEST" 2>/dev/null)"
  assert_eq "$1" "$2" "$v"
}
check_change() { # label golden group state device-json variant theme before after
  local label="$1" gpath="$2"
  assert_eq "$label: group" "$3" "$(jq -r --arg g "$gpath" '.changes[] | select(.golden == $g) | .group' "$MANIFEST" 2>/dev/null)"
  assert_eq "$label: state" "$4" "$(jq -r --arg g "$gpath" '.changes[] | select(.golden == $g) | .state' "$MANIFEST" 2>/dev/null)"
  assert_eq "$label: device" "$5" "$(jq -cS --arg g "$gpath" '.changes[] | select(.golden == $g) | .device' "$MANIFEST" 2>/dev/null)"
  assert_eq "$label: variant" "$6" "$(jq -r --arg g "$gpath" '.changes[] | select(.golden == $g) | .variant' "$MANIFEST" 2>/dev/null)"
  assert_eq "$label: theme" "$7" "$(jq -r --arg g "$gpath" '.changes[] | select(.golden == $g) | .theme' "$MANIFEST" 2>/dev/null)"
  assert_eq "$label: before" "$8" "$(jq -r --arg g "$gpath" '.changes[] | select(.golden == $g) | .before' "$MANIFEST" 2>/dev/null)"
  assert_eq "$label: after" "$9" "$(jq -r --arg g "$gpath" '.changes[] | select(.golden == $g) | .after' "$MANIFEST" 2>/dev/null)"
}

# ============================================================================
# changed, added, removed, rounding noise, size change; --top 1 still keeps all
# ============================================================================
new_repo
G_CHANGED="$HOME_IMG/com.example.home_HomeScreenshots_changed[Mid_Phone_(Dark)_1080x2400].png"
G_REMOVED="$HOME_IMG/com.example.home_HomeScreenshots_removed[Small_Phone_(Light)_768x1280].png"
G_NOISY="$HOME_IMG/com.example.home_HomeScreenshots_noisy[Small_Phone_(Light)_768x1280].png"
G_SIZE="$HOME_IMG/com.example.home_HomeScreenshots_size[Small_Phone_(Light)_768x1280].png"
G_SAME="$HOME_IMG/com.example.home_HomeScreenshots_same.png"
G_ADDED="$HOME_IMG/com.example.home_HomeScreenshots_added.png"
put_img "$G_CHANGED" 2 2 10
put_img "$G_REMOVED" 2 2 20
put_img "$G_NOISY" 2 2 10
put_img "$G_SIZE" 2 2 30
put_img "$G_SAME" 2 2 40
commit_all base
expected_img "$TMP/exp_changed" 2 2 13
expected_img "$TMP/exp_added" 2 2 55
expected_img "$TMP/exp_removed" 2 2 20
cat >"$RECORD_ACTIONS" <<ACTIONS
cp "$TMP/exp_changed" "$REPO/$G_CHANGED"
cp "$TMP/exp_added" "$REPO/$G_ADDED"
rm -f "$REPO/$G_REMOVED"
printf '2 2\n12\n' > "$REPO/$G_NOISY"
printf '3 3\n30\n' > "$REPO/$G_SIZE"
ACTIONS
run_repo --changes "$CHANGES_REL" --top 1
assert_rc "mixed: exits 0" 0
assert_contains "mixed: default task with --changes is cleanRecordPaparazziDebug" "$(cat "$GRADLE_LOG")" "cleanRecordPaparazziDebug"
MANIFEST="$REPO/$CHANGES_REL/manifest.json"
assert_file "mixed: manifest written" "$MANIFEST"
assert_jq "mixed: format" "screenshot-changes" '.format'
assert_jq "mixed: version" "1" '.version'
assert_jq "mixed: incomplete false" "false" '.incomplete'
assert_jq "mixed: unchanged counts only same" "1" '.unchanged'
assert_jq "mixed: roundingNoise counts noisy" "1" '.roundingNoise'
assert_jq "mixed: changes has changed, added, removed, size" "4" '.changes | length'
assert_eq "mixed: changes sorted by golden" \
  "$(printf '%s\n' "$G_ADDED" "$G_CHANGED" "$G_REMOVED" "$G_SIZE" | LC_ALL=C sort)" \
  "$(jq -r '.changes[].golden' "$MANIFEST")"
assert_jq "mixed: noisy is not in changes" "0" '[.changes[] | select(.golden | contains("_noisy["))] | length'
assert_eq "mixed: top 1 still writes one montage" "1" "$(find "$REPO/build/paparazzi-review" -type f 2>/dev/null | wc -l | tr -d ' ')"
check_change "mixed changed" "$G_CHANGED" "HomeScreenshots" "changed" \
  '{"heightPx":2400,"name":"Mid Phone","widthPx":1080}' "null" "dark" \
  "before/$G_CHANGED" "after/$G_CHANGED"
check_change "mixed added" "$G_ADDED" "HomeScreenshots" "added" "null" "null" "null" \
  "null" "after/$G_ADDED"
check_change "mixed removed" "$G_REMOVED" "HomeScreenshots" "removed" \
  '{"heightPx":1280,"name":"Small Phone","widthPx":768}' "null" "light" \
  "before/$G_REMOVED" "null"
check_change "mixed size change" "$G_SIZE" "HomeScreenshots" "size" \
  '{"heightPx":1280,"name":"Small Phone","widthPx":768}' "null" "light" \
  "before/$G_SIZE" "after/$G_SIZE"
assert_same "mixed: before image is baseline" "$TMP/exp_removed" "$REPO/$CHANGES_REL/before/$G_REMOVED"
assert_same "mixed: after image is recorded" "$TMP/exp_changed" "$REPO/$CHANGES_REL/after/$G_CHANGED"
expected_img "$TMP/exp_changed_before" 2 2 10
assert_same "mixed: changed before image is baseline" "$TMP/exp_changed_before" "$REPO/$CHANGES_REL/before/$G_CHANGED"
assert_same "mixed: added after image" "$TMP/exp_added" "$REPO/$CHANGES_REL/after/$G_ADDED"
assert_no_file "mixed: added has no before image" "$REPO/$CHANGES_REL/before/$G_ADDED"
assert_no_file "mixed: removed has no after image" "$REPO/$CHANGES_REL/after/$G_REMOVED"
assert_no_file "mixed: noisy has no before image" "$REPO/$CHANGES_REL/before/$G_NOISY"
assert_no_file "mixed: noisy has no after image" "$REPO/$CHANGES_REL/after/$G_NOISY"
assert_repo_clean "mixed"

# ============================================================================
# nothing changed; folder is still written with an empty changes list
# ============================================================================
new_repo
G_A="$HOME_IMG/com.example.home_HomeScreenshots_homeDark.png"
G_B="snapshots/images/com.example.other_OtherScreenshots_thingLight.png"
put_img "$G_A" 2 2 10
put_img "$G_B" 2 2 10
commit_all base
run_repo --changes "$CHANGES_REL"
assert_rc "nothing changed: exits 0" 0
assert_contains "nothing changed: hooray" "$OUT" "hooray"
MANIFEST="$REPO/$CHANGES_REL/manifest.json"
assert_file "nothing changed: manifest written" "$MANIFEST"
assert_jq "nothing changed: incomplete false" "false" '.incomplete'
assert_jq "nothing changed: unchanged all" "2" '.unchanged'
assert_jq "nothing changed: no rounding noise" "0" '.roundingNoise'
assert_jq "nothing changed: empty changes" "0" '.changes | length'
assert_repo_clean "nothing changed"

# relative to the caller's directory, not the repo root
mkdir -p "$REPO/sub"
run_from "$REPO/sub" --repo "$REPO" --no-record --changes build/callerout
assert_rc "changes dir relative to caller: exits 0" 0
assert_file "changes dir relative to caller: in caller dir" "$REPO/sub/build/callerout/manifest.json"
assert_no_file "changes dir relative to caller: not at repo root" "$REPO/build/callerout/manifest.json"

# ============================================================================
# unchanged whole and scoped to a module task
# ============================================================================
new_repo
G_H1="$HOME_IMG/com.example.home_HomeScreenshots_home.png"
G_H2="$HOME_IMG/com.example.home_HomeScreenshots_about.png"
G_O1="$OTHER_IMG/com.example.other_OtherScreenshots_other.png"
put_img "$G_H1" 2 2 10
put_img "$G_H2" 2 2 10
put_img "$G_O1" 2 2 10
commit_all base
run_repo --changes "$CHANGES_REL"
assert_rc "unchanged whole: exits 0" 0
MANIFEST="$REPO/$CHANGES_REL/manifest.json"
assert_jq "unchanged whole: counts every HEAD golden" "3" '.unchanged'
assert_contains "unchanged whole: default task" "$(cat "$GRADLE_LOG")" "cleanRecordPaparazziDebug --continue"

: >"$GRADLE_LOG"
run_repo --changes "$CHANGES_REL" ":features:home:screenshot:cleanRecordPaparazziDebug"
assert_rc "unchanged module task: exits 0" 0
assert_jq "unchanged module task: counts only that module" "2" '.unchanged'
assert_contains "unchanged module task: task passed" "$(cat "$GRADLE_LOG")" ":features:home:screenshot:cleanRecordPaparazziDebug"

: >"$GRADLE_LOG"
run_repo --changes "$CHANGES_REL" ":no:screenshots:recordPaparazziDebug"
assert_rc "unchanged missing module folder: exits 0" 0
assert_jq "unchanged missing module folder: counts all" "3" '.unchanged'

# ============================================================================
# a previous changes folder is replaced; an empty foreign folder is fine
# ============================================================================
new_repo
G_X="$HOME_IMG/com.example.home_HomeScreenshots_x.png"
put_img "$G_X" 2 2 10
commit_all base
expected_img "$TMP/exp_x" 2 2 13
cat >"$RECORD_ACTIONS" <<ACTIONS
cp "$TMP/exp_x" "$REPO/$G_X"
ACTIONS
run_repo --changes "$CHANGES_REL"
assert_rc "previous folder: first run exits 0" 0
MANIFEST="$REPO/$CHANGES_REL/manifest.json"
assert_file "previous folder: first image written" "$REPO/$CHANGES_REL/after/$G_X"
assert_jq "previous folder: first manifest has one change" "1" '.changes | length'
: >"$RECORD_ACTIONS"
mkdir -p "$REPO/$CHANGES_REL"
printf 'stale\n' >"$REPO/$CHANGES_REL/stale.txt"
mkdir -p "$REPO/build/empty-foreign"
run_repo --changes build/empty-foreign
assert_rc "empty foreign folder: exits 0" 0
assert_file "empty foreign folder: manifest written" "$REPO/build/empty-foreign/manifest.json"
run_repo --changes "$CHANGES_REL"
assert_rc "previous folder: second run exits 0" 0
assert_no_file "previous folder: stale file cleared" "$REPO/$CHANGES_REL/stale.txt"
assert_no_file "previous folder: old image cleared" "$REPO/$CHANGES_REL/after/$G_X"
MANIFEST="$REPO/$CHANGES_REL/manifest.json"
assert_jq "previous folder: manifest replaced" "0" '.changes | length'
assert_repo_clean "previous folder"

# ============================================================================
# a foreign non-empty folder is refused and left untouched, recording not run
# ============================================================================
new_repo
G_F="$HOME_IMG/com.example.home_HomeScreenshots_f.png"
put_img "$G_F" 2 2 10
commit_all base
mkdir -p "$REPO/build/foreign"
printf 'keep me\n' >"$REPO/build/foreign/keep.txt"
run_repo --changes build/foreign
assert_rc "foreign folder: refused" 1
assert_contains "foreign folder: says why" "$ERR" "manifest"
assert_eq "foreign folder: file untouched" "keep me" "$(cat "$REPO/build/foreign/keep.txt")"
assert_no_file "foreign folder: no manifest" "$REPO/build/foreign/manifest.json"
assert_eq "foreign folder: recording not run" "" "$(cat "$GRADLE_LOG")"

mkdir -p "$REPO/build/wrongformat"
printf 'keep too\n' >"$REPO/build/wrongformat/keep.txt"
printf '{"format":"not-screenshot-changes","version":1}\n' >"$REPO/build/wrongformat/manifest.json"
run_repo --changes build/wrongformat
assert_rc "wrong format folder: refused" 1
assert_eq "wrong format folder: file untouched" "keep too" "$(cat "$REPO/build/wrongformat/keep.txt")"
assert_eq "wrong format folder: manifest untouched" "not-screenshot-changes" \
  "$(jq -r .format "$REPO/build/wrongformat/manifest.json")"
assert_eq "wrong format folder: recording not run" "" "$(cat "$GRADLE_LOG")"

mkdir -p "$REPO/build/bareignore"
printf '*\n' >"$REPO/build/bareignore/.gitignore"
printf 'keep bare\n' >"$REPO/build/bareignore/keep.txt"
run_repo --changes build/bareignore
assert_rc "bare ignore folder: refused" 1
assert_eq "bare ignore folder: keep untouched" "keep bare" "$(cat "$REPO/build/bareignore/keep.txt")"
assert_eq "bare ignore folder: .gitignore untouched" "*" "$(cat "$REPO/build/bareignore/.gitignore")"
assert_no_file "bare ignore folder: no manifest" "$REPO/build/bareignore/manifest.json"
assert_eq "bare ignore folder: recording not run" "" "$(cat "$GRADLE_LOG")"
assert_repo_clean "foreign folders"

# ============================================================================
# unresolvable committed baseline: empty and still an LFS pointer
# ============================================================================
new_repo
G_EMPTY="$HOME_IMG/com.example.home_HomeScreenshots_empty.png"
G_PTR="$HOME_IMG/com.example.home_HomeScreenshots_ptr.png"
mkdir -p "$REPO/$(dirname "$G_EMPTY")"
: >"$REPO/$G_EMPTY"
put_pointer "$G_PTR" "deadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeefdeadbeef" 12
commit_all base
expected_img "$TMP/exp_empty_new" 2 2 13
cat >"$RECORD_ACTIONS" <<ACTIONS
cp "$TMP/exp_empty_new" "$REPO/$G_EMPTY"
cp "$TMP/exp_empty_new" "$REPO/$G_PTR"
ACTIONS
run_repo --changes "$CHANGES_REL"
assert_rc "unresolvable baseline: exits 1" 1
assert_contains "unresolvable baseline: names the empty image" "$ERR" "$G_EMPTY"
assert_contains "unresolvable baseline: says it is empty" "$ERR" "empty"
assert_contains "unresolvable baseline: names the pointer image" "$ERR" "$G_PTR"
assert_contains "unresolvable baseline: says pointer" "$ERR" "pointer"
assert_no_file "unresolvable baseline: no manifest" "$REPO/$CHANGES_REL/manifest.json"
assert_no_file "unresolvable baseline: no before image" "$REPO/$CHANGES_REL/before/$G_EMPTY"
assert_repo_clean "unresolvable baseline"
: >"$RECORD_ACTIONS"
run_repo --no-record --changes "$CHANGES_REL"
assert_rc "unresolvable baseline: same folder reused exits 0" 0
assert_file "unresolvable baseline: same folder reused writes manifest" "$REPO/$CHANGES_REL/manifest.json"

# ============================================================================
# LFS pointer baseline is resolved through git lfs smudge, byte-for-byte
# ============================================================================
new_repo
OID="111122223333444455556666777788889999aaaabbbbccccddddeeeeffff0000"
G_LFS="$HOME_IMG/com.example.home_HomeScreenshots_lfs[Small_Phone_(Light)_768x1280].png"
put_pointer "$G_LFS" "$OID" 12
store_lfs "$OID" 2 2 10
commit_all "lfs pointer"
expected_img "$TMP/exp_lfs_after" 2 2 13
cat >"$RECORD_ACTIONS" <<ACTIONS
cp "$TMP/exp_lfs_after" "$REPO/$G_LFS"
ACTIONS
run_repo --changes "$CHANGES_REL"
assert_rc "lfs baseline: exits 0" 0
MANIFEST="$REPO/$CHANGES_REL/manifest.json"
assert_jq "lfs baseline: one change" "1" '.changes | length'
assert_same "lfs baseline: before is the smudged image" "$TMP/lfs/$OID" "$REPO/$CHANGES_REL/before/$G_LFS"
assert_same "lfs baseline: after is the recorded image" "$TMP/exp_lfs_after" "$REPO/$CHANGES_REL/after/$G_LFS"
check_change "lfs baseline" "$G_LFS" "HomeScreenshots" "lfs" \
  '{"heightPx":1280,"name":"Small Phone","widthPx":768}' "null" "light" \
  "before/$G_LFS" "after/$G_LFS"
assert_repo_clean "lfs baseline"

# ============================================================================
# partly failed recording: clean-deleted goldens are not rendered, not removed
# ============================================================================
new_repo
G_PA="$HOME_IMG/com.example.home_HomeScreenshots_a[Small_Phone_(Light)_768x1280].png"
G_PB="$HOME_IMG/com.example.home_HomeScreenshots_b[Small_Phone_(Light)_768x1280].png"
G_PC="$HOME_IMG/com.example.home_HomeScreenshots_c[Small_Phone_(Light)_768x1280].png"
G_PD="$HOME_IMG/com.example.home_HomeScreenshots_d[Small_Phone_(Light)_768x1280].png"
put_img "$G_PA" 2 2 10
put_img "$G_PB" 2 2 10
put_img "$G_PC" 2 2 10
put_img "$G_PD" 2 2 10
commit_all base
expected_img "$TMP/exp_pa" 2 2 13
export FAKE_GRADLE_RC=1
cat >"$RECORD_ACTIONS" <<ACTIONS
cp "$TMP/exp_pa" "$REPO/$G_PA"
rm -f "$REPO/$G_PC"
ACTIONS
rm -f "$REPO/$G_PB"
run_repo --changes "$CHANGES_REL"
assert_rc "partly failed: exits 1" 1
MANIFEST="$REPO/$CHANGES_REL/manifest.json"
assert_file "partly failed: manifest written" "$MANIFEST"
assert_jq "partly failed: incomplete true" "true" '.incomplete'
assert_jq "partly failed: unchanged counts only D" "1" '.unchanged'
assert_jq "partly failed: changes has A changed and B removed" "2" '.changes | length'
assert_jq "partly failed: clean-deleted C is not a change" "0" '[.changes[] | select(.golden == "'"$G_PC"'")] | length'
assert_eq "partly failed: B state" "b" "$(jq -r --arg g "$G_PB" '.changes[] | select(.golden == $g) | .state' "$MANIFEST")"
assert_eq "partly failed: B before" "before/$G_PB" "$(jq -r --arg g "$G_PB" '.changes[] | select(.golden == $g) | .before' "$MANIFEST")"
assert_eq "partly failed: B after null" "null" "$(jq -r --arg g "$G_PB" '.changes[] | select(.golden == $g) | .after' "$MANIFEST")"
assert_contains "partly failed: C listed on stderr as not rendered" "$ERR" "$G_PC"
assert_contains "partly failed: stderr says not rendered" "$ERR" "not rendered"
assert_not_contains "partly failed: B not called not rendered" "$ERR" "$G_PB"
assert_repo_clean "partly failed"

# ============================================================================
# failed recording with nothing changed still writes an incomplete folder
# ============================================================================
new_repo
G_FN1="$HOME_IMG/com.example.home_HomeScreenshots_one.png"
G_FN2="$HOME_IMG/com.example.home_HomeScreenshots_two.png"
put_img "$G_FN1" 2 2 10
put_img "$G_FN2" 2 2 10
commit_all base
export FAKE_GRADLE_RC=1
run_repo --changes "$CHANGES_REL"
assert_rc "failed nothing changed: exits 1" 1
MANIFEST="$REPO/$CHANGES_REL/manifest.json"
assert_file "failed nothing changed: manifest written" "$MANIFEST"
assert_jq "failed nothing changed: incomplete true" "true" '.incomplete'
assert_jq "failed nothing changed: unchanged all" "2" '.unchanged'
assert_jq "failed nothing changed: changes empty" "0" '.changes | length'
assert_repo_clean "failed nothing changed"

# ============================================================================
# golden name forms in the manifest
# ============================================================================
new_repo
commit_all base
N1="snapshots/images/net.x.preview_HomeScreenshots_homeLoading[Mid_Phone_(Dark)_1080x2400].png"
N2="snapshots/images/net.x.preview_ShelfLargeTextScreenshots_shelfPages[Small_Phone_(Light)_(Large_Text)_768x1280].png"
N3="snapshots/images/net.x.preview_BoundaryScreenshots_wideLongNames[Wide_Boundary_840_(Dark)_840x760].png"
N4="snapshots/images/net.x.preview_BoundaryScreenshots_wideLongNames[Tight_(Light)_1680x1800].png"
N5="snapshots/images/com.x.previews.components_CollageScreenshots_collageImagesDark.png"
N6="snapshots/images/net.x.preview_ShelfLargeTextScreenshots_shelfPages[Small_Phone_(Light)_(Full_List)_768x1280].png"
N7="snapshots/images/net.x.preview_HomeScreenshots_homeLoading[Small_Phone_(Dark)_(Landscape)_768x1280].png"
N8="snapshots/images/net.x.preview_HomeScreenshots_homeLoading[Small_Phone_(Dark)_(Portrait)_768x1280].png"
N9="snapshots/images/net.x.preview_HomeScreenshots_homeLoading[Small_Phone_(Light)_(Large_Text)_(Landscape)_768x1280].png"
N10="snapshots/images/net.x.preview_HomeScreenshots_home[Small_Phone_(Light)_768x1280]_x.png"
N11="snapshots/images/net.x.preview_HomeScreenshots_mystery[Weird_Label].png"
N12="snapshots/images/com.x.previews.components_CollageScreenshots_collageImagesLight.png"
N13="snapshots/images/net.x.preview_HomeScreenshots_nameless[Mid_Phone_1080x2400].png"
for f in "$N1" "$N2" "$N3" "$N4" "$N5" "$N6" "$N7" "$N8" "$N9" "$N10" "$N11" "$N12" "$N13"; do
  mkdir -p "$REPO/$(dirname "$f")"
  printf '2 2\n10\n' >"$REPO/$f"
done
run_repo --no-record --changes "$CHANGES_REL"
assert_rc "name forms: exits 0" 0
MANIFEST="$REPO/$CHANGES_REL/manifest.json"
assert_jq "name forms: all thirteen added" "13" '.changes | length'
check_change "name form 1" "$N1" "HomeScreenshots" "homeLoading" \
  '{"heightPx":2400,"name":"Mid Phone","widthPx":1080}' "null" "dark" "null" "after/$N1"
check_change "name form 2" "$N2" "ShelfLargeTextScreenshots" "shelfPages" \
  '{"heightPx":1280,"name":"Small Phone","widthPx":768}' "Large Text" "light" "null" "after/$N2"
check_change "name form 3" "$N3" "BoundaryScreenshots" "wideLongNames" \
  '{"heightPx":760,"name":"Wide Boundary 840","widthPx":840}' "null" "dark" "null" "after/$N3"
check_change "name form 4" "$N4" "BoundaryScreenshots" "wideLongNames" \
  '{"heightPx":1800,"name":"Tight","widthPx":1680}' "null" "light" "null" "after/$N4"
check_change "name form 5" "$N5" "CollageScreenshots" "collageImages" \
  "null" "null" "dark" "null" "after/$N5"
check_change "name form 6" "$N6" "ShelfLargeTextScreenshots" "shelfPages" \
  '{"heightPx":1280,"name":"Small Phone","widthPx":768}' "Full List" "light" "null" "after/$N6"
check_change "name form 7" "$N7" "HomeScreenshots" "homeLoading" \
  '{"heightPx":1280,"name":"Small Phone","widthPx":768}' "Landscape" "dark" "null" "after/$N7"
check_change "name form 8" "$N8" "HomeScreenshots" "homeLoading" \
  '{"heightPx":1280,"name":"Small Phone","widthPx":768}' "Portrait" "dark" "null" "after/$N8"
check_change "name form 9" "$N9" "HomeScreenshots" "homeLoading" \
  '{"heightPx":1280,"name":"Small Phone","widthPx":768}' "Large Text Landscape" "light" "null" "after/$N9"
check_change "name form 10" "$N10" "HomeScreenshots" "home_x" \
  '{"heightPx":1280,"name":"Small Phone","widthPx":768}' "null" "light" "null" "after/$N10"
check_change "name form 11" "$N11" "HomeScreenshots" "mystery" \
  '{"heightPx":null,"name":"Weird Label","widthPx":null}' "null" "null" "null" "after/$N11"
check_change "name form 12" "$N12" "CollageScreenshots" "collageImages" \
  "null" "null" "light" "null" "after/$N12"
check_change "name form 13" "$N13" "HomeScreenshots" "nameless" \
  '{"heightPx":2400,"name":"Mid Phone","widthPx":1080}' "null" "null" "null" "after/$N13"
assert_repo_clean "name forms"

# ============================================================================
# without the option: old default task, no folder, old output
# ============================================================================
new_repo
G_OLD="$HOME_IMG/com.example.home_HomeScreenshots_old.png"
put_img "$G_OLD" 2 2 10
commit_all base
run_repo
assert_rc "no option: exits 0" 0
assert_contains "no option: old default task" "$(cat "$GRADLE_LOG")" "recordPaparazziDebug --continue"
assert_contains "no option: stdout unchanged" "$OUT" "hooray"
assert_no_file "no option: no changes folder" "$REPO/$CHANGES_REL"
assert_repo_clean "no option"

# ============================================================================
# fault fixed: a missing golden is removed, not ranked against a stale image
# ============================================================================
new_repo
G_MA="$HOME_IMG/com.example.home_HomeScreenshots_a[Small_Phone_(Light)_768x1280].png"
G_MZ="$HOME_IMG/com.example.home_HomeScreenshots_z[Small_Phone_(Light)_768x1280].png"
put_img "$G_MA" 2 2 10
put_img "$G_MZ" 2 2 20
commit_all base
expected_img "$TMP/exp_ma" 2 2 13
cp "$TMP/exp_ma" "$REPO/$G_MA"
rm -f "$REPO/$G_MZ"
run_repo --no-record
assert_rc "removed fault: exits 0" 0
assert_contains "removed fault: A ranked" "$OUT" "golden: $G_MA"
assert_not_contains "removed fault: removed B not ranked" "$OUT" "golden: $G_MZ"
assert_contains "removed fault: removed heading" "$OUT" "removed"
assert_contains "removed fault: removed path listed" "$OUT" "$G_MZ"
assert_not_contains "removed fault: no changes folder" "$OUT" "Changes folder"
assert_no_file "removed fault: no changes dir" "$REPO/$CHANGES_REL"
assert_repo_clean "removed fault"

# ============================================================================
# fault fixed: a staged rename keeps the old name as removed and new as added
# ============================================================================
new_repo
G_RN_OLD="$HOME_IMG/com.example.home_HomeScreenshots_old[Small_Phone_(Light)_768x1280].png"
G_RN_NEW="$HOME_IMG/com.example.home_HomeScreenshots_new[Small_Phone_(Light)_768x1280].png"
put_img "$G_RN_OLD" 2 2 10
commit_all base
g -C "$REPO" mv "$G_RN_OLD" "$G_RN_NEW"
run_repo --no-record
assert_rc "rename fault: exits 0" 0
assert_contains "rename fault: removed heading" "$OUT" "removed"
assert_contains "rename fault: old name listed removed" "$OUT" "$G_RN_OLD"
assert_contains "rename fault: new name listed added" "$OUT" "$G_RN_NEW"
assert_not_contains "rename fault: old name not ranked" "$OUT" "golden: $G_RN_OLD"
assert_not_contains "rename fault: new name not ranked" "$OUT" "golden: $G_RN_NEW"
assert_repo_clean "rename fault"

# ============================================================================
# fault fixed: a staged new golden is added and removed from the index on restore
# ============================================================================
new_repo
G_SN_CH="$HOME_IMG/com.example.home_HomeScreenshots_changed[Small_Phone_(Light)_768x1280].png"
G_SN_NEW="$HOME_IMG/com.example.home_HomeScreenshots_staged.png"
put_img "$G_SN_CH" 2 2 10
commit_all base
expected_img "$TMP/exp_sn_ch" 2 2 13
cp "$TMP/exp_sn_ch" "$REPO/$G_SN_CH"
put_img "$G_SN_NEW" 2 2 50
g -C "$REPO" add "$G_SN_NEW"
run_repo --no-record
assert_rc "staged new fault: exits 0" 0
assert_contains "staged new fault: changed golden ranked" "$OUT" "golden: $G_SN_CH"
assert_contains "staged new fault: staged new listed added" "$OUT" "$G_SN_NEW"
assert_no_file "staged new fault: staged new removed from worktree" "$REPO/$G_SN_NEW"
assert_eq "staged new fault: staged new removed from index" "" "$(g -C "$REPO" ls-files -- "$G_SN_NEW")"
assert_repo_clean "staged new fault"

# ============================================================================
# item 1: an earlier changes folder inside the checkout is ignored by git
# ============================================================================
new_repo
G_REV="$HOME_IMG/com.example.home_HomeScreenshots_rev.png"
put_img "$G_REV" 2 2 10
commit_all base
expected_img "$TMP/exp_rev" 2 2 13
cat >"$RECORD_ACTIONS" <<ACTIONS
cp "$TMP/exp_rev" "$REPO/$G_REV"
ACTIONS
run_repo --changes review-a
assert_rc "review folder a: exits 0" 0
assert_eq "review folder a: .gitignore has marker and *" \
  "$(printf '%s\n*' '# screenshot-changes: written by paparazzi-diff.sh')" \
  "$(cat "$REPO/review-a/.gitignore")"
assert_file "review folder a: manifest written" "$REPO/review-a/manifest.json"
assert_same "review folder a: after image written" "$TMP/exp_rev" "$REPO/review-a/after/$G_REV"
cp -R "$REPO/review-a" "$TMP/review-a-saved"
: >"$RECORD_ACTIONS"
run_repo --no-record --changes review-b
assert_rc "review folder b: exits 0" 0
assert_not_contains "review folder b: earlier folder not listed" "$OUT" "review-a"
assert_eq "review folder a: intact after review-b" "" \
  "$(diff -r "$TMP/review-a-saved" "$REPO/review-a" 2>&1)"
assert_file "review folder b: manifest written" "$REPO/review-b/manifest.json"
run_repo --no-record
assert_rc "review folders plain run: exits 0" 0
assert_not_contains "review folders plain run: review-a not listed" "$OUT" "review-a"
assert_not_contains "review folders plain run: review-b not listed" "$OUT" "review-b"
assert_eq "review folder a: intact after plain run" "" \
  "$(diff -r "$TMP/review-a-saved" "$REPO/review-a" 2>&1)"
assert_repo_clean "review folders"

# ============================================================================
# item 2: without --changes, a pointer ranks at 100% and an empty baseline is skipped
# ============================================================================
new_repo
G_OPT_PTR="$HOME_IMG/com.example.home_HomeScreenshots_ptr.png"
G_OPT_EMPTY="$HOME_IMG/com.example.home_HomeScreenshots_empty.png"
put_pointer "$G_OPT_PTR" "aaaabbbbccccddddeeeeffff0000111122223333444455556666777788889999" 12
mkdir -p "$REPO/$(dirname "$G_OPT_EMPTY")"
: >"$REPO/$G_OPT_EMPTY"
commit_all base
expected_img "$TMP/exp_opt_new" 2 2 13
cp "$TMP/exp_opt_new" "$REPO/$G_OPT_PTR"
cp "$TMP/exp_opt_new" "$REPO/$G_OPT_EMPTY"
run_repo --no-record
assert_rc "unresolved pointer default: exits 0" 0
assert_contains "no option pointer: ranked" "$OUT" "golden: $G_OPT_PTR"
assert_contains "no option pointer: ranked at 100%" "$OUT" "100.00%"
assert_not_contains "no option empty: skipped" "$OUT" "golden: $G_OPT_EMPTY"
assert_not_contains "no option pointer: not nothing diverged" "$OUT" "No existing golden diverged visibly."
assert_repo_clean "unresolved pointer default"

new_repo
G_ONLY_EMPTY="$HOME_IMG/com.example.home_HomeScreenshots_only_empty.png"
mkdir -p "$REPO/$(dirname "$G_ONLY_EMPTY")"
: >"$REPO/$G_ONLY_EMPTY"
commit_all base
cp "$TMP/exp_opt_new" "$REPO/$G_ONLY_EMPTY"
run_repo --no-record
assert_rc "unresolved empty default: exits 0" 0
assert_contains "unresolved empty default: nothing diverged" "$OUT" "No existing golden diverged visibly."
assert_not_contains "unresolved empty default: not ranked" "$OUT" "golden: $G_ONLY_EMPTY"
assert_repo_clean "unresolved empty default"

# ============================================================================
# item 3: a failed write to the changes folder writes no manifest and restores
# ============================================================================
FAIL_BIN="$TMP/failbin"
mkdir -p "$FAIL_BIN"
cat >"$FAIL_BIN/cp" <<STUB
#!/bin/sh
for a in "\$@"; do
  case "\$a" in *"\$FAIL_CP_MATCH"*) echo "cp: simulated failure for \$a" >&2; exit 1 ;; esac
done
exec "$REAL_CP" "\$@"
STUB
chmod +x "$FAIL_BIN/cp"
new_repo
G_CPFAIL="$HOME_IMG/com.example.home_HomeScreenshots_cpfail.png"
put_img "$G_CPFAIL" 2 2 10
commit_all base
expected_img "$TMP/exp_cpfail" 2 2 13
cat >"$RECORD_ACTIONS" <<ACTIONS
cp "$TMP/exp_cpfail" "$REPO/$G_CPFAIL"
ACTIONS
( cd "$REPO" && PATH="$FAIL_BIN:$STUB_BIN:$ORIG_PATH" FAIL_CP_MATCH="review-fail/after/" \
    bash "$PAPARAZZI" --repo "$REPO" --changes review-fail ) >"$TMP/out" 2>"$TMP/err" </dev/null
RC=$?
OUT="$(cat "$TMP/out")"
ERR="$(cat "$TMP/err")"
assert_rc "failed write: exits 1" 1
assert_contains "failed write: names the after file" "$ERR" "$REPO/review-fail/after/$G_CPFAIL"
assert_no_file "failed write: no manifest" "$REPO/review-fail/manifest.json"
assert_no_file "failed write: no manifest temp" "$REPO/review-fail/.manifest.json.tmp"
assert_repo_clean "failed write"
: >"$RECORD_ACTIONS"
run_repo --no-record --changes review-fail
assert_rc "failed write: same folder reused exits 0" 0
assert_file "failed write: same folder reused writes manifest" "$REPO/review-fail/manifest.json"

# ============================================================================
# item 4: a failed restore is reported and fails the run
# ============================================================================
new_repo
G_RF="$HOME_IMG/com.example.home_HomeScreenshots_restorefail.png"
G_RF_ADD="$HOME_IMG/com.example.home_HomeScreenshots_restorefail_added.png"
put_img "$G_RF" 2 2 10
commit_all base
expected_img "$TMP/exp_rf" 2 2 13
cat >"$RECORD_ACTIONS" <<ACTIONS
cp "$TMP/exp_rf" "$REPO/$G_RF"
cp "$TMP/exp_rf" "$REPO/$G_RF_ADD"
git -C "$REPO" add "$G_RF_ADD"
: > "$REPO/.git/index.lock"
ACTIONS
run_repo
assert_rc "failed restore: exits 1" 1
assert_contains "failed restore: git error shown" "$ERR" "index.lock"
assert_contains "failed restore: says not restored" "$ERR" "NOT restored"
assert_not_contains "failed restore: no restored message" "$OUT" "(goldens restored"

# ============================================================================
# item 5: an interrupted recording stops Gradle, restores and exits 128+signal
# ============================================================================
for pair in TERM:143 INT:130 HUP:129; do
  sig="${pair%%:*}"
  want="${pair##*:}"
  new_repo
  G_SIG="$HOME_IMG/com.example.home_HomeScreenshots_sig[Small_Phone_(Light)_768x1280].png"
  put_img "$G_SIG" 2 2 10
  commit_all base
  cat >"$RECORD_ACTIONS" <<ACTIONS
rm -f "$REPO/$G_SIG"
ppid="\$(ps -o ppid= -p \$\$ | tr -d ' ')"
kill -$sig "\$ppid"
sleep 1
printf 'late\n' > "$REPO/$G_SIG.late"
ACTIONS
  run_repo --changes review-sig
  assert_rc "signal $sig: exit 128+signal" "$want"
  expected_img "$TMP/exp_sig_base" 2 2 10
  assert_same "signal $sig: deleted golden restored" "$TMP/exp_sig_base" "$REPO/$G_SIG"
  assert_no_file "signal $sig: Gradle stopped before late write" "$REPO/$G_SIG.late"
  assert_no_file "signal $sig: no manifest" "$REPO/review-sig/manifest.json"
  assert_repo_clean "signal $sig"
  : >"$RECORD_ACTIONS"
  run_repo --changes review-sig
  assert_rc "signal $sig: same folder reused exits 0" 0
  assert_file "signal $sig: same folder reused writes manifest" "$REPO/review-sig/manifest.json"
  assert_repo_clean "signal $sig reuse"
done

# ============================================================================
# item 6: --keep keeps changed, added and removed goldens, index untouched
# ============================================================================
new_repo
G_K_CH="$HOME_IMG/com.example.home_HomeScreenshots_keep_changed.png"
G_K_ADD="$HOME_IMG/com.example.home_HomeScreenshots_keep_added.png"
G_K_RM="$HOME_IMG/com.example.home_HomeScreenshots_keep_removed.png"
put_img "$G_K_CH" 2 2 10
put_img "$G_K_RM" 2 2 10
commit_all base
expected_img "$TMP/exp_keep" 2 2 13
cat >"$RECORD_ACTIONS" <<ACTIONS
cp "$TMP/exp_keep" "$REPO/$G_K_CH"
cp "$TMP/exp_keep" "$REPO/$G_K_ADD"
git -C "$REPO" add "$G_K_ADD"
rm -f "$REPO/$G_K_RM"
ACTIONS
run_repo --keep
assert_rc "keep without changes: exits 0" 0
assert_same "keep without changes: changed stays" "$TMP/exp_keep" "$REPO/$G_K_CH"
assert_same "keep without changes: added stays" "$TMP/exp_keep" "$REPO/$G_K_ADD"
assert_no_file "keep without changes: removed stays removed" "$REPO/$G_K_RM"
assert_eq "keep without changes: index untouched" "$G_K_ADD" "$(g -C "$REPO" diff --cached --name-only)"
assert_not_contains "keep without changes: no restore line" "$OUT" "(goldens restored"

new_repo
put_img "$G_K_CH" 2 2 10
put_img "$G_K_RM" 2 2 10
commit_all base
cat >"$RECORD_ACTIONS" <<ACTIONS
cp "$TMP/exp_keep" "$REPO/$G_K_CH"
cp "$TMP/exp_keep" "$REPO/$G_K_ADD"
git -C "$REPO" add "$G_K_ADD"
rm -f "$REPO/$G_K_RM"
ACTIONS
run_repo --changes "$CHANGES_REL" --keep
assert_rc "keep with changes: exits 0" 0
assert_same "keep with changes: changed stays" "$TMP/exp_keep" "$REPO/$G_K_CH"
assert_same "keep with changes: added stays" "$TMP/exp_keep" "$REPO/$G_K_ADD"
assert_no_file "keep with changes: removed stays removed" "$REPO/$G_K_RM"
assert_eq "keep with changes: index untouched" "$G_K_ADD" "$(g -C "$REPO" diff --cached --name-only)"
assert_not_contains "keep with changes: no restore line" "$OUT" "(goldens restored"
MANIFEST="$REPO/$CHANGES_REL/manifest.json"
assert_jq "keep with changes: three changes" "3" '.changes | length'
assert_file "keep with changes: changed after image" "$REPO/$CHANGES_REL/after/$G_K_CH"
assert_file "keep with changes: added after image" "$REPO/$CHANGES_REL/after/$G_K_ADD"
assert_file "keep with changes: removed before image" "$REPO/$CHANGES_REL/before/$G_K_RM"

# ============================================================================
# real ImageMagick: 2/255 is rounding noise, 3/255 is a change
# ============================================================================
if [ -n "$REAL_MAGICK" ] && [ -n "$REAL_COMPARE" ]; then
  REAL_BIN="$TMP/real-bin"
  mkdir -p "$REAL_BIN"
  ln -sf "$REAL_MAGICK" "$REAL_BIN/magick"
  ln -sf "$REAL_COMPARE" "$REAL_BIN/compare"
  new_repo
  mkdir -p "$REPO/$HOME_IMG"
  G_RNOISE="$HOME_IMG/com.example.home_HomeScreenshots_noise[Small_Phone_(Light)_200x200].png"
  G_RKEEP="$HOME_IMG/com.example.home_HomeScreenshots_keep[Small_Phone_(Light)_200x200].png"
  "$REAL_MAGICK" -size 4x4 xc:black "$REPO/$G_RNOISE"
  "$REAL_MAGICK" -size 4x4 xc:black "$REPO/$G_RKEEP"
  commit_all "real pngs"
  "$REAL_MAGICK" -size 4x4 xc:'rgb(2,2,2)' "$REPO/$G_RNOISE"
  "$REAL_MAGICK" -size 4x4 xc:'rgb(3,3,3)' "$REPO/$G_RKEEP"
  ( cd "$REPO" && PATH="$REAL_BIN:$STUB_BIN:$ORIG_PATH" bash "$PAPARAZZI" --repo "$REPO" \
      --no-record --changes "$CHANGES_REL" ) >"$TMP/out" 2>"$TMP/err" </dev/null
  RC=$?
  OUT="$(cat "$TMP/out")"
  ERR="$(cat "$TMP/err")"
  assert_rc "real magick: exits 0" 0
  MANIFEST="$REPO/$CHANGES_REL/manifest.json"
  assert_file "real magick: manifest written" "$MANIFEST"
  assert_jq "real magick: 2/255 left out as rounding noise" "1" '.roundingNoise'
  assert_jq "real magick: 3/255 kept as a change" "1" '.changes | length'
  assert_jq "real magick: keep is the change" "$G_RKEEP" '.changes[0].golden'
  assert_no_file "real magick: noise has no image" "$REPO/$CHANGES_REL/after/$G_RNOISE"
  assert_file "real magick: keep has an image" "$REPO/$CHANGES_REL/after/$G_RKEEP"
  assert_repo_clean "real magick"
else
  echo "skip: real ImageMagick not available; 2/255 vs 3/255 not tested"
fi

echo "paparazzi-diff-test: $PASSED passed, $FAILED failed"
[ "$FAILED" -eq 0 ]
