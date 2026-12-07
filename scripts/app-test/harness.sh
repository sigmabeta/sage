#!/usr/bin/env bash
#
# harness.sh — the shared scaffolding for an app's script tests. SOURCE it; do not execute it.
#
# An app keeps one small test file that says what its `verify.sh` must do — its task list, its flags,
# a skip, a failure — and this file supplies the rest: a scratch directory, a throwaway HOME, the
# pass/fail counters, the assertions, the golden-file compare, and a stub app root for `verify.sh` to
# run in. Nothing outside the scratch directory is touched.
#
#   #!/usr/bin/env bash
#   set -uo pipefail
#   HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
#   REPO="$(cd "$HERE/../.." && pwd)"
#   # shellcheck source=/dev/null
#   . "$REPO/sage/scripts/app-test/harness.sh"
#   app_test_init "$REPO"
#
#   app_test_new_app run
#   app_test_run -- --list
#   assert_eq "--list names every task" "lint test apk" "$OUT"
#   app_test_summary
#
# The API, a worked example and the conventions are in README.md next to this file. It runs under
# bash 3.2 (macOS's /bin/bash) and bash 5: no associative arrays, no `mapfile`, no `realpath`.

# ---- setup ---------------------------------------------------------------------------------------

# app_test_init <app-root>: make the scratch directory and the throwaway HOME, clean them up on exit,
# and point the harness at the app. Sets:
#   APP_TEST_ROOT       the app root (absolute), where `sage` lives
#   APP_TEST_SAGE       <root>/sage — where the runner and this file come from (override it if not)
#   APP_TEST_HARNESS_DIR the directory this file is in (its stubs/ live there)
#   APP_TEST_TEST_FILE  the test file that sourced this one
#   APP_TEST_TEST_DIR   that file's directory
#   APP_TEST_GOLDEN     <test dir>/golden — the golden files (override it if they live elsewhere)
#   APP_TEST_TMP        the scratch directory (physical path; APP_TEST_TMP_LOGICAL is the mktemp one)
#   APP_TEST_VERIFY     the wrapper's path below the app root; default `scripts/ci/verify.sh`
#   APP_TEST_OUT_DIR    the wrapper's output folder below the app root; default `build/verification`
#   APP_TEST_CASE, APP, APP_TEST_STUB_DIR, APP_TEST_CALLS   set by app_test_new_app
#   PASSED, FAILED      the counters behind ok/bad
app_test_init() {
  APP_TEST_ROOT="$(cd "$1" && pwd)"
  APP_TEST_SAGE="${APP_TEST_SAGE:-$APP_TEST_ROOT/sage}"
  APP_TEST_HARNESS_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
  APP_TEST_TEST_FILE="${BASH_SOURCE[1]:-$0}"
  APP_TEST_TEST_DIR="$(cd "$(dirname "$APP_TEST_TEST_FILE")" && pwd)"
  APP_TEST_GOLDEN="${APP_TEST_GOLDEN:-$APP_TEST_TEST_DIR/golden}"
  APP_TEST_VERIFY="${APP_TEST_VERIFY:-scripts/ci/verify.sh}"
  APP_TEST_OUT_DIR="${APP_TEST_OUT_DIR:-build/verification}"

  APP_TEST_TMP_LOGICAL="$(mktemp -d)"
  APP_TEST_TMP="$(cd "$APP_TEST_TMP_LOGICAL" && pwd -P)"   # physical: /var/folders is a symlink on macOS
  trap 'app_test_cleanup' EXIT
  export HOME="$APP_TEST_TMP/home"                         # a throwaway HOME: nothing below may touch the real one
  mkdir -p "$HOME"
  export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
  export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@example.invalid
  export GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@example.invalid

  PASSED=0
  FAILED=0
}

# app_test_cleanup: the EXIT trap; removes the scratch directory and nothing else.
app_test_cleanup() {
  [ -n "${APP_TEST_TMP_LOGICAL:-}" ] || return 0
  /bin/rm -rf "$APP_TEST_TMP_LOGICAL"
  APP_TEST_TMP_LOGICAL=""
}

# app_test_summary [<label>]: print the count and exit 0 (all passed) or 1 (any failed). The last
# line of a test, and its exit status. The label defaults to the test file's name without `.sh`.
app_test_summary() {
  local label="${1:-${APP_TEST_TEST_FILE:-app-test}}"
  label="${label##*/}"
  label="${label%.sh}"
  echo "$label: $PASSED passed, $FAILED failed"
  [ "$FAILED" -eq 0 ]
}

# ---- counting and assertions ---------------------------------------------------------------------

ok() { PASSED=$((PASSED + 1)); }
bad() { FAILED=$((FAILED + 1)); echo "FAIL: $*" >&2; }

# assert_eq <what> <expected> <actual>
assert_eq() { if [ "$2" = "$3" ]; then ok; else bad "$1: expected '$2', got '$3'"; fi; }
# assert_ne <what> <unexpected> <actual>
assert_ne() { if [ "$2" != "$3" ]; then ok; else bad "$1: expected anything but '$2'"; fi; }
# assert_contains <what> <haystack> <needle>
assert_contains() {
  case "$2" in *"$3"*) ok ;; *) bad "$1: expected to contain '$3' in:"$'\n'"$2" ;; esac
}
# assert_not_contains <what> <haystack> <needle>
assert_not_contains() {
  case "$2" in *"$3"*) bad "$1: expected NOT to contain '$3' in:"$'\n'"$2" ;; *) ok ;; esac
}
# assert_rc <what> <expected-exit-code> <actual-exit-code>
assert_rc() { if [ "$2" = "$3" ]; then ok; else bad "$1: expected exit $2, got $3"; fi; }
# assert_file <what> <path>
assert_file() { if [ -e "$2" ]; then ok; else bad "$1: missing $2"; fi; }
# assert_no_file <what> <path>
assert_no_file() { if [ -e "$2" ]; then bad "$1: unexpected $2"; else ok; fi; }

# ---- goldens -------------------------------------------------------------------------------------

# app_test_normalise: the filter every golden compare goes through, so a golden holds what matters
# and not the noise. Redefine it to add rules, starting from the default so timings, the summary's
# timestamp and the scratch path stay out of every golden:
#   app_test_normalise() { app_test_normalise_default | sed -E "s#$APP_TEST_CASE#<CASE>#g"; }
app_test_normalise() { app_test_normalise_default; }

# app_test_normalise_default: the built-in rules — timings, the summary's timestamp, the scratch path.
app_test_normalise_default() {
  sed -E \
    -e 's# in [0-9]+s# in Ns#' \
    -e 's# +[0-9]+s$# Ns#' \
    -e 's#^Verification summary — .*#Verification summary — DATE#' \
    -e "s#${APP_TEST_TMP:-/nonexistent}#<TMP>#g" \
    -e "s#${APP_TEST_TMP_LOGICAL:-/nonexistent}#<TMP>#g"
}

# app_test_capture: the whole of the last run as one text — exit code, stdout, stderr, the summary
# and the file list — which is what a whole-run golden holds. Call it after app_test_run.
app_test_capture() {
  echo "exit: $RC"
  echo "--- stdout"
  printf '%s\n' "$OUT"
  echo "--- stderr"
  printf '%s\n' "$ERR"
  echo "--- summary.txt"
  cat "$APP/$APP_TEST_OUT_DIR/summary.txt" 2>/dev/null
  echo "--- files"
  (cd "$APP/$APP_TEST_OUT_DIR" 2>/dev/null && find . -type f | LC_ALL=C sort)
}

# assert_golden <name> [<text>]: compare <text> (default: app_test_capture) with golden/<name>.txt,
# normalised. A missing golden is a failure; APP_TEST_UPDATE_GOLDEN=1 writes the golden instead, and
# is OFF by default. Review what an update writes: it is the new expectation.
assert_golden() {
  local name="$1" got want file
  got="$(printf '%s\n' "${2:-$(app_test_capture)}" | app_test_normalise)"
  file="$APP_TEST_GOLDEN/$name.txt"
  if [ "${APP_TEST_UPDATE_GOLDEN:-}" = 1 ]; then
    mkdir -p "$APP_TEST_GOLDEN"
    printf '%s\n' "$got" >"$file"
    ok
  elif [ ! -f "$file" ]; then
    bad "golden/$name.txt is missing (APP_TEST_UPDATE_GOLDEN=1 writes it; review the diff)"
  else
    want="$(cat "$file")"
    if [ "$want" = "$got" ]; then
      ok
    else
      bad "golden $name differs:"$'\n'"$(diff <(printf '%s\n' "$want") <(printf '%s\n' "$got") || true)"
    fi
  fi
}

# ---- the scratch app -----------------------------------------------------------------------------

# app_test_new_app <name> [--sage-copy | --no-sage]: a throwaway app root around a copy of the app's
# wrapper, ready for it to run. Sets:
#   APP_TEST_CASE       the case directory (goldens may key on it)
#   APP                 the app root — the working directory of a run
#   APP_TEST_STUB_DIR   a directory outside the app for the stubs' logs (also exported as STUB_DIR)
#   APP_TEST_CALLS      the file a stub task appends its arguments to (also exported)
# The app gets `sage` (a symlink to APP_TEST_SAGE by default, `--sage-copy`: just the runner copied
# in, as an app whose test carries a copy does; `--no-sage`: nothing), the stub `./gradlew`, and a git
# repository with everything committed and the build output ignored, so the runner's working-tree
# warnings stay quiet.
app_test_new_app() {
  local name="$1" mode="${2:-}"
  APP_TEST_CASE="$APP_TEST_TMP/$name"
  APP="$APP_TEST_CASE/app"
  APP_TEST_STUB_DIR="$APP_TEST_CASE/stub"
  APP_TEST_CALLS="$APP/calls.log"
  export STUB_DIR="$APP_TEST_STUB_DIR" APP_TEST_CALLS
  mkdir -p "$APP_TEST_STUB_DIR" "$APP_TEST_CASE/bin" "$APP/$(dirname "$APP_TEST_VERIFY")"
  cp "$APP_TEST_ROOT/$APP_TEST_VERIFY" "$APP/$APP_TEST_VERIFY"
  case "$mode" in
    --no-sage) ;;
    --sage-copy)
      mkdir -p "$APP/sage/scripts"
      cp "$APP_TEST_SAGE/scripts/verify-lib.sh" "$APP/sage/scripts/verify-lib.sh"
      ;;
    *) ln -s "$APP_TEST_SAGE" "$APP/sage" ;;
  esac
  cp "$APP_TEST_HARNESS_DIR/stubs/gradlew" "$APP/gradlew"
  chmod +x "$APP/gradlew" "$APP/$APP_TEST_VERIFY"
  git -C "$APP" init -q
  printf 'sage\ncalls.log\nbuild\n*.log\n' >"$APP/.gitignore"
  git -C "$APP" add -A
  git -C "$APP" commit -q -m init
}

# app_test_stub <path-below-app-root> [<rc-variable>]: a stub task script. It appends its name and
# arguments to APP_TEST_CALLS and exits with the value of <rc-variable> (default STUB_RC, unset = 0),
# so a test says `app_test_run STUB_DEVICE_RC=3 -- device` to make that task skip.
app_test_stub() {
  local path="$1" var="${2:-STUB_RC}"
  mkdir -p "$APP/$(dirname "$path")"
  {
    echo '#!/usr/bin/env bash'
    echo "# Stub $path: records its arguments, then exits with \$$var (default 0)."
    printf 'echo "%s $*" >>"$APP_TEST_CALLS"\n' "${path##*/}"
    printf 'exit "${%s:-0}"\n' "$var"
  } >"$APP/$path"
  chmod +x "$APP/$path"
  [ -d "$APP/.git" ] || return 0
  git -C "$APP" add -- "$path"
  git -C "$APP" commit -q -m "stub $path"
}

# app_test_path_prepend <dir>: put <dir> first on PATH, for a stub command (a stub `rm`, say) to
# stand in for the real one for every run from here on.
app_test_path_prepend() {
  PATH="$1:$PATH"
  export PATH
}

# ---- running the app's wrapper --------------------------------------------------------------------

# app_test_run [NAME=value …] -- <args…>: run the app's wrapper (APP_TEST_VERIFY, in APP) under
# /bin/bash with the given environment, from the app root. Sets:
#   RC     the exit code
#   OUT    stdout
#   ERR    stderr
#   CALLS  what the stub task scripts and the stub ./gradlew recorded this time, emptied afterwards
# `--` separates the environment from the wrapper's arguments; it is optional when there are none.
app_test_run() { app_test_run_in "$APP" "$@"; }

# app_test_run_in <app-root> [NAME=value …] -- <args…>: the same, in another app root (e.g. the
# --no-sage one). The stub logs are the current case's (APP_TEST_CALLS, STUB_DIR).
app_test_run_in() {
  local app="$1" envs=()
  shift
  while [ $# -gt 0 ] && [ "$1" != "--" ]; do envs+=("$1"); shift; done
  if [ $# -gt 0 ]; then shift; fi
  OUT="$(cd "$app" && env ${envs[@]+"${envs[@]}"} /bin/bash "$APP_TEST_VERIFY" "$@" 2>"$APP_TEST_CASE/stderr.txt")"
  RC=$?
  ERR="$(cat "$APP_TEST_CASE/stderr.txt")"
  CALLS="$(cat "$APP_TEST_CALLS" "$STUB_DIR/gradle.log" 2>/dev/null || true)"
  /bin/rm -f "$APP_TEST_CALLS" "$STUB_DIR/gradle.log"
}
