#!/usr/bin/env bash
#
# Android SDK packages for the setup action and the shared workflows. Four modes, each run from the
# repository root:
#
#   resolve  reads ANDROID_PACKAGES (the `android-packages` input) and writes the step outputs
#            `packages`, `native` and `native-key`. The sentinel `sage` reads SAGE's SDK spec,
#            sage/gradle/android-sdk.properties in an app or gradle/android-sdk.properties in SAGE
#            itself; any other value is the package list. `native` is the spec's native-packages,
#            chosen by ANDROID_NATIVE (the `android-native` input): `auto` when the repository has
#            CMake sources of its own (outside sage/), `true` always, `false` never. An explicit
#            package list has no native packages.
#   sdk      reads PACKAGES and installs it with the runner's own sdkmanager: licenses once, then
#            every package in one call. It downloads nothing, and exports the SDK root and the
#            sdkmanager/platform-tools directories for the later steps.
#   locate   reads NATIVE and writes `missing` (the packages the runner image does not already have),
#            `native-paths` (where those live under the SDK root) and `native-key` (their cache key).
#            A package is present when `<SDK root>/<id with ; as />/source.properties` exists, so one
#            the image preinstalls (the NDK) is neither cached nor installed.
#   install  reads NATIVE (locate's `missing`) and installs it with the SDK root's sdkmanager.
#
# The spec is key=value lines, `#` comments; values are space-separated sdkmanager ids. It is read
# line by line, never sourced, and every id must match a strict character set. Values reach this
# script through the environment only.
#
# On Windows runners the steps run in Git Bash, where ANDROID_HOME is a Windows path and the
# command-line tools are sdkmanager.bat. sdk_root below converts the root for the file tests and find,
# and find_sdkmanager accepts either tool; a .bat is run by path.
#
# The static-analysis and web workflows carry an inlined copy (they cannot reach this directory);
# scripts/tests/ci-actions-test.sh fails if a copy differs.
set -euo pipefail

SENTINEL='sage'
SPEC_FILES=('sage/gradle/android-sdk.properties' 'gradle/android-sdk.properties')

fail() {
  echo "::error::$1"
  exit 1
}

# An sdkmanager id: `;`-separated components of letters, digits, `.`, `_` and `-`, none of them
# only dots (the components become a path under the SDK root).
id_ok() {
  local re='^[A-Za-z0-9._-]+(;[A-Za-z0-9._-]+)*$' dots='^\.+$' part
  local -a parts=()
  [[ "$1" =~ $re ]] || return 1
  IFS=';' read -r -a parts <<< "$1"
  for part in "${parts[@]}"; do
    if [[ "$part" =~ $dots ]]; then
      return 1
    fi
  done
}

# Splits $1 on whitespace into the global array IDS, failing on any id that is not id_ok.
ids_of() {
  local word
  IDS=()
  read -r -a IDS <<< "${1//$'\n'/ }" || true
  for word in ${IDS[@]+"${IDS[@]}"}; do
    id_ok "$word" || fail "'$word' is not an Android SDK package id"
  done
}

# A fresh delimiter per value, so a value cannot end the block early and add outputs.
output() {
  local delimiter
  delimiter="sage_$(od -An -N12 -tx1 /dev/urandom | tr -d ' \n')"
  { printf '%s<<%s\n' "$1" "$delimiter"; printf '%s\n' "$2"; printf '%s\n' "$delimiter"; } >> "$GITHUB_OUTPUT"
}

# The same delimiter pattern for the environment file, so no value can add variables.
env_var() {
  local delimiter
  delimiter="sage_$(od -An -N12 -tx1 /dev/urandom | tr -d ' \n')"
  { printf '%s<<%s\n' "$1" "$delimiter"; printf '%s\n' "$2"; printf '%s\n' "$delimiter"; } >> "$GITHUB_ENV"
}

trim() {
  local s="$1"
  s="${s#"${s%%[![:space:]]*}"}"
  s="${s%"${s##*[![:space:]]}"}"
  printf '%s' "$s"
}

resolve() {
  local requested="${ANDROID_PACKAGES:-}" mode="${ANDROID_NATIVE-auto}"
  case "$mode" in
    auto | true | false) ;;
    *) fail "android-native must be 'auto', 'true' or 'false'" ;;
  esac
  local -a packages=() native=()
  if [ -z "$requested" ]; then
    :
  elif [ "$requested" != "$SENTINEL" ]; then
    ids_of "$requested"
    packages=(${IDS[@]+"${IDS[@]}"})
  else
    local spec='' candidate
    for candidate in "${SPEC_FILES[@]}"; do
      if [ -f "$candidate" ]; then
        spec="$candidate"
        break
      fi
    done
    [ -n "$spec" ] || fail "android-packages is '$SENTINEL' but neither ${SPEC_FILES[*]} exists. Check SAGE out (submodules), or pass the packages."
    local line key value spec_packages='' spec_native=''
    while IFS= read -r line || [ -n "$line" ]; do
      line="$(trim "${line%$'\r'}")"
      case "$line" in '' | '#'*) continue ;; esac
      [ "${line%%=*}" != "$line" ] || fail "$spec: expected key=value, got a line without '='"
      key="$(trim "${line%%=*}")"
      value="$(trim "${line#*=}")"
      case "$key" in
        packages) spec_packages="$value" ;;
        native-packages) spec_native="$value" ;;
        *) ;; # keys for other readers of the spec
      esac
    done < "$spec"
    ids_of "$spec_packages"
    packages=(${IDS[@]+"${IDS[@]}"})
    [ "${#packages[@]}" -gt 0 ] || fail "$spec has no packages= line"
    ids_of "$spec_native"
    native=(${IDS[@]+"${IDS[@]}"})
    local cmake_files reason
    case "$mode" in
      true) reason='android-native is true' ;;
      false) native=() ;;
      auto)
        cmake_files="$(git ls-files -- '*CMakeLists.txt' ':!sage')" || fail "git ls-files failed; the native check needs a checkout"
        if [ -n "$cmake_files" ]; then
          reason='CMake sources found'
        else
          native=()
        fi
        ;;
    esac
    echo "SDK packages from $spec: ${packages[*]}"
    if [ "${#native[@]}" -gt 0 ]; then
      echo "$reason; native packages: ${native[*]}"
    else
      echo "No native packages to install (android-native: $mode)."
    fi
  fi
  output packages "${packages[*]+"${packages[*]}"}"
  output native "${native[*]+"${native[*]}"}"
  if [ "${#native[@]}" -gt 0 ]; then
    # The exact ids, so a version bump in the spec misses the cache and installs afresh.
    output native-key "sage-android-native-${RUNNER_OS:-unknown}-$(IFS=-; printf '%s' "${native[*]}")"
  else
    output native-key ''
  fi
}

locate() {
  local -a native=() missing=()
  ids_of "${NATIVE:-}"
  native=(${IDS[@]+"${IDS[@]}"})
  local root="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
  [ -n "$root" ] || fail "neither ANDROID_SDK_ROOT nor ANDROID_HOME is set; cannot locate the native packages"
  local id path present='' paths=''
  for id in ${native[@]+"${native[@]}"}; do
    path="${root%/}/${id//;//}"
    # sdkmanager's own marker for an installed package. The runner image ships some of the spec's
    # native packages, so those are neither cached nor installed; only the rest are.
    if [ -f "$path/source.properties" ]; then
      present+=" $id"
    else
      missing+=("$id")
      paths+="$path"$'\n'
    fi
  done
  if [ -n "$present" ]; then
    echo "The runner image already has:$present"
  fi
  if [ "${#missing[@]}" -gt 0 ]; then
    echo "Missing native packages: ${missing[*]}"
  else
    echo "No native packages to install: the runner image already has them all."
  fi
  output missing "${missing[*]+"${missing[*]}"}"
  output native-paths "${paths%$'\n'}"
  if [ "${#missing[@]}" -gt 0 ]; then
    # The same key scheme as resolve's, so a version bump in the spec misses the cache.
    output native-key "sage-android-native-${RUNNER_OS:-unknown}-$(IFS=-; printf '%s' "${missing[*]}")"
  else
    output native-key ''
  fi
}

install() {
  local -a native=()
  ids_of "${NATIVE:-}"
  native=(${IDS[@]+"${IDS[@]}"})
  [ "${#native[@]}" -gt 0 ] || return 0
  # The located path, not a bare `sdkmanager`: Git Bash on Windows would not resolve that to the
  # sdkmanager.bat the runner image ships.
  find_sdkmanager
  "$SDKMANAGER" "${native[@]}"
}

SDKMANAGER=''
SDK_ROOT=''
SDK_ROOT_WINDOWS=0

# Sets SDK_ROOT to the root this shell can test and run tools from. On Windows runners ANDROID_HOME
# arrives as a Windows path (`C:\Android\android-sdk`), which `[ -f ]`, `find` and a path given to a
# shell need in POSIX form (`/c/Android/android-sdk`). Cygpath is consulted only when the root looks
# like a Windows path (a drive letter or a backslash), so Linux and macOS roots are used untouched,
# and SDK_ROOT_WINDOWS says whether $GITHUB_PATH needs the Windows form back.
sdk_root() {
  local root="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  [ -n "$root" ] || fail "neither ANDROID_HOME nor ANDROID_SDK_ROOT is set; cannot find sdkmanager under the SDK root"
  SDK_ROOT_WINDOWS=0
  if [[ "$root" == [A-Za-z]:* || "$root" == *\\* ]]; then
    command -v cygpath >/dev/null 2>&1 ||
      fail "the SDK root '$root' is a Windows path but cygpath is not on PATH; this script needs Git Bash on Windows"
    SDK_ROOT_WINDOWS=1
    root="$(cygpath -u "$root")"
  fi
  SDK_ROOT="$root"
}

# A candidate sdkmanager this shell can run. `sdkmanager` must be executable. A `sdkmanager.bat` only
# has to be a regular file: Git Bash runs it when given by path, and an MSYS `-x` test on a .bat is
# not reliable (the file may carry no execute bit at all).
sdkmanager_usable() {
  case "$1" in
    *.bat) [ -f "$1" ] ;;
    *) [ -x "$1" ] ;;
  esac
}

# A path in the form $GITHUB_PATH wants: the Windows form on a Windows runner, because the runner
# reads that file as Windows paths and the later Windows processes (Gradle, java) look the entries up
# on PATH; a POSIX `/c/...` entry would mean nothing to them. The later bash steps are unaffected,
# since MSYS converts PATH into POSIX form when the shell starts. Elsewhere the path is already right.
runner_path() {
  if [ "$SDK_ROOT_WINDOWS" = 1 ]; then
    cygpath -w "$1"
  else
    printf '%s' "$1"
  fi
}

# Sets SDKMANAGER to the SDK root's cmdline-tools/latest if present, else the newest
# cmdline-tools/* version. Any version is fine: the runner image preinstalls one, and this never
# downloads. The root is ANDROID_HOME first, then ANDROID_SDK_ROOT. `sdkmanager` is preferred over
# `sdkmanager.bat` wherever both exist, so Linux and macOS resolve exactly as they always did.
find_sdkmanager() {
  local name candidate
  sdk_root
  for name in sdkmanager sdkmanager.bat; do
    candidate="$SDK_ROOT/cmdline-tools/latest/bin/$name"
    if sdkmanager_usable "$candidate"; then
      SDKMANAGER="$candidate"
      return 0
    fi
  done
  for name in sdkmanager sdkmanager.bat; do
    while IFS= read -r candidate; do
      if sdkmanager_usable "$candidate"; then
        SDKMANAGER="$candidate"
        return 0
      fi
    done < <(find "$SDK_ROOT/cmdline-tools" -mindepth 3 -maxdepth 3 -name "$name" -type f 2>/dev/null | sort -rV)
  done
  fail "no sdkmanager under the SDK root '$SDK_ROOT' (looked in cmdline-tools/latest/bin and cmdline-tools/*/bin for sdkmanager or sdkmanager.bat); the runner image must preinstall the command-line tools"
}

sdk() {
  local -a packages=()
  ids_of "${PACKAGES:-}"
  packages=(${IDS[@]+"${IDS[@]}"})
  [ "${#packages[@]}" -gt 0 ] || return 0
  find_sdkmanager
  echo "Installing ${packages[*]} with $SDKMANAGER"
  # `yes` dies of SIGPIPE when sdkmanager stops reading the prompt, which pipefail would report; the
  # licence prompt is best-effort, and the install below is the check that matters.
  set +o pipefail
  yes | "$SDKMANAGER" --licenses >/dev/null 2>&1 || true
  set -o pipefail
  # One call for every package: the sdkmanager start-up dominates a per-package loop.
  "$SDKMANAGER" "${packages[@]}"
  # What the later steps and Gradle's Android plugin expect from the SDK setup. The root keeps the
  # form it arrived in (Gradle runs as a Windows process and needs the Windows path); the PATH
  # entries are built from the converted root and converted back where that form is what the runner
  # reads.
  env_var ANDROID_HOME "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  env_var ANDROID_SDK_ROOT "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  {
    printf '%s\n' "$(runner_path "$(dirname "$SDKMANAGER")")"
    printf '%s\n' "$(runner_path "${SDK_ROOT%/}/platform-tools")"
  } >> "$GITHUB_PATH"
}

case "${1:-}" in
  resolve) resolve ;;
  sdk) sdk ;;
  locate) locate ;;
  install) install ;;
  *) fail "usage: android-sdk.sh resolve|sdk|locate|install" ;;
esac
