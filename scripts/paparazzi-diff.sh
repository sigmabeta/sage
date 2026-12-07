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
# If the record task fails, whatever was recorded is still ranked (and restored), and the
# script exits 1.
#
# Usage:
#   scripts/dev/paparazzi-diff.sh [--repo <dir>] [--keep] [--no-record] [--top N] [gradle-task]
#     (or sage/scripts/paparazzi-diff.sh). Run from anywhere inside the app's checkout: the repo
#     to review is the one containing the current directory, or the app itself when the current
#     directory is inside its sage/ submodule or in no checkout. --repo <dir> acts on that
#     checkout instead, and --repo . acts on SAGE itself (scripts/README.md).
#     gradle-task  defaults to recordPaparazziDebug (all screenshot modules); pass a
#                  scoped task to narrow it, e.g. :features:home:screenshot:recordPaparazziDebug
#
set -u

src="${BASH_SOURCE[0]}"
while [ -L "$src" ]; do l="$(readlink "$src")"; case "$l" in /*) src="$l" ;; *) src="$(dirname "$src")/$l" ;; esac; done
HERE="$(cd "$(dirname "$src")" && pwd -P)"
# shellcheck source=lib/app.sh
. "$HERE/lib/app.sh"

REPO_ROOT=""
REPO_ARG=""
KEEP=0
TOP=5
NORECORD=0
FAILED=0
TASK="recordPaparazziDebug"
while [ $# -gt 0 ]; do
  case "$1" in
    --repo)      REPO_ARG="${2:?--repo needs a directory}"; shift 2 ;;
    --keep)      KEEP=1; shift ;;
    --no-record) NORECORD=1; shift ;;   # skip gradle; rank whatever renders are already in the tree
    --top)       shift; TOP="${1:?--top needs a number}"; shift ;;
    *)           TASK="$1"; shift ;;
  esac
done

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

# Passes differences of 3/255 (1.18%) and up; 2/255 is 0.78%.
NOISE='0.9%'

GLOB='snapshots/images/.*\.png$'

if [ "$NORECORD" -eq 0 ]; then
  echo "▶ recording goldens ($TASK) …"
  # Keep going on failure: Paparazzi writes each golden as its test runs, so one crashing screen
  # (or, with --continue, one failing module) still leaves the rest worth ranking. The run exits 1.
  if ! ./gradlew "$TASK" --continue --console=plain -q; then
    FAILED=1
    echo "⚠ the record task failed — ranking whatever was recorded; results may be incomplete" >&2
  fi
else
  echo "▶ --no-record: ranking the renders already in the working tree"
fi

# Goldens that changed vs the committed baseline (HEAD — catches staged or unstaged), and
# brand-new ones with no baseline.
mapfile -t changed < <(git diff --name-only HEAD       | grep -E "$GLOB" || true)
mapfile -t added   < <(git ls-files --others --exclude-standard | grep -E "$GLOB" || true)

if [ "${#changed[@]}" -eq 0 ] && [ "${#added[@]}" -eq 0 ]; then
  if [ "$FAILED" -ne 0 ]; then
    echo "error: gradle task failed and no golden changed — nothing to review" >&2; exit 1
  fi
  echo "🎉 hooray — every screenshot matches its golden, nothing diverged."
  exit 0
fi

tmp="$(mktemp -d)"
review="build/paparazzi-review"
trap 'rm -rf "$tmp"' EXIT
# Start clean so stale montages from a previous run (e.g. a larger --top, or
# screenshots that no longer diverge) can't masquerade as current results.
rm -rf "$review"
mkdir -p "$review"
scores="$tmp/scores"; : > "$scores"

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

# ImageMagick treats [..] / (..) in filenames as read modifiers, so always copy to a
# bracket-free temp name before handing a golden path to magick/compare.
noise=0
for f in "${changed[@]}"; do
  git show "HEAD:$f" 2>/dev/null | git lfs smudge 2>/dev/null > "$tmp/old.png" || true
  [ -s "$tmp/old.png" ] || continue
  cp "$f" "$tmp/new.png"
  read -r pct cnt tot < <(ae_pct "$tmp/old.png" "$tmp/new.png")
  if [ "$cnt" -eq 0 ] && [ "$tot" -gt 0 ]; then noise=$((noise+1)); continue; fi
  printf '%s\t%s\t%s/%s\n' "$pct" "$f" "$cnt" "$tot" >> "$scores"
done

echo
[ "$noise" -gt 0 ] && echo "Not ranked: $noise screenshot(s) differing only by rounding noise (at most 2/255 per channel)."
if [ ! -s "$scores" ]; then
  echo "No existing golden diverged visibly."
else
  echo "Top $TOP most-divergent screenshots (AE % = pixels differing / total):"
  i=0
  while IFS=$'\t' read -r pct path detail; do
    i=$((i+1))
    # build a golden|diff|new montage for review
    git show "HEAD:$path" 2>/dev/null | git lfs smudge 2>/dev/null > "$tmp/old.png" || true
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

if [ "$KEEP" -eq 0 ]; then
  [ "${#changed[@]}" -gt 0 ] && git checkout HEAD -- "${changed[@]}" 2>/dev/null || true
  [ "${#added[@]}"   -gt 0 ] && rm -f "${added[@]}"
  echo
  echo "(goldens restored to the committed baseline — pass --keep to keep the new renders)"
fi

if [ "$FAILED" -ne 0 ]; then
  echo
  echo "error: gradle task failed — the results above may be incomplete" >&2
  exit 1
fi
