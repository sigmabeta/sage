#!/usr/bin/env bash
#
# ci-actions-test.sh — structure checks for the shared CI pieces, with no network and no runner:
#   .github/actions/setup/action.yml      the composite setup action
#   .github/workflows/static-analysis.yml the reusable static-analysis workflow
#   .github/workflows/ci.yml              SAGE's own CI, which uses the composite by local path
#
# It parses each file with Ruby's YAML and asserts what a reviewer would otherwise check by eye:
# the inputs an app relies on exist, permissions are declared, no `${{ }}` expression reaches a
# shell, every `uses:` is pinned, secrets are never inherited, and the workflow's inlined setup
# steps agree with the composite's. Then it runs the shell the steps run: android-sdk.sh (the SDK spec,
# id validation, native detection, cache paths) and the environment export (cache-url), in
# throwaway repositories. Needs bash, git and ruby.
#
# Usage: scripts/tests/ci-actions-test.sh
#        CI_ACTIONS_ROOT=<dir> scripts/tests/ci-actions-test.sh   check another copy of .github
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="${CI_ACTIONS_ROOT:-$(cd "$HERE/../.." && pwd)}"

if ! command -v ruby >/dev/null 2>&1; then
  echo "FAIL: ruby is required to parse the workflow files" >&2
  exit 1
fi

ruby -ryaml - "$ROOT/.github/actions/setup/action.yml" \
  "$ROOT/.github/workflows/static-analysis.yml" "$ROOT/.github/workflows/ci.yml" <<'RUBY'
action_path, workflow_path, ci_path = ARGV
$passed = 0
$failed = 0

def check(ok, message)
  if ok
    $passed += 1
  else
    $failed += 1
    warn "FAIL: #{message}"
  end
end

def load(path)
  YAML.safe_load(File.read(path), aliases: false)
rescue StandardError => e
  warn "FAIL: #{path} does not parse: #{e.message}"
  exit 1
end

# YAML 1.1 reads a bare `on` as true; accept either key.
def trigger(doc)
  doc.key?('on') ? doc['on'] : doc[true]
end

def steps_of(doc)
  if doc['runs']
    doc['runs']['steps'] || []
  else
    (doc['jobs'] || {}).values.flat_map { |job| job['steps'] || [] }
  end
end

action = load(action_path)
workflow = load(workflow_path)
ci = load(ci_path)
docs = { 'action.yml' => action, 'static-analysis.yml' => workflow, 'ci.yml' => ci }

# ---- the composite action ----------------------------------------------------------------------
check(action.dig('runs', 'using') == 'composite', 'the setup action is a composite action')
action_inputs = action['inputs'] || {}
%w[checkout ref submodules fetch-depth lfs java-version java-distribution android-packages android-native gradle
   cache-url cache-user cache-password cache-user-var cache-password-var env maven-mirror].each do |name|
  check(action_inputs.key?(name), "setup action has input #{name}")
end
# What every SAGE app needs (.github/README.md, "Defaults"); the workflow is checked against these.
APP_DEFAULTS = {
  'submodules' => 'recursive',
  'fetch-depth' => '0',
  'lfs' => 'true',
  'android-packages' => 'sage',
  'android-native' => 'auto',
  'cache-url' => '',
}.freeze
APP_DEFAULTS.each do |name, value|
  check(action_inputs.dig(name, 'default') == value, "setup action defaults #{name} to '#{value}'")
end
check(action_inputs.dig('checkout', 'default') == 'true', 'the action checks out unless told not to')
check(File.exist?(File.join(File.dirname(action_path), 'android-sdk.sh')), 'the SDK script is checked in beside the action')
check(action_inputs.dig('maven-mirror', 'default').to_s.start_with?('https://'), 'the Maven Central mirror defaults to an https URL')
check(File.exist?(File.join(File.dirname(action_path), 'maven-central-mirror.init.gradle')), 'the mirror init script is checked in beside the action')

steps_of(action).each do |step|
  next unless step['run']

  check(step['shell'] == 'bash', "composite run step #{step['name'] || '?'} sets shell: bash")
end

# ---- the reusable workflow ---------------------------------------------------------------------
call = (trigger(workflow) || {})['workflow_call'] || {}
check(!call.empty?, 'static-analysis is a workflow_call workflow')
workflow_inputs = call['inputs'] || {}
%w[submodules fetch-depth lfs java-version java-distribution android-packages android-native tasks gradle-args
   pre-script post-script env cache-url cache-user-var cache-password-var report-name report-path
   if-no-files-found].each do |name|
  check(workflow_inputs.key?(name), "static-analysis has input #{name}")
end
APP_DEFAULTS.each do |name, value|
  check(workflow_inputs.dig(name, 'default') == value, "static-analysis defaults #{name} to '#{value}'")
end
workflow_inputs.each do |name, spec|
  check(spec.is_a?(Hash) && spec['type'] == 'string', "static-analysis input #{name} is typed")
end
%w[cache-user cache-password].each do |name|
  secret = (call['secrets'] || {})[name]
  check(secret.is_a?(Hash) && secret['required'] == false, "static-analysis secret #{name} is optional")
end
check(workflow.dig('permissions', 'contents') == 'read', 'static-analysis declares read-only contents at the top')
(workflow['jobs'] || {}).each do |id, job|
  perms = job['permissions']
  check(perms.is_a?(Hash) && perms['contents'] == 'read', "job #{id} declares its own permissions")
  check(perms.is_a?(Hash) && (perms.values - ['read']).empty?, "job #{id} asks for nothing beyond read")
end
check(ci.dig('permissions', 'contents') == 'read', 'ci declares read-only contents')

# ---- every file --------------------------------------------------------------------------------
docs.each do |label, doc|
  steps_of(doc).each do |step|
    if step['run']
      check(!step['run'].include?('${{'), "#{label}: step #{step['name'] || step['run'][0, 30]} has no ${{ }} in its script")
    end
    uses = step['uses']
    next unless uses

    if uses.start_with?('./')
      check(label == 'ci.yml', "#{label}: only ci.yml may use a local path (#{uses})")
    else
      check(uses =~ /\A[\w.-]+\/[\w.-]+(\/[\w.\/-]+)?@(v\d+|v\d+\.\d+\.\d+|[0-9a-f]{40})\z/,
            "#{label}: #{uses} is pinned to a version tag or a full commit")
    end
  end
  text = File.read({ 'action.yml' => action_path, 'static-analysis.yml' => workflow_path, 'ci.yml' => ci_path }[label])
  check(text !~ /secrets:\s*inherit/, "#{label}: secrets are passed one by one, never inherited")
  check(text !~ /pull_request_target/, "#{label}: no pull_request_target")
end

# ---- the two copies of the setup steps agree ---------------------------------------------------
remote = lambda do |doc|
  steps_of(doc).map { |s| s['uses'] }.compact.reject { |u| u.start_with?('./') }.sort
end
action_remote = remote.call(action) - ['actions/upload-artifact@v4']
workflow_remote = remote.call(workflow) - ['actions/upload-artifact@v4']
check(action_remote == workflow_remote, "composite and workflow use the same actions (#{action_remote} vs #{workflow_remote})")
export = lambda do |doc|
  step = steps_of(doc).find { |s| s['name'] == 'Export the build environment' }
  step && step['run']
end
check(!export.call(action).nil? && export.call(action) == export.call(workflow),
      'the environment-export script is identical in the composite and the workflow')

check(export.call(action).to_s.include?('export_var GRADLE_CACHE_URL'), 'the export step exports cache-url as GRADLE_CACHE_URL')

# The SDK steps: same names, conditions, actions and inputs; the script is the checked-in file in the
# action and an inlined copy in the workflow.
SDK_STEPS = ['Resolve the Android SDK packages', 'Set up the Android SDK', 'Locate the native SDK packages',
             'Cache the native SDK packages', 'Install the native SDK packages'].freeze
sdk_shape = lambda do |doc|
  SDK_STEPS.map do |name|
    step = steps_of(doc).find { |s| s['name'] == name }
    step && [step['id'], step['if'], step['uses'], step['with'], (step['env'] || {}).keys - ['ACTION_PATH']]
  end
end
check(!sdk_shape.call(action).include?(nil), 'the setup action has every SDK step')
check(sdk_shape.call(action) == sdk_shape.call(workflow), 'the SDK steps agree between the composite and the workflow')
sdk_run = lambda do |doc|
  step = steps_of(doc).find { |s| s['name'] == SDK_STEPS.first }
  step && step['run']
end
sdk_script = File.join(File.dirname(action_path), 'android-sdk.sh')
inlined_sdk = sdk_run.call(workflow).to_s[/<<'SAGE_SDK_EOF'\n(.*?)^SAGE_SDK_EOF$/m, 1]
check(!inlined_sdk.nil? && File.exist?(sdk_script) && inlined_sdk == File.read(sdk_script),
      'the SDK script inlined in the workflow is identical to android-sdk.sh')
check(sdk_run.call(action).to_s.include?('android-sdk.sh" resolve'), 'the action runs its android-sdk.sh')
setup_android = steps_of(action).find { |s| s['uses'].to_s.start_with?('android-actions/setup-android') }
check(setup_android && setup_android.dig('with', 'packages') == '${{ steps.sdk.outputs.packages }}',
      'setup-android installs the resolved packages, never the raw input')

check(workflow_inputs.dig('maven-mirror', 'default') == action_inputs.dig('maven-mirror', 'default'),
      'the workflow and the composite default maven-mirror to the same URL')
mirror_script = lambda do |doc|
  step = steps_of(doc).find { |s| s['name'] == 'Put the Maven Central mirror first' }
  step && step['run']
end
workflow_mirror = mirror_script.call(workflow).to_s
inlined = workflow_mirror[/<<'SAGE_INIT_EOF'\n(.*?)^SAGE_INIT_EOF$/m, 1]
init_file = File.join(File.dirname(action_path), 'maven-central-mirror.init.gradle')
check(!inlined.nil? && inlined == File.read(init_file),
      'the init script inlined in the workflow is identical to maven-central-mirror.init.gradle')
check(!mirror_script.call(action).nil? && workflow_mirror.include?('SAGE_MAVEN_MIRROR_URL<<'),
      'both setups export SAGE_MAVEN_MIRROR_URL')
wf_steps = steps_of(workflow)
mirror_at = wf_steps.index { |s| s['name'] == 'Put the Maven Central mirror first' }
gradle_at = wf_steps.index { |s| s['uses'] == 'gradle/actions/setup-gradle@v4' }
check(mirror_at && gradle_at && mirror_at > gradle_at, 'the workflow installs the mirror after its Gradle setup')

# ---- SAGE's own CI uses the composite ----------------------------------------------------------
ci_uses = steps_of(ci).map { |s| s['uses'] }.compact
check(ci_uses.include?('./.github/actions/setup'), 'ci.yml uses the composite by local path')
check((ci_uses & %w[actions/setup-java@v4 gradle/actions/setup-gradle@v4 android-actions/setup-android@v3]).empty?,
      'ci.yml no longer repeats the steps the composite owns')
steps_of(ci).select { |s| s['uses'] == './.github/actions/setup' }.each do |s|
  check(s.dig('with', 'checkout') == 'false', 'ci.yml checks out itself before a local-path action')
  check(!(s['with'] || {}).key?('android-packages'), 'ci.yml takes the SDK packages from the spec (the default)')
end

puts "ci-actions-test (structure): #{$passed} passed, #{$failed} failed"
exit($failed.zero? ? 0 : 1)
RUBY
structure_status=$?


# ---- the shell the steps run -------------------------------------------------------------------
SDK="$ROOT/.github/actions/setup/android-sdk.sh"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
passed=0
failed=0
ok() { passed=$((passed + 1)); }
bad() { failed=$((failed + 1)); echo "FAIL: $1" >&2; }

# The value of output $2 in the GITHUB_OUTPUT-format file $1 (`name<<delimiter` blocks).
output_of() {
  awk -v name="$2" '
    $0 ~ "^" name "<<" { delim = substr($0, length(name) + 3); inside = 1; next }
    inside && $0 == delim { exit }
    inside { print }
  ' "$1"
}

# A fresh repository in $WORK/<name>; prints its path.
new_repo() {
  local dir="$WORK/$1"
  mkdir -p "$dir"
  git -C "$dir" init -q
  printf '%s' "$dir"
}

SPEC_TEXT='# SDK packages SAGE builds against.
packages=platform-tools platforms;android-37.0 build-tools;37.0.0

  native-packages = ndk;29.0.14206865 cmake;3.22.1
compile-sdk=37'

# Runs `android-sdk.sh resolve` in repo $1 with android-packages $2 and android-native $3 (default
# auto); output file in $OUT, status in $rc.
resolve_in() {
  OUT="$WORK/out-$RANDOM$RANDOM"
  : > "$OUT"
  (cd "$1" && GITHUB_OUTPUT="$OUT" RUNNER_OS=Linux ANDROID_PACKAGES="$2" ANDROID_NATIVE="${3:-auto}" bash "$SDK" resolve) > "$WORK/log" 2>&1
  rc=$?
}

expect() { # <description> <actual> <expected>
  if [ "$2" = "$3" ]; then ok; else bad "$1: got '$2', want '$3'"; fi
}

# An app: the spec in sage/, no CMake of its own (CMake inside sage/ does not count).
app="$(new_repo app)"
mkdir -p "$app/sage/gradle" "$app/sage/native"
printf '%s\n' "$SPEC_TEXT" > "$app/sage/gradle/android-sdk.properties"
touch "$app/sage/native/CMakeLists.txt"
git -C "$app" add -A
resolve_in "$app" sage
expect 'app: resolve succeeds' "$rc" 0
expect 'app: packages from sage/gradle' "$(output_of "$OUT" packages)" 'platform-tools platforms;android-37.0 build-tools;37.0.0'
expect 'app: no CMake of its own, no native packages' "$(output_of "$OUT" native)" ''
expect 'app: no native cache key' "$(output_of "$OUT" native-key)" ''
resolve_in "$app" sage true
expect 'android-native true: resolve succeeds' "$rc" 0
expect 'android-native true: native packages without CMake sources' "$(output_of "$OUT" native)" 'ndk;29.0.14206865 cmake;3.22.1'
expect 'android-native true: cache key' "$(output_of "$OUT" native-key)" 'sage-android-native-Linux-ndk;29.0.14206865-cmake;3.22.1'
expect 'android-native true: packages still installed' "$(output_of "$OUT" packages)" 'platform-tools platforms;android-37.0 build-tools;37.0.0'

# The same app with CMake sources of its own (an untracked file does not count; a tracked one does).
mkdir -p "$app/emulators/core"
touch "$app/emulators/core/CMakeLists.txt"
resolve_in "$app" sage
expect 'app: untracked CMake does not count' "$(output_of "$OUT" native)" ''
git -C "$app" add -A
resolve_in "$app" sage
expect 'native app: resolve succeeds' "$rc" 0
expect 'native app: native packages' "$(output_of "$OUT" native)" 'ndk;29.0.14206865 cmake;3.22.1'
expect 'native app: cache key on the exact ids' "$(output_of "$OUT" native-key)" 'sage-android-native-Linux-ndk;29.0.14206865-cmake;3.22.1'
resolve_in "$app" sage false
expect 'android-native false: resolve succeeds' "$rc" 0
expect 'android-native false: no native packages despite CMake sources' "$(output_of "$OUT" native)" ''
expect 'android-native false: no native cache key' "$(output_of "$OUT" native-key)" ''
expect 'android-native false: packages still installed' "$(output_of "$OUT" packages)" 'platform-tools platforms;android-37.0 build-tools;37.0.0'
for bad_mode in yes TRUE '' 'auto ' 'false;x'; do
  OUT="$WORK/out-mode"
  : > "$OUT"
  (cd "$app" && GITHUB_OUTPUT="$OUT" ANDROID_PACKAGES=sage ANDROID_NATIVE="$bad_mode" bash "$SDK" resolve) > "$WORK/log" 2>&1
  rc=$?
  expect "android-native '$bad_mode' is rejected" "$rc" 1
  if grep -q "::error::android-native must be" "$WORK/log"; then ok; else bad "android-native '$bad_mode': a clear error"; fi
  if [ -s "$OUT" ]; then bad "android-native '$bad_mode' wrote outputs"; else ok; fi
done

# SAGE itself: the spec in gradle/.
sage="$(new_repo sage)"
mkdir -p "$sage/gradle"
printf '%s\n' "$SPEC_TEXT" > "$sage/gradle/android-sdk.properties"
git -C "$sage" add -A
resolve_in "$sage" sage
expect 'SAGE: resolve succeeds' "$rc" 0
expect 'SAGE: packages from gradle/' "$(output_of "$OUT" packages)" 'platform-tools platforms;android-37.0 build-tools;37.0.0'

# An explicit list overrides the sentinel and installs no native packages; '' resolves nothing.
resolve_in "$app" 'platform-tools platforms;android-36'
expect 'explicit list: resolve succeeds' "$rc" 0
expect 'explicit list: used as given' "$(output_of "$OUT" packages)" 'platform-tools platforms;android-36'
expect 'explicit list: no native packages' "$(output_of "$OUT" native)" ''
resolve_in "$app" ''
expect "empty: resolve succeeds" "$rc" 0
expect 'empty: no packages' "$(output_of "$OUT" packages)" ''

# No spec file: a clear failure.
bare="$(new_repo bare)"
resolve_in "$bare" sage
expect 'no spec: resolve fails' "$rc" 1
if grep -q '::error::.*android-sdk.properties' "$WORK/log"; then ok; else bad 'no spec: the error names the spec file'; fi

# Bad ids, in the spec and in an explicit list, are rejected and never reach the output.
for bad_id in 'platforms;android-37$(touch pwned)' 'a`id`' 'ndk;..' '..' 'build-tools;37/../..' 'x;' ';x' 'a|b' "tools'"; do
  printf 'packages=platform-tools %s\n' "$bad_id" > "$sage/gradle/android-sdk.properties"
  resolve_in "$sage" sage
  expect "spec id '$bad_id' is rejected" "$rc" 1
  if [ -s "$OUT" ]; then bad "spec id '$bad_id' wrote outputs"; else ok; fi
  resolve_in "$sage" "platform-tools $bad_id"
  expect "explicit id '$bad_id' is rejected" "$rc" 1
done
if [ -e "$sage/pwned" ] || [ -e "$WORK/pwned" ]; then bad 'a spec value ran as shell'; else ok; fi
printf 'native-packages=ndk;29.0.14206865 cmake;3.22.1 bad$x\npackages=platform-tools\n' > "$sage/gradle/android-sdk.properties"
resolve_in "$sage" sage
expect 'a bad native id is rejected even with no CMake sources' "$rc" 1
printf 'packages platform-tools\n' > "$sage/gradle/android-sdk.properties"
resolve_in "$sage" sage
expect 'a line without = is rejected' "$rc" 1
printf '# only a comment\nnative-packages=ndk;29.0.14206865\n' > "$sage/gradle/android-sdk.properties"
resolve_in "$sage" sage
expect 'a spec without packages is rejected' "$rc" 1
printf 'packages=platform-tools\r\nnative-packages=ndk;29.0.14206865\r\n' > "$sage/gradle/android-sdk.properties"
resolve_in "$sage" sage
expect 'CRLF line endings are accepted' "$(output_of "$OUT" packages)" 'platform-tools'

# locate: paths under ANDROID_SDK_ROOT, else ANDROID_HOME.
OUT="$WORK/locate"
: > "$OUT"
GITHUB_OUTPUT="$OUT" NATIVE='ndk;29.0.14206865 cmake;3.22.1' ANDROID_SDK_ROOT=/opt/sdk/ ANDROID_HOME=/ignored \
  bash "$SDK" locate > "$WORK/log" 2>&1
expect 'locate: paths under ANDROID_SDK_ROOT' "$(output_of "$OUT" native-paths)" "/opt/sdk/ndk/29.0.14206865
/opt/sdk/cmake/3.22.1"
: > "$OUT"
(unset ANDROID_SDK_ROOT; GITHUB_OUTPUT="$OUT" NATIVE='ndk;29.0.14206865' ANDROID_HOME=/home/sdk bash "$SDK" locate) > "$WORK/log" 2>&1
expect 'locate: falls back to ANDROID_HOME' "$(output_of "$OUT" native-paths)" '/home/sdk/ndk/29.0.14206865'
(unset ANDROID_SDK_ROOT ANDROID_HOME; GITHUB_OUTPUT="$OUT" NATIVE='ndk;29.0.14206865' bash "$SDK" locate) > "$WORK/log" 2>&1
expect 'locate: fails with no SDK root' "$?" 1
GITHUB_OUTPUT="$OUT" NATIVE='ndk;../../etc' ANDROID_HOME=/sdk bash "$SDK" locate > "$WORK/log" 2>&1
expect 'locate: rejects a path-escaping id' "$?" 1

# install: sdkmanager receives each id as its own argument.
mkdir -p "$WORK/bin"
printf '#!/usr/bin/env bash\nprintf "[%%s]" "$@" > "%s/sdkmanager-args"\n' "$WORK" > "$WORK/bin/sdkmanager"
chmod +x "$WORK/bin/sdkmanager"
PATH="$WORK/bin:$PATH" NATIVE='ndk;29.0.14206865 cmake;3.22.1' bash "$SDK" install > "$WORK/log" 2>&1
expect 'install: runs sdkmanager with the ids' "$(cat "$WORK/sdkmanager-args" 2>/dev/null)" '[ndk;29.0.14206865][cmake;3.22.1]'

# ---- cache-url, through the action's own export script ----------------------------------------
EXPORT="$WORK/export.sh"
ruby -ryaml -e '
  doc = YAML.safe_load(File.read(ARGV[0]), aliases: false)
  step = doc["runs"]["steps"].find { |s| s["name"] == "Export the build environment" }
  File.write(ARGV[1], step["run"])
' "$ROOT/.github/actions/setup/action.yml" "$EXPORT"

# Runs the export with cache-url $1; the GITHUB_ENV file in $ENVF, stdout in $WORK/log, status in $rc.
export_with() {
  ENVF="$WORK/env-$RANDOM$RANDOM"
  : > "$ENVF"
  GITHUB_ENV="$ENVF" CACHE_URL="$1" CACHE_USER='' CACHE_PASSWORD='' CACHE_USER_VAR=GRADLE_CACHE_USER \
    CACHE_PASSWORD_VAR=GRADLE_CACHE_PASSWORD EXTRA_ENV='' bash "$EXPORT" > "$WORK/log" 2>&1
  rc=$?
}
export_with 'https://cache.example/cache/'
expect 'cache-url: accepted' "$rc" 0
expect 'cache-url: exported as GRADLE_CACHE_URL' "$(output_of "$ENVF" GRADLE_CACHE_URL)" 'https://cache.example/cache/'
if grep -qx '::add-mask::https://cache.example/cache/' "$WORK/log"; then ok; else bad 'cache-url: masked'; fi
export_with ''
expect 'cache-url empty: accepted' "$rc" 0
if grep -q GRADLE_CACHE_URL "$ENVF"; then bad 'cache-url empty: nothing exported'; else ok; fi
for bad_url in 'http://cache.example/cache/' 'https://' 'cache.example' 'https://cache.example/a b' "https://cache.example/
INJECTED=1"; do
  export_with "$bad_url"
  expect "cache-url '$bad_url' is rejected" "$rc" 1
  if [ -s "$ENVF" ]; then bad "cache-url '$bad_url' wrote the environment"; else ok; fi
done

echo "ci-actions-test (shell): $passed passed, $failed failed"
[ "$structure_status" -eq 0 ] && [ "$failed" -eq 0 ]
