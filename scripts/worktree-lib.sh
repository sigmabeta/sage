#!/usr/bin/env bash
#
# worktree-lib.sh — helpers shared by worktree-add.sh, worktree-rm.sh and check-worktree-hygiene.sh.
# Sourced, never executed. Runs under bash 3.2 and bash 5.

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

# wt_usage <script>: the script's header comment, from the line after the shebang to the first non-comment.
wt_usage() { awk 'NR>1 && /^#/ {sub(/^# ?/, ""); print; next} NR>1 {exit}' "$1"; }
