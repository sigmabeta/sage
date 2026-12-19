#!/usr/bin/env bash
#
# worktree-lib.sh — helpers shared by worktree-add.sh, worktree-rm.sh, check-worktree-hygiene.sh
# and oneoff.sh. Sourced, never executed. Runs under bash 3.2 and bash 5.

# wt_physical <dir>: the directory's real path, symlinks resolved. Fails if it is not a directory.
wt_physical() { (cd "$1" 2>/dev/null && pwd -P); }

# wt_main <dir>: the main checkout of the repository that <dir> belongs to, as a real path.
wt_main() {
  local first
  first="$(git -C "$1" worktree list --porcelain 2>/dev/null | sed -n 's/^worktree //p' | sed -n '1p')"
  [ -n "$first" ] && wt_physical "$first"
}

# wt_toplevel <dir>: the top of the working tree that contains <dir>, as a real path.
wt_toplevel() {
  local top
  top="$(git -C "$1" rev-parse --show-toplevel 2>/dev/null)" || return 1
  wt_physical "$top"
}

# wt_gitlinks <dir>: every submodule path recorded in <dir>'s index, one per line. Fails (under
# `set -o pipefail`) if git cannot list them, so a caller can tell "none" from "could not tell".
wt_gitlinks() {
  git -C "$1" ls-files -s -z 2>/dev/null | tr '\0' '\n' | sed -n 's/^160000 [0-9a-f]* [0-9]*	//p'
}

# wt_pin <dir> <path>: the commit the index of <dir> records for the submodule at <path>.
wt_pin() { git -C "$1" ls-files -s -- "$2" 2>/dev/null | sed -n '1s/^160000 \([0-9a-f]*\) .*/\1/p'; }

# wt_submodule_name <dir> <path>: the name .gitmodules gives the submodule at <path> (the path if none).
wt_submodule_name() {
  local key val name found=""
  while IFS= read -r line; do
    key="${line%% *}"
    val="${line#* }"
    if [ "$val" = "$2" ]; then
      name="${key#submodule.}"
      found="${name%.path}"
      break
    fi
  done <<EOF
$(git config -f "$1/.gitmodules" --get-regexp '^submodule\..*\.path$' 2>/dev/null)
EOF
  printf '%s\n' "${found:-$2}"
}

# wt_populate_submodule <main> <dir> <git dir> <path> <pin>: populates the submodule at <path> in the
# linked worktree <dir> at <pin>, as a reference clone of <main>/<path> (borrowing its objects), with
# any nested submodules. Prints why and returns 1 on failure.
wt_populate_submodule() {
  local main="$1" dir="$2" gitdir="$3" s="$4" pin="$5" ref url name
  ref="$main/$s"
  if [ ! -e "$ref/.git" ]; then
    echo "submodule $s is not initialised in the main checkout ($main)" >&2
    if command -v sage_init_hint >/dev/null 2>&1; then sage_init_hint "$s" "$main" >&2; fi
    return 1
  fi
  url="$(git -C "$ref" config --get remote.origin.url)" || {
    echo "submodule $s has no origin remote in the main checkout" >&2
    return 1
  }
  name="$(wt_submodule_name "$dir" "$s")"
  mkdir -p "$(dirname "$gitdir/modules/$name")" || { echo "cannot create the submodule git dir" >&2; return 1; }
  git clone -q --no-checkout --reference "$ref" --separate-git-dir "$gitdir/modules/$name" "$url" "$dir/$s" \
    || { echo "cloning submodule $s failed" >&2; return 1; }
  git -C "$dir/$s" checkout -q --detach "$pin" \
    || { echo "submodule $s: pinned commit $pin is not available" >&2; return 1; }
  if [ -f "$dir/$s/.gitmodules" ]; then
    git -C "$dir/$s" submodule update -q --init --recursive \
      || { echo "submodule $s: nested submodules failed" >&2; return 1; }
  fi
  return 0
}

# wt_admin_root <main>: the directory that holds the admin dir of every linked worktree, as a real path.
wt_admin_root() {
  local common
  common="$(git -C "$1" rev-parse --git-common-dir 2>/dev/null)" && [ -n "$common" ] || return 1
  case "$common" in /*) ;; *) common="$1/$common" ;; esac
  wt_physical "$common/worktrees"
}

# wt_admin_dir <main> <dir>: the admin dir (<git dir>/worktrees/<id>) of the linked worktree at <dir>,
# which need not exist any more. Fails if there is none. Read from the admin dirs themselves: git's
# own listing has no locked state before 2.31, and drops nothing that a missing directory would.
wt_admin_dir() {
  local root want admin entry
  root="$(wt_admin_root "$1")" || return 1
  want="$(wt_parent_physical "$2")" || return 1
  for admin in "$root"/*; do
    [ -f "$admin/gitdir" ] || continue
    IFS= read -r entry <"$admin/gitdir" || [ -n "$entry" ] || continue
    entry="${entry%/.git}"
    case "$entry" in /*) ;; *) entry="$admin/$entry" ;; esac   # worktree.useRelativePaths
    entry="$(wt_parent_physical "$entry")" || continue
    if [ "$entry" = "$want" ]; then printf '%s\n' "$admin"; return 0; fi
  done
  return 1
}

# wt_parent_physical <path>: <path> with symlinks resolved, as far as its parent if it is missing.
wt_parent_physical() {
  local parent
  wt_physical "$1" && return 0
  parent="$(wt_physical "$(dirname "$1")")" || return 1
  printf '%s/%s\n' "${parent%/}" "$(basename "$1")"
}

# wt_admin_locked <admin dir>: the worktree is locked (git's own marker, in every git version).
wt_admin_locked() { [ -e "$1/locked" ] || [ -L "$1/locked" ]; }

# wt_forget <main> <admin dir> <dir>: drop the registration of one worktree whose directory is gone.
# Only that one, only while it still names <dir>, and never a locked one: `git worktree prune` would
# take every worktree whose directory happens to be missing (an unmounted disk) with it.
wt_forget() {
  local root
  [ -n "$2" ] && [ -d "$2" ] || return 0
  if [ -e "$3" ] || wt_admin_locked "$2"; then return 1; fi
  [ "$(wt_admin_dir "$1" "$3")" = "$2" ] || return 1
  root="$(dirname "$2")"
  rm -rf -- "$2" || return 1
  rmdir "$root" 2>/dev/null   # like git: gone once the last worktree is
  return 0
}

# wt_usage <script>: the script's header comment, from the line after the shebang to the first non-comment.
wt_usage() { awk 'NR>1 && /^#/ {sub(/^# ?/, ""); print; next} NR>1 {exit}' "$1"; }
