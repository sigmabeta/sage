#!/usr/bin/env bash
#
# verify-lib.sh — the runner behind an app's `verify.sh`. SOURCE it; do not execute it.
#
# An app keeps its own thin wrapper: it declares the task table (and, if it wants them, a few
# hooks), then calls `verify_main "$@"`. The library supplies everything else: option parsing,
# task selection, the run loop (every task runs, a failure does not stop the others), warnings
# about the submodule and the working tree, artifact collection, `summary.txt` and the exit code.
# Full usage, the variables and the hooks are in verify-lib.md next to this file.
#
# Runs under bash 3.2 (macOS) and bash 5: no associative arrays, no `mapfile`, no `realpath`, and
# every array that may be empty is expanded behind a guard, so it is safe under `set -u`.

# ---- configuration: defaults, to be overridden by the wrapper AFTER sourcing ---------------------
VERIFY_ROOT=""                                  # the app root (required); the run happens here
VERIFY_SUBMODULE="sage"                         # path of the SAGE submodule; "" = none
VERIFY_GRADLE="./gradlew"
VERIFY_GRADLE_FLAGS=(--build-cache --console=plain)
VERIFY_TASKS=()                                 # "name|kind|command", in run order
VERIFY_OPT_IN=""                                # space-separated names that only run on request
VERIFY_HEAVY=""                                 # space-separated names that --skip-apps leaves out
VERIFY_FLAGS=()                                 # "--flag|task": the flag enables an opt-in task

# ---- paths ---------------------------------------------------------------------------------------

# verify_resolve_path <path>: print the absolute, physical form of a path — relative paths made
# absolute, `.`/`..`/repeated and trailing slashes removed, symlinks followed, and a tail that does
# not exist yet kept as written. Pure bash plus `readlink` (no `-f`, no `realpath`: macOS lacks both
# options). Fails on a symlink loop.
#
# `..` goes up from the *physical* directory reached so far, as the kernel would, so `link/..` is the
# link target's parent, not the link's.
verify_resolve_path() {
  local path="$1" cur="/" rest comp cand target links=0
  case "$path" in
    /*) ;;
    *) path="$PWD/$path" ;;
  esac
  rest="$path"
  while [ -n "$rest" ]; do
    comp="${rest%%/*}"
    if [ "$comp" = "$rest" ]; then rest=""; else rest="${rest#*/}"; fi
    case "$comp" in
      "" | .) continue ;;
      ..)
        cur="${cur%/*}"
        [ -n "$cur" ] || cur="/"
        continue
        ;;
    esac
    if [ "$cur" = "/" ]; then cand="/$comp"; else cand="$cur/$comp"; fi
    if [ -L "$cand" ]; then
      links=$((links + 1))
      [ "$links" -le 40 ] || return 1
      target="$(readlink "$cand")" || return 1
      [ -n "$target" ] || return 1
      case "$target" in
        /*) cur="/" ;;
      esac
      rest="$target${rest:+/$rest}"
    else
      cur="$cand"
    fi
  done
  printf '%s\n' "$cur"
}

# The file the runner writes into an output folder the moment it creates it, so the folder stays
# recognisable as disposable even if the run dies before writing summary.txt.
VERIFY__MARKER=".verify-lib-output"

# verify_guard_out <path>: succeed only if wiping <path> cannot take anything else with it, and set
# VERIFY__OUT_RESOLVED to the resolved path to wipe. Two layers:
#
#   always refused — the filesystem root, $HOME, the app root, <root>/build, and any ancestor of the
#   app root or $HOME; an unresolvable path. Judged on resolved paths, so relative, trailing-slash,
#   `..`, symlinked and not-yet-existing spellings are caught, and ALSO by identity (`-ef`), so a
#   different spelling of the same directory (case on a case-insensitive filesystem) is caught too.
#   Nothing unlocks these, a marker included.
#
#   wiped only if disposable — a path that does not exist, an empty directory, the default
#   <root>/build/verification (judged where it resolves to), or a directory that is recognisably an
#   earlier run's output (the marker file, or a summary.txt an older script wrote). An existing
#   non-directory is refused.
verify_guard_out() {
  local out="$1" resolved root home="${HOME:-}"
  VERIFY__OUT_RESOLVED=""
  if [ -z "$out" ]; then
    echo "refusing to use an empty VERIFY_OUT (it gets rm -rf'd)" >&2
    return 1
  fi
  if ! resolved="$(verify_resolve_path "$out")" || [ -z "$resolved" ]; then
    echo "refusing to use '$out' as VERIFY_OUT (it cannot be resolved)" >&2
    return 1
  fi
  if ! root="$(verify_resolve_path "$VERIFY_ROOT")" || [ -z "$root" ]; then
    echo "refusing to use '$out' as VERIFY_OUT (the app root cannot be resolved)" >&2
    return 1
  fi
  if [ -n "$home" ]; then
    if ! home="$(verify_resolve_path "$home")" || [ -z "$home" ]; then
      echo "refusing to use '$out' as VERIFY_OUT (HOME cannot be resolved)" >&2
      return 1
    fi
  fi
  if [ "$resolved" = "/" ] || [ "$resolved" = "$root/build" ] || verify__covers "$resolved" "$root" \
      || { [ -n "$home" ] && verify__covers "$resolved" "$home"; } \
      || verify__same_as_protected "$resolved" "$root" "$home"; then
    echo "refusing to use '$out' as VERIFY_OUT (it gets rm -rf'd)" >&2
    return 1
  fi
  verify__wipe_ok "$out" "$resolved" "$root" || return 1
  VERIFY__ROOT_RESOLVED="$root"
  VERIFY__OUT_RESOLVED="$resolved"
  return 0
}

# verify__same_as_protected <resolved> <root> <home>: <resolved> is, by identity, the app root,
# <root>/build, home, or an ancestor of root or home.
verify__same_as_protected() {
  local out="$1" base p
  [ -e "$out" ] || return 1
  [ -e "$2/build" ] && [ "$out" -ef "$2/build" ] && return 0
  for base in "$2" "$3"; do
    [ -n "$base" ] || continue
    p="$base"
    while :; do
      if [ -e "$p" ] && [ "$out" -ef "$p" ]; then return 0; fi
      [ "$p" != "/" ] || break
      p="${p%/*}"
      [ -n "$p" ] || p="/"
    done
  done
  return 1
}

# verify__wipe_ok <given> <resolved> <root>: the disposable-folder rule; prints why on refusal.
verify__wipe_ok() {
  local out="$1" d="$2" first entries
  [ -e "$d" ] || return 0
  if [ ! -d "$d" ]; then
    echo "refusing to use '$out' as VERIFY_OUT: it exists and is not a directory. Remove it yourself, or choose another VERIFY_OUT." >&2
    return 1
  fi
  [ "$d" = "$3/build/verification" ] && return 0
  if entries="$(ls -A "$d" 2>/dev/null)" && [ -z "$entries" ]; then return 0; fi
  [ -f "$d/$VERIFY__MARKER" ] && return 0
  if [ -f "$d/summary.txt" ]; then
    IFS= read -r first <"$d/summary.txt" || true
    case "$first" in "Verification summary"*) return 0 ;; esac
  fi
  echo "refusing to use '$out' as VERIFY_OUT: it is not empty and does not look like the output of an earlier run (resolved: $d). Remove it yourself, or choose another VERIFY_OUT." >&2
  return 1
}

# verify__covers <dir> <path>: <path> is <dir> or lies inside it (both resolved).
verify__covers() {
  case "$2/" in
    "$1/"*) return 0 ;;
  esac
  return 1
}

# ---- state shared with hooks ---------------------------------------------------------------------
VERIFY_OUT_DIR=""          # the output folder of this run (hooks collect into it)
VERIFY_CONSUMED=1          # a verify_option hook sets this to the number of arguments it used
VERIFY__ENABLED=" "
VERIFY__SELECTED=" "
VERIFY__RAN=" "
VERIFY__WARNINGS=()
VERIFY__PRUNE=()
VERIFY__OUT_RESOLVED=""
VERIFY__ROOT_RESOLVED=""

# verify_enable <task>: select an opt-in task (what a flag does). Call from a verify_option hook.
verify_enable() { VERIFY__ENABLED="$VERIFY__ENABLED$1 "; }
# verify_is_selected <task>: the task will run (for a verify_validate hook).
verify_is_selected() { [[ "$VERIFY__SELECTED" == *" $1 "* ]]; }
# verify_ran <task>: the task ran in this invocation (for a verify_collect hook).
verify_ran() { [[ "$VERIFY__RAN" == *" $1 "* ]]; }
# verify_warn <text>: add a warning (printed now and repeated in summary.txt).
verify_warn() { VERIFY__WARNINGS+=("$1"); }
# verify_desc <dir> <text>: one line of the summary's artifact list, shown if <dir> exists in the
# output folder. Call from a verify_describe hook.
verify_desc() { [ -d "$VERIFY_OUT_DIR/$1" ] && printf '  %-14s %s\n' "$1/" "$2"; return 0; }

# verify_collect_tree <path-below-module> <dest>: copy every `<module>/<path>` directory (outside the
# submodule and the output folder) to `<out>/<dest>/<module path with / as ->`.
verify_collect_tree() {
  local suffix="$1" dest="$2" d mod
  find . ${VERIFY__PRUNE[@]+"${VERIFY__PRUNE[@]}"} -path "*/$suffix" -type d -print -prune | while read -r d; do
    mod=$(echo "$d" | sed "s|^\./||;s|/$suffix\$||;s|/|-|g")
    mkdir -p "$VERIFY_OUT_DIR/$dest/$mod" && cp -r "$d"/. "$VERIFY_OUT_DIR/$dest/$mod"/
  done
}

# ---- device tasks --------------------------------------------------------------------------------
# An app's on-device benchmark tasks all have the same shape: one per axis, opt-in, a row that runs
# the app's per-axis wrapper, a result folder copied out of build/perfbench-device/<axis>/, and one
# line in the summary. verify_device_tasks declares all of it in one call, so the app keeps only its
# own flags, options and corpus handling.

VERIFY__DEVICE_AXES=""       # axes registered by verify_device_tasks, in call order
VERIFY__DEVICE_TASKS=""      # " device-<axis>" for each, for the opt-in checks
VERIFY_DEVICE_KIND="shell"   # kind of each device task: shell or fn
VERIFY_DEVICE_COMMAND='scripts/benchmark/device-%s.sh'   # %s is the axis

# verify__is_opt_in <task>: the task runs only when named or enabled. A registered device task is
# opt-in whatever VERIFY_OPT_IN holds, so an app that assigns that variable again after calling
# verify_device_tasks does not turn its device tasks on for a default run.
verify__is_opt_in() {
  case " $VERIFY_OPT_IN " in *" $1 "*) return 0 ;; esac
  case " $VERIFY__DEVICE_TASKS " in *" $1 "*) return 0 ;; esac
  return 1
}

# verify_device_tasks <axis>…: register the on-device benchmark task of each axis — the
# "device-<axis>" row, its opt-in entry, and its artifact folder. verify_main copies
# build/perfbench-device/<axis>/current into the output folder and describes it in summary.txt, so
# the app needs no verify_collect or verify_describe lines for it.
#
# The row runs $VERIFY_DEVICE_KIND with $VERIFY_DEVICE_COMMAND, %s replaced by the axis. The
# defaults (a `shell` task running scripts/benchmark/device-<axis>.sh) suit an app whose wrapper
# takes no arguments; an app that hands its wrapper a corpus sets both first:
#
#   VERIFY_DEVICE_KIND=fn
#   VERIFY_DEVICE_COMMAND='verify_device %s'
#   verify_device_tasks audio ui
#
# Call it after assigning VERIFY_TASKS (it appends rows) and do not list the same axis there too.
verify_device_tasks() {
  local axis cmd
  for axis in "$@"; do
    [ -n "$axis" ] || continue
    case " $VERIFY__DEVICE_TASKS " in *" device-$axis "*) continue ;; esac
    cmd="${VERIFY_DEVICE_COMMAND//%s/$axis}"
    VERIFY_TASKS+=("device-$axis|$VERIFY_DEVICE_KIND|$cmd")
    VERIFY__DEVICE_AXES="${VERIFY__DEVICE_AXES:+$VERIFY__DEVICE_AXES }$axis"
    VERIFY__DEVICE_TASKS="$VERIFY__DEVICE_TASKS device-$axis"
    VERIFY_OPT_IN="$VERIFY_OPT_IN device-$axis"
  done
}

# verify_collect_device <axis>…: copy each axis's current results into <out>/device-<axis>/. Only a
# task that ran this time is collected, so a partial run does not surface an earlier run's results.
# verify_main calls it for every registered axis; an app may call it too (copying twice is harmless).
verify_collect_device() {
  local axis src
  for axis in "$@"; do
    [ -n "$axis" ] || continue
    verify_ran "device-$axis" || continue
    src="build/perfbench-device/$axis/current"
    [ -d "$src" ] || continue
    mkdir -p "$VERIFY_OUT_DIR/device-$axis"
    cp -r "$src/." "$VERIFY_OUT_DIR/device-$axis/"
  done
}

# verify_device_describe: one summary line per registered device axis whose folder was collected.
verify_device_describe() {
  local axis
  for axis in $VERIFY__DEVICE_AXES; do
    verify_desc "device-$axis" "on-device $axis-axis result (only when selected)"
  done
}

# ---- naming failures -----------------------------------------------------------------------------
# A failed task's output names its failing tests, or the tail of its log when the JUnit XML names
# none. Both the run output and summary.txt show the same capped list.
VERIFY__MAX_TESTS=10
VERIFY__MAX_MSG=160
VERIFY__MAX_LOG_LINES=10
VERIFY__MAX_LOG_ERRORS=3

# verify__start_marker <marker>: create <marker>, then wait until a file written now counts as newer
# (`find -newer`). Linux stamps files with a clock that ticks every few milliseconds, so a report
# written straight after the marker could otherwise get the same time and be missed. Reports from
# before the marker are still not newer. Gives up after 1000 tries, in case the clock was set back.
verify__start_marker() {
  local marker="$1" probe="$1.probe" tries=0
  : >"$marker"
  while [ "$tries" -lt 1000 ]; do
    : >"$probe"
    [ -z "$(find "$probe" -newer "$marker")" ] || break
    tries=$((tries + 1))
  done
}

# verify__xml_failures <marker>: one line per failing test in the JUnit XML written after <marker>
# (module, class, test name, first line of the failure message), capped at VERIFY__MAX_TESTS. When
# capped, the last line says how many were left out. "OVERALL:" loses its colon, so that only the
# summary's verdict line has it. Files without a failure are filtered out by
# grep before awk reads them.
verify__xml_failures() {
  local marker="$1" xml candidates=() files=()
  while IFS= read -r xml; do candidates+=("$xml"); done < <(
    find . ${VERIFY__PRUNE[@]+"${VERIFY__PRUNE[@]}"} \
      -path '*/build/test-results/*' -name 'TEST-*.xml' -newer "$marker" -print | LC_ALL=C sort
  )
  if [ "${#candidates[@]}" -eq 0 ]; then return 0; fi
  while IFS= read -r xml; do files+=("$xml"); done < <(
    { grep -l -e '<failure' -e '<error' -- ${candidates[@]+"${candidates[@]}"} 2>/dev/null || true; } \
      | LC_ALL=C sort
  )
  if [ "${#files[@]}" -eq 0 ]; then return 0; fi
  awk -v max_tests="$VERIFY__MAX_TESTS" -v max_msg="$VERIFY__MAX_MSG" '
    function decode(s) {
      gsub(/&lt;/, "<", s); gsub(/&gt;/, ">", s); gsub(/&quot;/, "\"", s)
      gsub(/&apos;/, "\047", s)
      gsub(/&#10;/, "\n", s); gsub(/&#13;/, "", s); gsub(/&#9;/, " ", s)
      gsub(/&#0*10;/, "\n", s); gsub(/&#[xX]0*[aA];/, "\n", s)
      gsub(/&amp;/, "\\&", s)
      return s
    }
    function attr(tag, name,   sq, key, i, rest, q, j) {
      sq = sprintf("%c", 39)
      key = " " name "="
      i = index(tag, key)
      if (i == 0) return ""
      rest = substr(tag, i + length(key))
      q = substr(rest, 1, 1)
      if (q != "\"" && q != sq) return ""
      rest = substr(rest, 2)
      j = index(rest, q)
      if (j == 0) return ""
      return substr(rest, 1, j - 1)
    }
    function module_of(path,   p) {
      p = path
      sub(/^\.\//, "", p)
      sub(/\/build\/test-results\/.*$/, "", p)
      return p
    }
    function process(buf, path,   s, i, gt, tag, end, block, fi, fb, gt2, ftag, fbody, msg, cls, name, line) {
      s = buf
      while ((i = index(s, "<testcase")) > 0) {
        s = substr(s, i + 9)
        gt = index(s, ">")
        if (gt == 0) break
        tag = substr(s, 1, gt - 1)
        s = substr(s, gt + 1)
        if (substr(tag, length(tag), 1) == "/") continue
        end = index(s, "</testcase>")
        if (end == 0) { block = s; s = "" } else { block = substr(s, 1, end - 1); s = substr(s, end + 11) }
        fi = index(block, "<failure")
        if (fi == 0) fi = index(block, "<error")
        if (fi == 0) continue
        fb = substr(block, fi)
        gt2 = index(fb, ">")
        if (gt2 > 0) { ftag = substr(fb, 1, gt2 - 1); fbody = substr(fb, gt2 + 1) } else { ftag = fb; fbody = "" }
        msg = attr(ftag, "message")
        if (msg == "") {
          msg = fbody
          gsub(/<[^>]*>/, "", msg)
        }
        msg = decode(msg)
        gsub(/\r/, "", msg)
        sub(/\n.*/, "", msg)
        gsub(/^[ \t]+/, "", msg)
        gsub(/[ \t]+$/, "", msg)
        total++
        if (shown >= max_tests) continue
        shown++
        cls = attr(tag, "classname")
        if (cls == "") cls = attr(tag, "class")
        cls = decode(cls)
        name = decode(attr(tag, "name"))
        if (length(msg) > max_msg) msg = substr(msg, 1, max_msg - 3) "..."
        if (cls == "") line = name
        else line = cls " > " name
        if (msg != "") line = line ": " msg
        gsub(/OVERALL:/, "OVERALL", line)
        printf "%s  %s\n", module_of(path), line
      }
    }
    FNR == 1 {
      if (have_prev) process(buf, prev)
      buf = ""; prev = FILENAME; have_prev = 1
    }
    { buf = buf $0 "\n" }
    END {
      if (have_prev) process(buf, prev)
      if (total > max_tests)
        printf "… %d more failing test%s not shown\n", total - max_tests, (total - max_tests == 1 ? "" : "s")
    }
  ' ${files[@]+"${files[@]}"}
}

# verify__log_excerpt <log>: the useful part of a failed task's log, capped at VERIFY__MAX_LOG_LINES
# lines and VERIFY__MAX_MSG characters each, with any line containing OVERALL: dropped. A Gradle
# "* What went wrong:" block is shown from the first such line up to "* Try:" or "* Exception is:",
# preceded by a few Kotlin compiler error lines ("e: "). Without such a block, the last non-empty
# lines are shown. Prints nothing for a missing or empty log.
verify__log_excerpt() {
  local log="$1"
  [ -s "$log" ] || return 0
  awk -v max_lines="$VERIFY__MAX_LOG_LINES" -v max_err="$VERIFY__MAX_LOG_ERRORS" -v max_len="$VERIFY__MAX_MSG" '
    function clip(s) {
      if (length(s) > max_len) s = substr(s, 1, max_len - 3) "..."
      return s
    }
    {
      line = $0
      sub(/\r$/, "", line)
      if (line ~ /^[ \t]*$/) next
      if (index(line, "OVERALL:") > 0) next
      if (line ~ /^e: / && nerr < max_err) {
        nerr++; errs[nerr] = clip(line)
      }
      if (!seen_block && line ~ /^\* What went wrong:/) {
        seen_block = 1; in_block = 1
      }
      if (in_block) {
        if (line ~ /^\* Try:/ || line ~ /^\* Exception is:/) {
          in_block = 0
        } else if (nblock < max_lines) {
          nblock++; block[nblock] = clip(line)
        }
        next
      }
      if (!seen_block) {
        ntail++
        tail[((ntail - 1) % max_lines) + 1] = clip(line)
      }
    }
    END {
      if (seen_block) {
        out = 0
        for (i = 1; i <= nerr && out < max_lines; i++) { print errs[i]; out++ }
        for (i = 1; i <= nblock && out < max_lines; i++) { print block[i]; out++ }
      } else if (ntail <= max_lines) {
        for (i = 1; i <= ntail; i++) print tail[i]
      } else {
        start = (ntail % max_lines) + 1
        for (j = 0; j < max_lines; j++) {
          i = ((start - 1 + j) % max_lines) + 1
          print tail[i]
        }
      }
    }
  ' "$log"
}

# verify__describe_failure <marker> <log>: the lines printed under a FAIL and repeated in the
# summary — the failing tests from XML written during the step, or a log excerpt if there are none.
verify__describe_failure() {
  local marker="$1" log="$2" tests excerpt
  tests="$(verify__xml_failures "$marker")"
  if [ -n "$tests" ]; then
    printf '%s\n' "$tests"
    return 0
  fi
  excerpt="$(verify__log_excerpt "$log")"
  if [ -z "$excerpt" ]; then
    printf '%s\n' "no failing test in JUnit XML; log is empty"
  else
    printf '%s\n' "no failing test in JUnit XML; excerpt from the log:"
    printf '%s\n' "$excerpt"
  fi
}

# verify__print_indented <indent> <text>: print each line of <text> prefixed with <indent>.
verify__print_indented() {
  local indent="$1" text="$2" line
  while IFS= read -r line; do printf '%s%s\n' "$indent" "$line"; done <<<"$text"
}

# ---- warnings about what this run does not check -------------------------------------------------

# verify_check_submodule: the working tree is what is verified, but CI sees the commit pushed with
# the submodule at its pinned commit. Warn (never fail) about each way those differ.
verify_check_submodule() {
  local sub="$VERIFY_SUBMODULE" head branch tip
  [ -n "$sub" ] || return 0
  if [ ! -e "$sub/.git" ]; then
    verify_warn "$sub submodule is not initialised — run 'git submodule update --init --recursive'"
    return 0
  fi
  head=$(git -C "$sub" rev-parse HEAD 2>/dev/null)
  if [ -n "$(git -C "$sub" status --porcelain 2>/dev/null)" ]; then
    verify_warn "$sub submodule has uncommitted changes — CI builds the pinned commit, not this tree"
  fi
  if [ -n "$head" ] && [ -z "$(git -C "$sub" branch -r --contains "$head" 2>/dev/null)" ]; then
    verify_warn "$sub submodule is at ${head:0:8}, which no remote branch contains — push it first or CI checkout fails"
  fi
  # The submodule follows the branch pinned in .gitmodules; flag a checkout that has fallen behind it.
  branch=$(git config -f .gitmodules --get "submodule.$sub.branch" 2>/dev/null || echo main)
  tip=$(git -C "$sub" rev-parse --verify --quiet "origin/$branch" 2>/dev/null)
  if [ -n "$head" ] && [ -n "$tip" ] && [ "$head" != "$tip" ] \
      && git -C "$sub" merge-base --is-ancestor "$head" "$tip" 2>/dev/null; then
    verify_warn "$sub submodule is behind origin/$branch (${head:0:8} vs ${tip:0:8}) — run 'git submodule update --remote $sub'"
  fi
  return 0
}

# ---- the runner ----------------------------------------------------------------------------------

# verify_main [args…]: parse options, select, run, collect, summarise, and EXIT with 0, 1 (a task
# failed) or 2 (usage error). Never returns.
verify_main() {
  local script="${BASH_SOURCE[1]:-}" arg flag_entry matched i rest out_abs
  local filter=() skip_apps=0 rerun=0
  local filter_text="" valid_names=" " entry name kind cmd named opt_in
  local selected=() results=() result_details=() overall=0 R G Y B Z start dur rc log label marker detail

  if [ -z "$VERIFY_ROOT" ]; then echo "verify-lib: VERIFY_ROOT is not set" >&2; exit 2; fi
  cd "$VERIFY_ROOT" || exit 2

  # ---- arguments
  while [ $# -gt 0 ]; do
    arg="$1"
    matched=0
    case "$arg" in
      -h | --help)
        awk 'NR>1 && /^#/ {sub(/^# ?/, ""); print; next} NR>1 {exit}' "$script"
        exit 0
        ;;
      --list)
        for entry in ${VERIFY_TASKS[@]+"${VERIFY_TASKS[@]}"}; do printf '%s\n' "${entry%%|*}"; done
        exit 0
        ;;
      --skip-apps) skip_apps=1; matched=1 ;;
      --rerun | --rerun-tasks) rerun=1; matched=1 ;;
    esac
    if [ "$matched" = 0 ]; then
      for flag_entry in ${VERIFY_FLAGS[@]+"${VERIFY_FLAGS[@]}"}; do
        if [ "$arg" = "${flag_entry%%|*}" ]; then verify_enable "${flag_entry#*|}"; matched=1; fi
      done
    fi
    if [ "$matched" = 1 ]; then
      :
    elif declare -F verify_option >/dev/null 2>&1 && VERIFY_CONSUMED=1 && verify_option "$@"; then
      for ((i = 1; i < VERIFY_CONSUMED; i++)); do shift; done
    else
      case "$arg" in
        -*) echo "unknown option: $arg" >&2; exit 2 ;;
        *) filter+=("$arg") ;;
      esac
    fi
    shift
  done

  # --rerun forces every task to re-execute (Gradle --rerun-tasks: ignores up-to-date state AND
  # build-cache hits), so the run reflects a from-scratch build.
  [ "$rerun" = 1 ] && VERIFY_GRADLE_FLAGS+=(--rerun-tasks)

  # ---- selection
  for entry in ${VERIFY_TASKS[@]+"${VERIFY_TASKS[@]}"}; do valid_names="$valid_names${entry%%|*} "; done
  # bash 3.2 treats "${empty[@]}" as unbound under `set -u`: expand arrays only behind a length check.
  if [ "${#filter[@]}" -gt 0 ]; then
    filter_text=" ${filter[*]} "
    for name in "${filter[@]}"; do
      if [[ "$valid_names" != *" $name "* ]]; then
        echo "unknown task: $name (see --list)" >&2
        exit 2
      fi
    done
  fi
  for entry in ${VERIFY_TASKS[@]+"${VERIFY_TASKS[@]}"}; do
    name="${entry%%|*}"
    if [ "$skip_apps" = 1 ] && [[ " $VERIFY_HEAVY " == *" $name "* ]]; then continue; fi
    named=0; [[ "$filter_text" == *" $name "* ]] && named=1
    opt_in=0; verify__is_opt_in "$name" && opt_in=1
    if [ "$opt_in" = 1 ]; then
      # An opt-in task runs when named, or when enabled and no other filter narrows the run.
      if [ "$named" = 0 ]; then
        [[ "$VERIFY__ENABLED" == *" $name "* ]] && [ "${#filter[@]}" -eq 0 ] || continue
      fi
    elif [ "${#filter[@]}" -gt 0 ] && [ "$named" = 0 ]; then
      continue
    fi
    selected+=("$entry")
    VERIFY__SELECTED="$VERIFY__SELECTED$name "
  done
  if [ "${#selected[@]}" -eq 0 ]; then echo "no tasks selected" >&2; exit 2; fi
  if declare -F verify_validate >/dev/null 2>&1 && ! verify_validate; then exit 2; fi

  # ---- colors (only on a tty)
  if [ -t 1 ]; then R=$'\e[31m'; G=$'\e[32m'; Y=$'\e[33m'; B=$'\e[1m'; Z=$'\e[0m'; else R= G= Y= B= Z=; fi

  # ---- output folder: guarded, then wiped
  VERIFY_OUT_DIR="${VERIFY_OUT:-build/verification}"
  case "$VERIFY_OUT_DIR" in -*) VERIFY_OUT_DIR="./$VERIFY_OUT_DIR" ;; esac   # a directory, not an option
  verify_guard_out "$VERIFY_OUT_DIR" || exit 2
  out_abs="$VERIFY__OUT_RESOLVED"

  # The run checks the working tree; flag the ways that can diverge from what CI will see.
  if [ -n "$(git status --porcelain --ignore-submodules=dirty 2>/dev/null)" ]; then
    verify_warn "working tree has uncommitted or untracked changes — this run may not match what you push"
  fi
  verify_check_submodule
  for arg in ${VERIFY__WARNINGS[@]+"${VERIFY__WARNINGS[@]}"}; do echo "${Y}warning:${Z} $arg" >&2; done

  rm -rf -- "$out_abs"
  mkdir -p -- "$out_abs" && : >"$out_abs/$VERIFY__MARKER" && mkdir -p -- "$out_abs/logs" \
    || { echo "cannot create the output folder '$VERIFY_OUT_DIR'" >&2; exit 2; }
  echo "${B}Running ${#selected[@]} verification task(s); logs -> $VERIFY_OUT_DIR/logs${Z}"

  # Prune the submodule (a separate build) and our own output from artifact and failure sweeps.
  VERIFY__PRUNE=()
  [ -z "$VERIFY_SUBMODULE" ] || VERIFY__PRUNE+=(-path "./$VERIFY_SUBMODULE" -prune -o)
  case "$out_abs" in "$VERIFY__ROOT_RESOLVED"/*) VERIFY__PRUNE+=(-path "./${out_abs#"$VERIFY__ROOT_RESOLVED"/}" -prune -o) ;; esac

  # ---- run
  for entry in "${selected[@]}"; do
    name="${entry%%|*}"; rest="${entry#*|}"; kind="${rest%%|*}"; cmd="${rest#*|}"
    log="$VERIFY_OUT_DIR/logs/$name.log"
    if [ "$kind" = gradle ]; then label="$VERIFY_GRADLE $cmd"; else label="$cmd"; fi
    printf '%s──▶ %-16s%s %s\n' "$B" "$name" "$Z" "$label"
    marker="$out_abs/.verify-step-start"
    verify__start_marker "$marker"
    start=$SECONDS
    case "$kind" in
      gradle)
        # shellcheck disable=SC2086
        "$VERIFY_GRADLE" $cmd ${VERIFY_GRADLE_FLAGS[@]+"${VERIFY_GRADLE_FLAGS[@]}"} >"$log" 2>&1
        rc=$?
        ;;
      shell | fn)
        # A command line, or a function the wrapper defines. In a subshell, so an `exit` or `cd`
        # inside cannot end or move the run.
        # shellcheck disable=SC2086
        ( $cmd ) >"$log" 2>&1
        rc=$?
        ;;
      *)
        echo "unknown task kind '$kind' for $name" >"$log"
        rc=1
        ;;
    esac
    dur=$((SECONDS - start))
    VERIFY__RAN="$VERIFY__RAN$name "
    detail=""
    if [ "$rc" -eq 0 ]; then
      printf '    %sPASS%s in %ds\n' "$G" "$Z" "$dur"
      results+=("$name|PASS|$dur")
    elif [ "$rc" -eq 3 ] && verify__is_opt_in "$name"; then
      # An opt-in task's own skip (no device, no toolchain): a flag, never a failure. For any other
      # task 3 is just a failure, so a mandatory check cannot be masked.
      printf '    %sSKIP%s in %ds (see %s)\n' "$Y" "$Z" "$dur" "$log"
      results+=("$name|SKIP|$dur")
      verify_warn "$name was skipped — see $log"
    else
      printf '    %sFAIL%s in %ds (see %s)\n' "$R" "$Z" "$dur" "$log"
      detail="$(verify__describe_failure "$marker" "$log")"
      results+=("$name|FAIL|$dur")
      [ -z "$detail" ] || verify__print_indented "      " "$detail"
      overall=1
    fi
    result_details+=("$detail")
    rm -f -- "$marker" "$marker.probe"
  done

  # ---- collate artifacts
  # Same sweeps CI uses, keyed by module path; VERIFY__PRUNE already leaves out the submodule and
  # our own output.
  echo "${B}Collating artifacts -> $VERIFY_OUT_DIR${Z}"
  # build/reports and JUnit XML from every module: generic, any task can produce them. On a partial
  # run they may include files an earlier full run left in build/.
  verify_collect_tree build/reports reports
  find . ${VERIFY__PRUNE[@]+"${VERIFY__PRUNE[@]}"} -path '*/build/test-results/*' -name 'TEST-*.xml' -print | while read -r arg; do
    name=$(echo "$arg" | sed 's|^\./||;s|/build/test-results/.*$||;s|/|-|g')
    mkdir -p "$VERIFY_OUT_DIR/test-results/$name" && cp "$arg" "$VERIFY_OUT_DIR/test-results/$name"/
  done
  # Task-specific outputs belong to the app: collect only what a task that ran this time produced,
  # so a partial run does not surface stale artifacts.
  if declare -F verify_collect >/dev/null 2>&1; then verify_collect; fi
  # A device task's folder is uniform, so the library collects it rather than the app's hook.
  # shellcheck disable=SC2086
  [ -z "$VERIFY__DEVICE_AXES" ] || verify_collect_device $VERIFY__DEVICE_AXES

  # ---- summary
  {
    echo "Verification summary — $(date '+%Y-%m-%d %H:%M:%S')"
    echo
    printf '  %-16s %-6s %8s\n' "TASK" "RESULT" "TIME"
    printf '  %-16s %-6s %8s\n' "----" "------" "----"
    for ((i = 0; i < ${#results[@]}; i++)); do
      IFS='|' read -r name kind dur <<<"${results[$i]}"
      printf '  %-16s %-6s %7ds\n' "$name" "$kind" "$dur"
    done
    echo
    if [ "$overall" -eq 0 ]; then echo "OVERALL: PASS"; else echo "OVERALL: FAIL"; fi
    for arg in ${VERIFY__WARNINGS[@]+"${VERIFY__WARNINGS[@]}"}; do echo "WARNING: $arg"; done
    if [ "$overall" -ne 0 ]; then
      echo
      echo "Failures:"
      for ((i = 0; i < ${#results[@]}; i++)); do
        IFS='|' read -r name kind dur <<<"${results[$i]}"
        [ "$kind" = "FAIL" ] || continue
        echo "  $name (see $VERIFY_OUT_DIR/logs/$name.log)"
        detail="${result_details[$i]}"
        [ -z "$detail" ] || verify__print_indented "    " "$detail"
      done
    fi
    echo
    echo "Artifacts under $VERIFY_OUT_DIR/:"
    printf '  %-14s %s\n' "logs/" "full output per task (start here for any FAIL)"
    verify_desc reports "lint, static-analysis and HTML test reports (per module)"
    verify_desc test-results "JUnit XML (per module)"
    if declare -F verify_describe >/dev/null 2>&1; then verify_describe; fi
    verify_device_describe
  } >"$VERIFY_OUT_DIR/summary.txt"

  echo
  cat "$VERIFY_OUT_DIR/summary.txt"
  echo
  if [ "$overall" -eq 0 ]; then
    echo "${G}${B}✔ all verification tasks passed${Z} — artifacts in $VERIFY_OUT_DIR/"
  else
    echo "${R}${B}x verification failed${Z} — see $VERIFY_OUT_DIR/logs/ and the summary above"
  fi
  exit "$overall"
}
