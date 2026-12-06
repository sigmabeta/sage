#!/usr/bin/env bash
#
# maven-mirror-init-test.sh — tests for .github/actions/setup/maven-central-mirror.init.gradle, the
# init script that puts a Maven Central mirror ahead of Maven Central and the Gradle Plugin Portal.
#
# Runs the repo's own Gradle wrapper on throwaway builds in a mktemp directory, with the init script,
# `--offline` and SAGE_MAVEN_MIRROR_URL set to an unreachable mirror. Each build prints its
# repositories in order from a settings or build script, and the test compares that order. Nothing
# is resolved, so no network is needed.
#
# Runs under /bin/bash (macOS: 3.2) and bash 5, on macOS and Linux.
#
# Usage: /bin/bash scripts/tests/maven-mirror-init-test.sh
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
INIT="$REPO/.github/actions/setup/maven-central-mirror.init.gradle"
GRADLEW="$REPO/gradlew"
MIRROR='https://mirror.invalid/maven2/'

TMP="$(mktemp -d)"
trap '/bin/rm -rf "$TMP"' EXIT

PASSED=0
FAILED=0
ok() { PASSED=$((PASSED + 1)); }
bad() { FAILED=$((FAILED + 1)); echo "FAIL: $*" >&2; }
assert_eq() { if [ "$2" = "$3" ]; then ok; else bad "$1: expected:"$'\n'"$2"$'\n'"got:"$'\n'"$3"; fi; }

for f in "$INIT" "$GRADLEW"; do
  if [ ! -f "$f" ]; then echo "FAIL: not found: $f" >&2; exit 1; fi
done

# mkbuild <name> <pluginManagement repositories block body, or ''> <project repositories body, or ''>
# A build whose settings print the plugin repositories once the settings are evaluated, and whose
# root build script prints the project repositories.
mkbuild() {
  local dir="$TMP/$1"
  mkdir -p "$dir"
  {
    if [ -n "$2" ]; then
      printf 'pluginManagement {\n    repositories {\n%s\n    }\n}\n' "$2"
    fi
    printf "rootProject.name = '%s'\n" "$1"
    printf '%s\n' 'gradle.projectsLoaded {' \
      '    settings.pluginManagement.repositories.each { println "plugins: ${it.name} ${it.url}" }' \
      '}'
  } > "$dir/settings.gradle"
  {
    if [ -n "$3" ]; then
      printf 'repositories {\n%s\n}\n' "$3"
    fi
    printf '%s\n' 'repositories.each { println "project: ${it.name} ${it.url}" }'
  } > "$dir/build.gradle"
}

# run_build <name> <mirror URL, or '' for unset>: sets OUT to the printed repository lines, RC to
# Gradle's exit code.
OUT=''
RC=0
run_build() {
  local log="$TMP/$1.log"
  if [ -n "$2" ]; then
    SAGE_MAVEN_MIRROR_URL="$2" "$GRADLEW" -p "$TMP/$1" --init-script "$INIT" --offline \
      --no-configuration-cache -q help > "$log" 2>&1
  else
    env -u SAGE_MAVEN_MIRROR_URL "$GRADLEW" -p "$TMP/$1" --init-script "$INIT" --offline \
      --no-configuration-cache -q help > "$log" 2>&1
  fi
  RC=$?
  OUT="$(grep -E '^(plugins|project): ' "$log")"
  if [ "$RC" -ne 0 ]; then
    bad "$1: Gradle exited $RC:"$'\n'"$(cat "$log")"
  fi
}

PORTAL='https://plugins.gradle.org/m2'
CENTRAL='https://repo.maven.apache.org/maven2/'
MIRROR_LINE="plugins: sageMavenCentralMirror $MIRROR"

# ---- no pluginManagement repositories: the implicit portal becomes mirror, then portal --------
mkbuild implicit '' ''
run_build implicit "$MIRROR"
assert_eq "implicit portal: mirror, then the Plugin Portal" \
  "$MIRROR_LINE"$'\n'"plugins: Gradle Central Plugin Repository $PORTAL" "$OUT"

# ---- gradlePluginPortal() declared: mirror, then the portal ------------------------------------
mkbuild explicit '        gradlePluginPortal()' ''
run_build explicit "$MIRROR"
assert_eq "gradlePluginPortal(): mirror, then the Plugin Portal" \
  "$MIRROR_LINE"$'\n'"plugins: Gradle Central Plugin Repository $PORTAL" "$OUT"

# ---- the portal declared by URL with a trailing slash, after another repository ----------------
mkbuild portal-url "        maven { url = 'https://example.invalid/other/' }
        maven { url = 'https://plugins.gradle.org/m2/' }" ''
run_build portal-url "$MIRROR"
assert_eq "portal by URL: mirror immediately before it" \
  "plugins: maven https://example.invalid/other/"$'\n'"$MIRROR_LINE"$'\n'"plugins: maven2 $PORTAL/" "$OUT"

# ---- mavenCentral() declared: mirror immediately before Central (plugins and project) ----------
CENTRAL_REPOS="        maven { url = 'https://example.invalid/other/' }
        mavenCentral()"
mkbuild central "$CENTRAL_REPOS" "$CENTRAL_REPOS"
run_build central "$MIRROR"
assert_eq "mavenCentral(): mirror immediately before Central" \
  "plugins: maven https://example.invalid/other/"$'\n'"$MIRROR_LINE"$'\n'"plugins: MavenRepo $CENTRAL"$'\n'"project: maven https://example.invalid/other/"$'\n'"project: sageMavenCentralMirror $MIRROR"$'\n'"project: MavenRepo $CENTRAL" "$OUT"

# ---- a build that filled its plugin repositories without the portal or Central: untouched ------
mkbuild own-repos "        maven { url = 'https://example.invalid/other/' }" ''
run_build own-repos "$MIRROR"
assert_eq "own plugin repositories: left alone, no portal added" \
  "plugins: maven https://example.invalid/other/" "$OUT"

# ---- SAGE_MAVEN_MIRROR_URL unset: no change at all ---------------------------------------------
run_build implicit ''
assert_eq "unset: no plugin repositories added" "" "$OUT"
run_build explicit ''
assert_eq "unset: gradlePluginPortal() unchanged" \
  "plugins: Gradle Central Plugin Repository $PORTAL" "$OUT"
run_build central ''
assert_eq "unset: mavenCentral() unchanged" \
  "plugins: maven https://example.invalid/other/"$'\n'"plugins: MavenRepo $CENTRAL"$'\n'"project: maven https://example.invalid/other/"$'\n'"project: MavenRepo $CENTRAL" "$OUT"

echo "bash ${BASH_VERSION}: $PASSED passed, $FAILED failed"
[ "$FAILED" -eq 0 ]
