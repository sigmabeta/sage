#!/usr/bin/env bash
#
# paparazzi-diff.sh — re-render the Paparazzi goldens and report which screenshots
# diverged most from the committed baseline, ranked by AE% (the fraction of pixels
# that differ by more than 2/255 in some channel). Smaller differences are rounding
# noise between machines; screenshots with nothing larger are counted, not ranked.
#
# For the top-N divergent screenshots it writes a 3-up montage (golden | diff | new)
# under build/paparazzi-review/ and prints its path so you can eyeball the change.
# Non-destructive: the regenerated goldens are reverted to the committed baseline
# afterward (pass --keep to keep them, e.g. when you've decided to re-record).
#
# With --changes <dir> (needs jq) it also writes a folder holding the untouched before
# and after image of every changed, added and removed screenshot, plus manifest.json
# describing them; see scripts/paparazzi-diff.md. The default task is then
# cleanRecordPaparazziDebug, so goldens of deleted tests go away too.
#
# If the record task fails, whatever was recorded is still ranked (and restored), and the
# script exits 1.
#
# Usage:
#   scripts/dev/paparazzi-diff.sh [--repo <dir>] [--keep] [--no-record] [--top N]
#                                 [--changes <dir>] [gradle-task]
#     (or sage/scripts/paparazzi-diff.sh). Run from anywhere inside the app's checkout: the repo
#     to review is the one containing the current directory, or the app itself when the current
#     directory is inside its sage/ submodule or in no checkout. --repo <dir> acts on that
#     checkout instead, and --repo . acts on SAGE itself (scripts/README.md).
#     --changes <dir>  write the changes folder (relative to the caller's directory) and
#                      manifest.json; needs jq.
#     gradle-task      defaults to recordPaparazziDebug (all screenshot modules), or to
#                      cleanRecordPaparazziDebug with --changes. Pass a scoped task to narrow
#                      it, e.g. :features:home:screenshot:recordPaparazziDebug
#
set -u
set -m   # each background job gets its own process group, so an interrupted Gradle can be stopped

src="${BASH_SOURCE[0]}"
while [ -L "$src" ]; do l="$(readlink "$src")"; case "$l" in /*) src="$l" ;; *) src="$(dirname "$src")/$l" ;; esac; done
HERE="$(cd "$(dirname "$src")" && pwd -P)"
# shellcheck source=lib/app.sh
. "$HERE/lib/app.sh"

CALLER_PWD="$PWD"
REPO_ROOT=""
REPO_ARG=""
KEEP=0
TOP=5
NORECORD=0
FAILED=0
CHANGES_ARG=""
TASK=""
GRADLE_PID=""
restore_head=()
added=()
while [ $# -gt 0 ]; do
  case "$1" in
    --repo)      REPO_ARG="${2:?--repo needs a directory}"; shift 2 ;;
    --keep)      KEEP=1; shift ;;
    --no-record) NORECORD=1; shift ;;   # skip gradle; rank whatever renders are already in the tree
    --top)       shift; TOP="${1:?--top needs a number}"; shift ;;
    --changes)   CHANGES_ARG="${2:?--changes needs a directory}"; shift 2 ;;
    *)           TASK="$1"; shift ;;
  esac
done
if [ -z "$TASK" ]; then
  if [ -n "$CHANGES_ARG" ]; then TASK="cleanRecordPaparazziDebug"; else TASK="recordPaparazziDebug"; fi
fi

CHANGES=""
if [ -n "$CHANGES_ARG" ]; then
  case "$CHANGES_ARG" in
    /*) CHANGES="$CHANGES_ARG" ;;
    *)  CHANGES="$CALLER_PWD/$CHANGES_ARG" ;;
  esac
fi

if [ -n "$REPO_ARG" ]; then
  REPO_ROOT="$REPO_ARG"
  [ -d "$REPO_ROOT" ] || { echo "error: $REPO_ROOT is not a directory" >&2; exit 1; }
  REPO_ROOT="$(cd "$REPO_ROOT" && pwd -P)"
else
  REPO_ROOT="$(sage_app_root "$HERE")" || {
    echo "error: not inside a git repository" >&2; exit 1
  }
fi
cd "$REPO_ROOT" || exit 1

command -v magick  >/dev/null 2>&1 || { echo "error: needs ImageMagick (magick/compare/montage)"; exit 1; }
command -v compare  >/dev/null 2>&1 || { echo "error: needs ImageMagick 'compare'"; exit 1; }
if [ -n "$CHANGES" ]; then
  command -v jq >/dev/null 2>&1 || { echo "error: --changes needs jq" >&2; exit 1; }
fi

# Passes differences of 3/255 (1.18%) and up; 2/255 is 0.78%.
NOISE='0.9%'

GLOB='snapshots/images/.*\.png$'
CHANGES_MARKER='# screenshot-changes: written by paparazzi-diff.sh'

# Golden label patterns: device name, theme, variants, then WxH; theme and variants are optional.
LABEL_RE='^(.+)_\((Light|Dark)\)((_\([^()]*\))*)_([0-9]+)x([0-9]+)$'
LABEL_PLAIN_RE='^([^()]+)((_\([^()]*\))*)_([0-9]+)x([0-9]+)$'

# validate_changes_dir <dir>: a non-empty folder may only be replaced when it carries our manifest,
# or the marker comment in its .gitignore (an unfinished folder from this script).
validate_changes_dir() {
  local dir="$1" manifest="$1/manifest.json" first=""
  [ -e "$dir" ] || return 0
  if [ ! -d "$dir" ]; then
    echo "error: --changes path is not a directory: $dir" >&2
    return 1
  fi
  [ -z "$(ls -A "$dir" 2>/dev/null)" ] && return 0
  if [ -f "$manifest" ] &&
     jq -e 'type == "object" and .format == "screenshot-changes"' "$manifest" >/dev/null 2>&1; then
    return 0
  fi
  if [ -f "$dir/.gitignore" ]; then
    IFS= read -r first < "$dir/.gitignore" || true
    [ "$first" = "$CHANGES_MARKER" ] && return 0
  fi
  echo "error: --changes directory is not empty and has no screenshot-changes manifest: $dir" >&2
  return 1
}

if [ -n "$CHANGES" ]; then
  validate_changes_dir "$CHANGES" || exit 1
  rm -rf "$CHANGES"
  if ! mkdir -p "$CHANGES"; then
    echo "error: failed to write $CHANGES" >&2; exit 1
  fi
  # Mark the folder as ours and hide it from git right away: an earlier changes folder inside the
  # checkout must never look like new or modified goldens, and an unfinished folder is reusable.
  if ! printf '%s\n*\n' "$CHANGES_MARKER" > "$CHANGES/.gitignore"; then
    echo "error: failed to write $CHANGES/.gitignore" >&2; exit 1
  fi
fi

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

# AE% between two same-named-safe PNGs. Echoes: "<pct> <diffpx> <totalpx>"
ae_pct() {
  local old="$1" new="$2"
  local nw nh ow oh
  read -r nw nh < <(magick identify -format '%w %h' "$new" 2>/dev/null || echo "0 0")
  read -r ow oh < <(magick identify -format '%w %h' "$old" 2>/dev/null || echo "0 0")
  local total=$(( nw * nh ))
  if [ "$total" -eq 0 ] || [ "$nw" != "$ow" ] || [ "$nh" != "$oh" ]; then
    echo "100.0000 ${total:-0} ${total:-0}"; return            # size mismatch ⇒ treat as fully divergent
  fi
  # Count of pixels that differ by more than NOISE in any channel. `compare -metric AE` is NOT usable here: on some
  # ImageMagick builds it reports an absolute-error sum (often in scientific notation), not a pixel
  # count, so parsing it yields nonsense. Instead take the per-channel difference, collapse to the
  # max channel difference per pixel, and count the ones above NOISE (the white fraction of the binary
  # mask times area).
  local ae
  ae="$(magick "$old" "$new" -compose difference -composite -separate -evaluate-sequence max \
    -threshold "$NOISE" -format '%[fx:mean*w*h]' info: 2>/dev/null | awk 'NF { printf "%d", $1 + 0.5 }')"
  ae="${ae:-$total}"                                          # unreadable comparison ⇒ fully divergent, not noise
  awk -v a="$ae" -v t="$total" 'BEGIN{ printf "%.4f %d %d", (t ? 100*a/t : 0), a, t }'
}

is_lfs_pointer() {
  head -n 1 "$1" 2>/dev/null | grep -q -x -F 'version https://git-lfs.github.com/spec/v1'
}

# resolve_head_image <repo path> <dest>: HEAD's blob through git lfs smudge.
# Returns 0 when dest holds an image, 1 when it is empty, 2 when it is still an LFS pointer, and 3
# when the read/write pipeline failed; UNRESOLVED_REASON says why for 1, 2 and 3.
UNRESOLVED_REASON=""
resolve_head_image() {
  local path="$1" dest="$2" pipe_failed=0
  if ! mkdir -p "$(dirname "$dest")"; then
    UNRESOLVED_REASON="cannot create $(dirname "$dest")"; return 3
  fi
  if ! ( set -o pipefail; git show "HEAD:$path" 2>/dev/null | git lfs smudge 2>/dev/null > "$dest" ); then
    pipe_failed=1
  fi
  if [ -s "$dest" ] && is_lfs_pointer "$dest"; then
    UNRESOLVED_REASON="still an LFS pointer"; return 2
  fi
  if [ "$pipe_failed" -ne 0 ]; then UNRESOLVED_REASON="read or write failed"; return 3; fi
  if [ ! -s "$dest" ]; then UNRESOLVED_REASON="empty"; return 1; fi
  return 0
}

# parse_golden <repo path>: fills G_GROUP, G_STATE, G_DEVICE_NAME, G_WIDTH, G_HEIGHT, G_VARIANT,
# G_THEME from a Paparazzi golden name. Empty means null in the manifest.
parse_golden() {
  local path="$1" stem="${1##*/}" label="" suffix="" method="" chain=""
  stem="${stem%.png}"
  G_GROUP=""; G_STATE=""; G_DEVICE_NAME=""; G_WIDTH=""; G_HEIGHT=""; G_VARIANT=""; G_THEME=""
  chain="$stem"
  if [[ "$stem" == *"["*"]"* ]]; then
    label="${stem#*[}"
    label="${label%%]*}"
    suffix="${stem##*]}"
    chain="${stem%%[*}"
  fi
  # Paparazzi joins package, simple class and method with underscores. The package is the first
  # component and contains dots.
  if [[ "$chain" == *_* ]] && [[ "${chain%%_*}" == *.* ]]; then chain="${chain#*_}"; fi
  if [[ "$chain" == *_* ]]; then
    G_GROUP="${chain%%_*}"
    method="${chain#*_}"
  else
    G_GROUP="$chain"
  fi
  G_STATE="$method$suffix"

  if [ -n "$label" ]; then
    local name="" theme="" vstr="" rest="" variants="" w="" h=""
    if [[ "$label" =~ $LABEL_RE ]]; then
      name="${BASH_REMATCH[1]}"
      theme="${BASH_REMATCH[2],,}"
      vstr="${BASH_REMATCH[3]}"
      w="${BASH_REMATCH[5]}"
      h="${BASH_REMATCH[6]}"
    elif [[ "$label" =~ $LABEL_PLAIN_RE ]]; then
      name="${BASH_REMATCH[1]}"
      vstr="${BASH_REMATCH[2]}"
      w="${BASH_REMATCH[4]}"
      h="${BASH_REMATCH[5]}"
    else
      # A label the rules cannot read still gives an entry: its words as the device name.
      G_DEVICE_NAME="${label//_/ }"
    fi
    if [ -n "$w" ]; then
      G_DEVICE_NAME="${name//_/ }"
      G_THEME="$theme"
      G_WIDTH="$w"
      G_HEIGHT="$h"
      rest="$vstr"
      while [[ "$rest" =~ ^_\(([^()]*)\)(.*)$ ]]; do
        variants="${variants:+$variants }${BASH_REMATCH[1]//_/ }"
        rest="${BASH_REMATCH[2]}"
      done
      G_VARIANT="$variants"
    fi
  fi
  if [ -z "$G_THEME" ]; then
    case "$G_STATE" in
      *Light) G_THEME="light"; G_STATE="${G_STATE%Light}" ;;
      *Dark)  G_THEME="dark";  G_STATE="${G_STATE%Dark}" ;;
    esac
  fi
}

fail_write() { # path
  echo "error: failed to write $1" >&2
}

# emit_change <golden> <before-relative-or-empty> <after-relative-or-empty>: one compact JSON object.
emit_change() {
  local path="$1" before="$2" after="$3"
  local width_json="null" height_json="null"
  parse_golden "$path"
  if [ -n "$G_WIDTH" ]; then width_json=$((10#$G_WIDTH)); fi
  if [ -n "$G_HEIGHT" ]; then height_json=$((10#$G_HEIGHT)); fi
  if ! jq -cn \
    --arg golden "$path" \
    --arg group "$G_GROUP" \
    --arg state "$G_STATE" \
    --arg device_name "$G_DEVICE_NAME" \
    --argjson width "$width_json" \
    --argjson height "$height_json" \
    --arg variant "$G_VARIANT" \
    --arg theme "$G_THEME" \
    --arg before "$before" \
    --arg after "$after" \
    '{
       golden: $golden,
       group: $group,
       state: $state,
       device: (if $device_name == "" then null
                else {name: $device_name, widthPx: $width, heightPx: $height} end),
       variant: (if $variant == "" then null else $variant end),
       theme: (if $theme == "" then null else $theme end),
       before: (if $before == "" then null else $before end),
       after: (if $after == "" then null else $after end)
     }' >> "$tmp/changes.ndjson"; then
    fail_write "$CHANGES/manifest.json"
    return 1
  fi
}

restore_goldens() {
  local p failed=0
  if [ "${#restore_head[@]}" -gt 0 ]; then
    if ! git checkout HEAD -- "${restore_head[@]}"; then failed=1; fi
  fi
  for p in "${added[@]+"${added[@]}"}"; do
    if git ls-files --error-unmatch -- "$p" >/dev/null 2>&1; then
      if ! git update-index --force-remove -- "$p"; then failed=1; fi
    fi
    if ! rm -f "$p"; then failed=1; fi
  done
  if [ "$failed" -ne 0 ]; then
    echo "error: goldens were NOT restored" >&2
    return 1
  fi
  return 0
}

# Work out what to restore from the tree as it stands now (used when a signal stops the run before
# the usual classification has run).
collect_restore_state() {
  local p
  local -a now_head=()
  local -A now_diff=() now_in_head=()
  restore_head=()
  added=()
  mapfile -t now_head < <(git ls-tree -r --name-only HEAD | grep -E "$GLOB" || true)
  while IFS= read -r p; do now_diff["$p"]=1; done \
    < <(git diff --name-only --no-renames HEAD -- | grep -E "$GLOB" || true)
  for p in "${now_head[@]+"${now_head[@]}"}"; do
    now_in_head["$p"]=1
    if [ ! -e "$p" ] || [ -n "${now_diff[$p]:-}" ]; then restore_head+=("$p"); fi
  done
  while IFS= read -r p; do
    if [ -f "$p" ] && [ -z "${now_in_head[$p]:-}" ]; then added+=("$p"); fi
  done < <(git ls-files -c -o --exclude-standard | grep -E "$GLOB" || true)
}

stop_gradle() {
  local pid="$GRADLE_PID" i=0
  [ -n "$pid" ] || return 0
  kill -TERM -"$pid" 2>/dev/null || kill -TERM "$pid" 2>/dev/null || true
  while kill -0 "$pid" 2>/dev/null && [ "$i" -lt 40 ]; do
    sleep 0.05
    i=$((i + 1))
  done
  kill -KILL -"$pid" 2>/dev/null || kill -KILL "$pid" 2>/dev/null || true
  wait "$pid" 2>/dev/null || true
  GRADLE_PID=""
}

on_signal() { # name number
  local name="$1" num="$2"
  trap '' HUP INT TERM
  if [ -n "$GRADLE_PID" ]; then stop_gradle; fi
  if [ "$NORECORD" -eq 0 ] && [ "$KEEP" -eq 0 ]; then
    collect_restore_state
    restore_goldens || true
  fi
  exit $((128 + num))
}

trap 'on_signal HUP 1' HUP
trap 'on_signal INT 2' INT
trap 'on_signal TERM 15' TERM

# HEAD's goldens, and those already missing before recording (for failed clean recordings).
head_goldens=()
mapfile -t head_goldens < <(git ls-tree -r --name-only HEAD | grep -E "$GLOB" || true)
declare -A in_head=() missing_before=()
for p in "${head_goldens[@]+"${head_goldens[@]}"}"; do
  in_head["$p"]=1
  [ -e "$p" ] || missing_before["$p"]=1
done

if [ "$NORECORD" -eq 0 ]; then
  echo "▶ recording goldens ($TASK) …"
  # Keep going on failure: Paparazzi writes each golden as its test runs, so one crashing screen
  # (or, with --continue, one failing module) still leaves the rest worth ranking. The run exits 1.
  ./gradlew "$TASK" --continue --console=plain -q </dev/null &
  GRADLE_PID=$!
  wait "$GRADLE_PID"; grc=$?
  GRADLE_PID=""
  if [ "$grc" -ne 0 ]; then
    FAILED=1
    echo "⚠ the record task failed — ranking whatever was recorded; results may be incomplete" >&2
  fi
else
  echo "▶ --no-record: ranking the renders already in the working tree"
fi

# Goldens that differ from HEAD (working tree vs HEAD, staged included; no rename folding, so the
# old name of a staged rename stays visible) and goldens that exist in the working tree now.
diff_goldens=()
mapfile -t diff_goldens < <(git diff --name-only --no-renames HEAD -- | grep -E "$GLOB" || true)
declare -A diff_set=()
for p in "${diff_goldens[@]+"${diff_goldens[@]}"}"; do diff_set["$p"]=1; done

work_goldens=()
declare -A present_after=()
while IFS= read -r p; do
  if [ -f "$p" ]; then
    present_after["$p"]=1
    work_goldens+=("$p")
  fi
done < <(git ls-files -c -o --exclude-standard | grep -E "$GLOB" || true)

# Scope of unchanged for a module task (the task's folder, when it exists).
MODULE_SCOPE=""
case "$TASK" in
  *:*)
    mod="${TASK%:*}"
    mod="${mod#:}"
    mod="${mod//:/\/}"
    if [ -n "$mod" ] && [ -d "$mod" ]; then MODULE_SCOPE="$mod/"; fi ;;
esac

changed_all=()   # HEAD goldens modified on disk (real changes, noise, and unresolved baselines)
real_changed=()  # visible changes: in the manifest and ranked
added=()         # worktree goldens with no baseline in HEAD
removed=()       # HEAD goldens missing afterwards (or missing before a failed recording)
not_rendered=()  # HEAD goldens a failed clean deleted and did not recreate
unresolved=()    # committed images that could not be resolved for --changes
declare -A real_change_set=() noise_set=() removed_set=() notrendered_set=() unresolved_set=()
scores="$tmp/scores"; : > "$scores"
noise=0
read_error=0

for p in "${head_goldens[@]+"${head_goldens[@]}"}"; do
  if [ -z "${present_after[$p]:-}" ]; then
    if [ "$FAILED" -ne 0 ] && [ -z "${missing_before[$p]:-}" ]; then
      not_rendered+=("$p")
      notrendered_set["$p"]=1
    else
      removed+=("$p")
      removed_set["$p"]=1
      if [ -n "$CHANGES" ]; then
        resolve_head_image "$p" "$tmp/base/$p"; res=$?
        if [ "$res" -ne 0 ]; then
          unresolved+=("$p ($UNRESOLVED_REASON)")
          unresolved_set["$p"]=1
        fi
      fi
    fi
    continue
  fi
  [ -n "${diff_set[$p]:-}" ] || continue
  changed_all+=("$p")
  dest="$tmp/base/$p"
  resolve_head_image "$p" "$dest"; res=$?
  if [ "$res" -ne 0 ]; then
    if [ -n "$CHANGES" ]; then
      unresolved+=("$p ($UNRESOLVED_REASON)")
      unresolved_set["$p"]=1
      continue
    fi
    if [ "$res" -eq 1 ]; then continue; fi                       # empty baseline: skipped
    if [ "$res" -eq 2 ]; then :; else                            # pointer: ranked against it
      echo "error: failed to read committed image: $p ($UNRESOLVED_REASON)" >&2
      read_error=1
      continue
    fi
  fi
  if ! cp "$p" "$tmp/new.png"; then
    echo "error: failed to copy $p" >&2
    read_error=1
    continue
  fi
  read -r pct cnt tot < <(ae_pct "$dest" "$tmp/new.png")
  if [ "$cnt" -eq 0 ] && [ "$tot" -gt 0 ]; then noise=$((noise+1)); noise_set["$p"]=1; continue; fi
  real_changed+=("$p")
  real_change_set["$p"]=1
  printf '%s\t%s\t%s/%s\n' "$pct" "$p" "$cnt" "$tot" >> "$scores"
done
for p in "${work_goldens[@]+"${work_goldens[@]}"}"; do
  [ -n "${in_head[$p]:-}" ] || added+=("$p")
done
if [ "${#added[@]}" -gt 1 ]; then
  mapfile -t added < <(printf '%s\n' "${added[@]}" | LC_ALL=C sort)
fi

if [ "${#not_rendered[@]}" -gt 0 ]; then
  echo "warning: not rendered (deleted by the clean, not re-recorded):" >&2
  printf '           %s\n' "${not_rendered[@]}" >&2
fi

# unchanged: HEAD's goldens in scope that are none of the above.
unchanged=0
for p in "${head_goldens[@]+"${head_goldens[@]}"}"; do
  if [ -n "$MODULE_SCOPE" ]; then
    case "$p" in "$MODULE_SCOPE"*) ;; *) continue ;; esac
  fi
  if [ -n "${real_change_set[$p]:-}" ] || [ -n "${noise_set[$p]:-}" ] ||
     [ -n "${removed_set[$p]:-}" ] || [ -n "${notrendered_set[$p]:-}" ]; then
    continue
  fi
  unchanged=$((unchanged + 1))
done

restore_head=()
for p in "${changed_all[@]+"${changed_all[@]}"}" "${removed[@]+"${removed[@]}"}" \
         "${not_rendered[@]+"${not_rendered[@]}"}"; do
  restore_head+=("$p")
done

place_image() { # source side repo-path
  local src="$1" side="$2" p="$3" dir target
  target="$CHANGES/$side/$p"
  dir="$(dirname "$target")"
  if ! mkdir -p "$dir"; then fail_write "$dir"; return 1; fi
  if ! cp "$src" "$target"; then fail_write "$target"; return 1; fi
  return 0
}

write_changes_folder() {
  local p mf="$CHANGES/manifest.json" tmpmf="$CHANGES/.manifest.json.tmp" incomplete=false
  [ "$FAILED" -ne 0 ] && incomplete=true
  if ! mkdir -p "$CHANGES"; then fail_write "$CHANGES"; return 1; fi
  if ! : > "$tmp/changes.ndjson"; then fail_write "$tmp/changes.ndjson"; return 1; fi
  for p in "${real_changed[@]+"${real_changed[@]}"}"; do
    place_image "$tmp/base/$p" before "$p" || return 1
    place_image "$p" after "$p" || return 1
    emit_change "$p" "before/$p" "after/$p" || return 1
  done
  for p in "${added[@]+"${added[@]}"}"; do
    place_image "$p" after "$p" || return 1
    emit_change "$p" "" "after/$p" || return 1
  done
  for p in "${removed[@]+"${removed[@]}"}"; do
    place_image "$tmp/base/$p" before "$p" || return 1
    emit_change "$p" "before/$p" "" || return 1
  done
  if ! jq -s \
    --arg format "screenshot-changes" \
    --argjson version 1 \
    --argjson incomplete "$incomplete" \
    --argjson unchanged "$unchanged" \
    --argjson roundingNoise "$noise" \
    '{format: $format, version: $version, incomplete: $incomplete, unchanged: $unchanged,
      roundingNoise: $roundingNoise, changes: (sort_by(.golden))}' \
    "$tmp/changes.ndjson" > "$tmpmf"; then
    fail_write "$mf"
    rm -f "$tmpmf"
    return 1
  fi
  if ! mv "$tmpmf" "$mf"; then
    fail_write "$mf"
    rm -f "$tmpmf"
    return 1
  fi
}

write_changes_or_fail() {
  if ! write_changes_folder; then
    [ "$KEEP" -eq 0 ] && restore_goldens
    exit 1
  fi
}

if [ "$read_error" -ne 0 ]; then
  [ "$KEEP" -eq 0 ] && restore_goldens
  exit 1
fi

if [ "${#unresolved[@]}" -gt 0 ]; then
  [ "$KEEP" -eq 0 ] && restore_goldens
  for u in "${unresolved[@]}"; do
    echo "error: committed image cannot be resolved: $u" >&2
  done
  exit 1
fi

if [ "${#changed_all[@]}" -eq 0 ] && [ "${#added[@]}" -eq 0 ] && [ "${#removed[@]}" -eq 0 ]; then
  if [ "$FAILED" -ne 0 ]; then
    if [ -n "$CHANGES" ]; then
      write_changes_or_fail
      [ "$KEEP" -eq 0 ] && restore_goldens
      echo
      echo "error: gradle task failed — the results above may be incomplete" >&2
      exit 1
    fi
    [ "$KEEP" -eq 0 ] && restore_goldens
    echo "error: gradle task failed and no golden changed — nothing to review" >&2
    exit 1
  fi
  echo "🎉 hooray — every screenshot matches its golden, nothing diverged."
  if [ -n "$CHANGES" ]; then
    write_changes_or_fail
    echo "Changes folder: $CHANGES"
  fi
  exit 0
fi

review="build/paparazzi-review"
# Start clean so stale montages from a previous run (e.g. a larger --top, or
# screenshots that no longer diverge) can't masquerade as current results.
rm -rf "$review"
mkdir -p "$review"

# ImageMagick treats [..] / (..) in filenames as read modifiers, so always copy to a
# bracket-free temp name before handing a golden path to magick/compare.
echo
if [ "$noise" -gt 0 ]; then
  echo "Not ranked: $noise screenshot(s) differing only by rounding noise (at most 2/255 per channel)."
fi
if [ ! -s "$scores" ]; then
  echo "No existing golden diverged visibly."
else
  echo "Top $TOP most-divergent screenshots (AE % = pixels differing / total):"
  i=0
  while IFS=$'\t' read -r pct path detail; do
    i=$((i+1))
    # build a golden|diff|new montage for review
    cp "$tmp/base/$path" "$tmp/old.png"
    cp "$path" "$tmp/new.png"
    compare -fuzz "$NOISE" "$tmp/old.png" "$tmp/new.png" "$tmp/diff.png" 2>/dev/null || true
    # Drop the Kotlin package from the review name: net.foo.preview_FooScreenshots_bar.png ->
    # FooScreenshots_bar.png. The rank prefix keeps names unique.
    base="$(basename "$path")"
    case "${base%%_*}" in *.*) [ "${base#*_}" != "$base" ] && base="${base#*_}" ;; esac
    out="$review/$(printf '%02d_%s' "$i" "$base")"
    magick montage "$tmp/old.png" "$tmp/diff.png" "$tmp/new.png" \
      -tile 3x1 -geometry +6+6 -background '#202020' "$out" 2>/dev/null || true
    printf '  %6.2f%%  (%s)\n           golden: %s\n           review: %s\n' "$pct" "$detail" "$path" "$out"
  done < <(sort -t$'\t' -k1 -gr "$scores" | head -"$TOP")
fi

if [ "${#added[@]}" -gt 0 ]; then
  echo
  echo "New goldens with no baseline (not ranked):"
  printf '           %s\n' "${added[@]}"
fi

if [ "${#removed[@]}" -gt 0 ]; then
  echo
  echo "Goldens removed since the baseline (not ranked):"
  printf '           %s\n' "${removed[@]}"
fi

if [ -n "$CHANGES" ]; then
  write_changes_or_fail
  echo
  echo "Changes folder: $CHANGES"
fi

restore_failed=0
if [ "$KEEP" -eq 0 ]; then
  if restore_goldens; then
    echo
    echo "(goldens restored to the committed baseline — pass --keep to keep the new renders)"
  else
    restore_failed=1
  fi
fi

if [ "$FAILED" -ne 0 ] || [ "$restore_failed" -ne 0 ]; then
  echo
  if [ "$FAILED" -ne 0 ]; then
    echo "error: gradle task failed — the results above may be incomplete" >&2
  fi
  exit 1
fi
