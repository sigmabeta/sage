#!/usr/bin/env bash
#
# ci-actions-test.sh — structure checks for the shared CI pieces, with no network and no runner:
#   .github/actions/setup/action.yml      the composite setup action
#   .github/workflows/static-analysis.yml the reusable static-analysis workflow
#   .github/workflows/ci.yml              SAGE's own CI, which uses the composite by local path
#   .github/workflows/web.yml             the reusable web workflow (build once, smoke the image)
#   .github/workflows/pr-cache-cleanup.yml  deletes a closed pull request's Actions caches
#   .github/workflows/release-cut.yml, release-publish.yml, nightly-prepare.yml, nightly-publish.yml,
#   .github/workflows/play-promote.yml   the reusable release process (docs/releasing.md)
#   .github/templates/Dockerfile.web      the two-target Dockerfile the web workflow expects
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

# Ruby's default encoding follows the locale; read these UTF-8 files as UTF-8 even when no LANG is set.
export RUBYOPT="${RUBYOPT:+$RUBYOPT }-EUTF-8"

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="${CI_ACTIONS_ROOT:-$(cd "$HERE/../.." && pwd)}"

if ! command -v ruby >/dev/null 2>&1; then
  echo "FAIL: ruby is required to parse the workflow files" >&2
  exit 1
fi

ruby -ryaml - "$ROOT/.github/actions/setup/action.yml" \
  "$ROOT/.github/workflows/static-analysis.yml" "$ROOT/.github/workflows/ci.yml" \
  "$ROOT/.github/workflows/web.yml" "$ROOT/.github/workflows/pr-cache-cleanup.yml" \
  "$ROOT/.github/templates/Dockerfile.web" \
  "$ROOT/scripts/verify.sh" <<'RUBY'
action_path, workflow_path, ci_path, web_path, pr_path, template_path, verify_path = ARGV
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
web = load(web_path)
cleanup = load(pr_path)
docs = { 'action.yml' => action, 'static-analysis.yml' => workflow, 'ci.yml' => ci, 'web.yml' => web,
         'pr-cache-cleanup.yml' => cleanup }
paths = { 'action.yml' => action_path, 'static-analysis.yml' => workflow_path, 'ci.yml' => ci_path,
          'web.yml' => web_path, 'pr-cache-cleanup.yml' => pr_path }

# ---- the composite action ----------------------------------------------------------------------
check(action.dig('runs', 'using') == 'composite', 'the setup action is a composite action')
action_inputs = action['inputs'] || {}
%w[checkout ref submodules fetch-depth lfs java-version java-distribution android-packages android-native gradle
   cache-url cache-user cache-password cache-encryption-key build-logic-cache cache-read-only
   gradle-home-cache-excludes cache-user-var cache-password-var env maven-mirror].each do |name|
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
   pre-script post-script env cache-url cache-user-var cache-password-var build-logic-cache cache-read-only
   gradle-home-cache-excludes report-name report-path if-no-files-found].each do |name|
  check(workflow_inputs.key?(name), "static-analysis has input #{name}")
end
APP_DEFAULTS.each do |name, value|
  check(workflow_inputs.dig(name, 'default') == value, "static-analysis defaults #{name} to '#{value}'")
end
workflow_inputs.each do |name, spec|
  check(spec.is_a?(Hash) && spec['type'] == 'string', "static-analysis input #{name} is typed")
end
%w[cache-user cache-password cache-encryption-key].each do |name|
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
  text = File.read(paths[label])
  check(text !~ /secrets:\s*inherit/, "#{label}: secrets are passed one by one, never inherited")
  check(text !~ /pull_request_target/, "#{label}: no pull_request_target")
  check(text !~ /android-actions\/setup-android/, "#{label}: sdkmanager comes from the runner, not setup-android")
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
sdk_step = lambda do |doc|
  steps_of(doc).find { |s| s['name'] == SDK_STEPS[1] }
end
check(sdk_step.call(action)['run'].to_s.include?('android-sdk.sh" sdk'),
      'the action installs the packages with its own sdk mode')
check(!sdk_step.call(action)['run'].to_s.include?('$RUNNER_TEMP'),
      'the action runs its checked-in script, not an inlined copy')
check(!sdk_step.call(action).key?('uses'), 'the sdk step is a script, not a third-party action')
check((sdk_step.call(action)['env'] || {})['PACKAGES'] == '${{ steps.sdk.outputs.packages }}',
      'the action installs the resolved packages, never the raw input')
check((sdk_step.call(workflow)['env'] || {})['PACKAGES'] == '${{ steps.sdk.outputs.packages }}',
      'the workflow installs the resolved packages, never the raw input')

# The native cache and install cover only what the runner image lacks: locate decides, so its outputs
# feed the cache key and paths and the install, and both steps skip when nothing is missing.
{ 'action.yml' => action, 'static-analysis.yml' => workflow, 'web.yml' => web }.each do |label, doc|
  cache = steps_of(doc).find { |s| s['name'] == SDK_STEPS[3] }
  install = steps_of(doc).find { |s| s['name'] == SDK_STEPS[4] }
  check(cache && cache['if'] == "steps.native.outputs.missing != ''",
        "#{label}: the native cache is skipped when the image has every package")
  check(cache && cache.dig('with', 'path') == '${{ steps.native.outputs.native-paths }}',
        "#{label}: the native cache holds only the missing packages' paths")
  check(cache && cache.dig('with', 'key') == '${{ steps.native.outputs.native-key }}',
        "#{label}: the native cache is keyed on the missing packages")
  check(install && install['if'].to_s.include?("steps.native.outputs.missing != ''"),
        "#{label}: the native install is skipped when the image has every package")
  check(install && (install['env'] || {})['NATIVE'] == '${{ steps.native.outputs.missing }}',
        "#{label}: the native install receives the missing packages")
end

# The configuration cache survives between runs only with a cache-encryption-key. The action takes
# it as an input, the workflows as an optional secret; each hands it to setup-gradle.
check(action_inputs.dig('cache-encryption-key', 'default') == '', 'cache-encryption-key defaults to empty')
gradle_key = lambda do |doc|
  step = steps_of(doc).find { |s| s['uses'] == 'gradle/actions/setup-gradle@v4' }
  step && step.dig('with', 'cache-encryption-key')
end
check(gradle_key.call(action) == '${{ inputs.cache-encryption-key }}',
      'the action passes cache-encryption-key to setup-gradle')
check(gradle_key.call(workflow) == '${{ secrets.cache-encryption-key }}',
      'static-analysis passes cache-encryption-key to setup-gradle')
check(gradle_key.call(web) == '${{ secrets.cache-encryption-key }}',
      'web passes cache-encryption-key to setup-gradle')

# ---- the build-logic output cache and cache-read-only -----------------------------------------
# Gradle counts the included build-logic builds' outputs as configuration-cache inputs, so a fresh
# runner reuses the configuration cache only when their build/ directories are restored too. The
# step and its key are the same in the action and both workflows.
BUILD_LOGIC_PATHS = <<~PATHS.strip
  sage-build-logic/build
  sage-build-logic/*/build
  sage/sage-build-logic/build
  sage/sage-build-logic/*/build
  build-logic/build
  build-logic/*/build
PATHS
BUILD_LOGIC_KEY = "sage-build-logic-${{ runner.os }}-${{ inputs.java-distribution }}-${{ inputs.java-version }}-" \
                  "${{ hashFiles('sage-build-logic/**', 'sage/sage-build-logic/**', 'build-logic/**', " \
                  "'!**/build/**', '!**/.gradle/**', '!**/build-cache/**', 'gradle/libs.versions.toml', " \
                  "'sage/gradle/libs.versions.toml', 'gradle/wrapper/gradle-wrapper.properties') }}"
build_logic_step = lambda do |doc|
  steps_of(doc).find { |s| s['uses'] == 'actions/cache@v4' && s.dig('with', 'key').to_s.start_with?('sage-build-logic-') }
end
gradle_step = lambda do |doc|
  steps_of(doc).find { |s| s['uses'] == 'gradle/actions/setup-gradle@v4' }
end
# ci.yml calls the composite by local path; only these three carry the steps themselves.
setup_docs = { 'action.yml' => action, 'static-analysis.yml' => workflow, 'web.yml' => web }
setup_docs.each do |label, doc|
  step = build_logic_step.call(doc)
  check(!step.nil?, "#{label}: caches the build-logic build outputs")
  next unless step

  check(step.dig('with', 'path').to_s.strip == BUILD_LOGIC_PATHS,
        "#{label}: the build-logic cache restores every included build's build/ directory")
  check(step.dig('with', 'key') == BUILD_LOGIC_KEY,
        "#{label}: the build-logic cache key hashes the build logic and the Gradle pins")
  check(!(step['with'] || {}).key?('restore-keys'), "#{label}: the build-logic cache is exact-match only")
  check(step['if'].to_s.include?("inputs.build-logic-cache == 'true'"),
        "#{label}: the build-logic cache is behind build-logic-cache")
  steps = steps_of(doc)
  at = steps.index(build_logic_step.call(doc))
  gradle_at = steps.index(gradle_step.call(doc))
  check(at == gradle_at + 1, "#{label}: the build-logic cache follows the Gradle setup")
end
check(action_inputs.dig('build-logic-cache', 'default') == 'true', 'build-logic-cache defaults to true')
check(action_inputs.dig('cache-read-only', 'default') == '', 'cache-read-only defaults to empty')
check(build_logic_step.call(action)['if'].to_s.include?("inputs.gradle == 'true'"),
      'the action caches build logic only when it sets Gradle up')

# The mapping is setup-gradle's own default when empty: read-only off the default branch, writable
# on it. 'true' and 'false' force it. Identical in all three, so it never drifts.
CACHE_READ_ONLY = "${{ inputs.cache-read-only == 'true' || (inputs.cache-read-only != 'false' && " \
                  'github.event.repository != null && github.ref_name != github.event.repository.default_branch) }}'
setup_docs.each do |label, doc|
  check(gradle_step.call(doc).dig('with', 'cache-read-only') == CACHE_READ_ONLY,
        "#{label}: maps cache-read-only so an empty value keeps setup-gradle's default")
end
check(export.call(action).to_s.include?('::error::cache-read-only'),
      'the action rejects a cache-read-only value other than true, false or empty')
setup_docs.each do |label, _doc|
  text = File.read(paths[label])
  check(text.include?('CACHE_READ_ONLY: ${{ inputs.cache-read-only }}'),
        "#{label}: passes cache-read-only to a script through env, not interpolation")
end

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

# ---- the web workflow --------------------------------------------------------------------------
web_call = (trigger(web) || {})['workflow_call'] || {}
check(!web_call.empty?, 'web is a workflow_call workflow')
web_inputs = web_call['inputs'] || {}
%w[submodules fetch-depth lfs java-version java-distribution android-packages android-native env maven-mirror
   cache-url cache-user-var cache-password-var build-logic-cache cache-read-only gradle-home-cache-excludes
   node-version node-version-file
   yarn-version yarn-version-file yarn-lock tool-cache-path tool-cache-key-files pre-build gradle-tasks
   gradle-args extra-gradle-args verify-bundle distribution-name distribution-path if-no-files-found
   image-dockerfile image-target image-dist-path image-context image-name image-platform image-build-args
   image-smoke].each do |name|
  check(web_inputs.key?(name), "web has input #{name}")
end
web_inputs.each do |name, spec|
  check(spec.is_a?(Hash) && spec['type'] == 'string', "web input #{name} is typed")
end
# Same defaults as the other pieces, except the NDK: a web build never needs it.
APP_DEFAULTS.merge('android-native' => 'false').each do |name, value|
  check(web_inputs.dig(name, 'default') == value, "web defaults #{name} to '#{value}'")
end
%w[java-version java-distribution android-packages maven-mirror cache-user-var cache-password-var build-logic-cache
   cache-read-only gradle-home-cache-excludes].each do |name|
  check(web_inputs.dig(name, 'default') == workflow_inputs.dig(name, 'default'),
        "web and static-analysis default #{name} alike")
end

# ---- gradle-home-cache-excludes: a pass-through, empty by default ------------------------------
# v8 defaulted it to the artifact transforms; setup-gradle deletes excluded paths right after
# restoring, and a reused configuration cache loads build-logic classes from instrumented jars under
# caches/<version>/transforms, so every reuse failed with a missing class. One default and one
# pass-through, identical in the composite and both workflows; '' passes nothing and caches them all.
GRADLE_HOME_CACHE_EXCLUDES = ""
{ 'action.yml' => action_inputs, 'static-analysis.yml' => workflow_inputs, 'web.yml' => web_inputs }.each do |label, inputs|
  check(inputs.dig('gradle-home-cache-excludes', 'default').to_s.strip == GRADLE_HOME_CACHE_EXCLUDES,
        "#{label}: defaults gradle-home-cache-excludes to empty")
end
setup_docs.each do |label, doc|
  check(gradle_step.call(doc).dig('with', 'gradle-home-cache-excludes') == '${{ inputs.gradle-home-cache-excludes }}',
        "#{label}: passes gradle-home-cache-excludes to setup-gradle")
end
check(web_inputs.dig('image-dockerfile', 'default') == '', 'web builds no image unless asked')
check(web_inputs.dig('image-target', 'default') == 'smoke', "web's image target is the template's `smoke`")
check(web_inputs.dig('gradle-tasks', 'default').to_s.include?(':apps:server:installDist'),
      'web builds the server distribution by default')
%w[cache-user cache-password cache-encryption-key].each do |name|
  secret = (web_call['secrets'] || {})[name]
  check(secret.is_a?(Hash) && secret['required'] == false, "web secret #{name} is optional")
end
check(web.dig('permissions', 'contents') == 'read', 'web declares read-only contents at the top')
(web['jobs'] || {}).each do |id, job|
  perms = job['permissions']
  check(perms.is_a?(Hash) && perms['contents'] == 'read', "web job #{id} declares its own permissions")
  check(perms.is_a?(Hash) && (perms.values - ['read']).empty?, "web job #{id} asks for nothing beyond read")
end

# The setup steps are static-analysis's, verbatim and in order (and those agree with the composite).
setup_end = wf_steps.index { |s| s['name'] == 'Put the Maven Central mirror first' }
web_steps = steps_of(web)
web_setup = web_steps.reject { |s| s['name'] == 'Check the web inputs' }.first((setup_end || -1) + 1)
check(setup_end && web_setup == wf_steps.first(setup_end + 1),
      "web's setup steps are static-analysis's, unchanged")
check(web_steps.first && web_steps.first['name'] == 'Check the web inputs', 'web checks its inputs before the setup')
gradle_step = web_steps.find { |s| s['name'] == 'Build the bundle and the server distribution' }
check(gradle_step && gradle_step['run'].include?('-Psage.js=true') &&
        gradle_step['run'].include?('-Dorg.gradle.isolated-projects=false'),
      'web builds with -Psage.js=true and isolated projects off')
check(web_steps.count { |s| s['run'].to_s.include?('./gradlew') } == 1, 'web runs Gradle exactly once')

# The image is built from the host's distribution: only the `dist` context, never pushed, and every
# image step is behind image-dockerfile.
image_from = web_steps.index { |s| s['name'] == 'Check the image distribution' }
check(!image_from.nil?, 'web has the image steps')
web_steps.drop(image_from || web_steps.size).each do |s|
  check(s['if'].to_s.include?("inputs.image-dockerfile != ''"), "web image step #{s['name'] || s['uses']} needs image-dockerfile")
end
build_image = web_steps.find { |s| s['uses'].to_s.start_with?('docker/build-push-action') }
check(build_image && build_image.dig('with', 'push') == false && build_image.dig('with', 'load') == true,
      'web loads the image and never pushes it')
check(build_image && build_image.dig('with', 'build-contexts') == 'dist=${{ inputs.image-dist-path }}',
      'web passes the distribution as the `dist` build context')
check(build_image && build_image.dig('with', 'target') == '${{ inputs.image-target }}', 'web builds the chosen target')
upload_at = web_steps.index { |s| s['uses'].to_s.start_with?('actions/upload-artifact') }
check(upload_at && image_from && upload_at < image_from, 'web uploads the distribution before the image steps')

# ---- the Dockerfile template -------------------------------------------------------------------
# Instructions, with comments dropped and `\` continuations joined.
instructions = File.read(template_path).gsub(/\\\n/, ' ').lines.map(&:strip)
                   .reject { |l| l.empty? || l.start_with?('#') }
stages = []
instructions.each do |line|
  if (m = line.match(/\AFROM\s+(?:--platform=\S+\s+)?(\S+)\s+AS\s+(\S+)\z/i))
    stages << { from: m[1], name: m[2], body: [] }
  elsif stages.empty?
    check(false, "template: '#{line}' comes before the first FROM")
  else
    stages.last[:body] << line
  end
end
stage = ->(name) { stages.find { |s| s[:name] == name } }
check(stages.last && stages.last[:name] == 'runtime', 'template: the last stage (the default target) is runtime')
check(stage.call('runtime-base') && stage.call('runtime-base')[:body].none? { |l| l =~ /--from=/i },
      'template: runtime-base copies from no stage or context')
%w[smoke runtime].each do |name|
  s = stage.call(name)
  check(s && s[:from] == 'runtime-base', "template: #{name} starts from runtime-base")
  check(s && s[:body].size == 1 && s[:body].first.start_with?('COPY '), "template: #{name} is a single COPY")
end
check(stage.call('smoke') && stage.call('smoke')[:body].first =~ /\ACOPY --from=dist /,
      'template: smoke copies the `dist` build context')
check(stage.call('runtime') && stage.call('runtime')[:body].first =~ /\ACOPY --from=build /,
      'template: runtime copies the build stage')
check(stages.reject { |s| s[:name] == 'smoke' }.none? { |s| s[:body].any? { |l| l.include?('--from=dist') } },
      'template: only smoke reads the `dist` context')
check(stage.call('build') && stage.call('build')[:body].any? { |l| l.include?('-Psage.js=true') },
      'template: the build stage builds with -Psage.js=true')

# ---- the pull-request cache cleanup ------------------------------------------------------------
# A pull request's caches live under refs/pull/<n>/merge, which no other ref restores: they only take
# space from the branch entries under the same 10 GB limit. One job deletes them, with actions: write
# and nothing else, no checkout and no third-party action; a fork's read-only token only warns.
cleanup_triggers = trigger(cleanup) || {}
check(cleanup_triggers.key?('workflow_call'), 'pr-cache-cleanup is callable with workflow_call')
check((cleanup_triggers['pull_request'] || {})['types'] == ['closed'],
      'pr-cache-cleanup runs when a pull request in this repository closes')
check((cleanup['permissions'] || {}).empty?, 'pr-cache-cleanup gives the workflow no permissions')
cleanup_jobs = cleanup['jobs'] || {}
check(cleanup_jobs.size == 1, 'pr-cache-cleanup is a single job')
cleanup_job = cleanup_jobs.values.first || {}
check(cleanup_job['runs-on'] == 'ubuntu-latest', 'pr-cache-cleanup runs on ubuntu-latest')
check((cleanup_job['permissions'] || {}) == { 'actions' => 'write' },
      'pr-cache-cleanup asks for actions: write and nothing else')
check(cleanup_job['if'].to_s.include?('github.event.pull_request.number'),
      'pr-cache-cleanup skips a run that carries no pull-request number')
cleanup_steps = cleanup_job['steps'] || []
check(!cleanup_steps.empty?, 'pr-cache-cleanup has its step')
cleanup_steps.each do |step|
  check(step['uses'].nil?, "pr-cache-cleanup uses no action (#{step['uses']})")
  check(!step['run'].to_s.include?('actions/checkout'), 'pr-cache-cleanup checks nothing out')
end
cleanup_delete = cleanup_steps.find { |s| s['run'] }
cleanup_env = (cleanup_delete || {})['env'] || {}
check(cleanup_env['GH_TOKEN'] == '${{ github.token }}', 'pr-cache-cleanup authenticates with the workflow token')
check(cleanup_env['GH_REPO'] == '${{ github.repository }}', 'pr-cache-cleanup names the repository through env')
check(cleanup_env['PR_NUMBER'] == '${{ github.event.pull_request.number }}',
      'pr-cache-cleanup reads the pull-request number through env')
cleanup_run = cleanup_delete['run'].to_s
check(['refs/pull/', 'gh cache list', 'gh cache delete'].all? { |needle| cleanup_run.include?(needle) },
      'pr-cache-cleanup lists and deletes caches under refs/pull/<n>/merge')

# ---- SAGE's own CI uses the composite ----------------------------------------------------------
ci_uses = steps_of(ci).map { |s| s['uses'] }.compact
check(ci_uses.include?('./.github/actions/setup'), 'ci.yml uses the composite by local path')
check((ci_uses & %w[actions/setup-java@v4 gradle/actions/setup-gradle@v4]).empty?,
      'ci.yml no longer repeats the steps the composite owns')
steps_of(ci).select { |s| s['uses'] == './.github/actions/setup' }.each do |s|
  check(s.dig('with', 'checkout') == 'false', 'ci.yml checks out itself before a local-path action')
  check(!(s['with'] || {}).key?('android-packages'), 'ci.yml takes the SDK packages from the spec (the default)')
  check(s.dig('with', 'cache-url') == '${{ vars.GRADLE_CACHE_URL }}', 'ci.yml passes the build-cache URL')
  check(s.dig('with', 'cache-user') == "${{ secrets.GRADLE_CACHE_USER || 'ci' }}", 'ci.yml passes the build-cache user')
  check(s.dig('with', 'cache-password') == '${{ secrets.GRADLE_CACHE_PASSWORD }}', 'ci.yml passes the build-cache password')
  check(s.dig('with', 'cache-encryption-key') == '${{ secrets.GRADLE_ENCRYPTION_KEY }}',
        'ci.yml passes the cache-encryption-key')
end

# verify splits into a matrix: one job per group of tasks, covering every task verify.sh defines
# exactly once, never stopping at the first failure, each uploading its own output whatever happens.
ci_verify = (ci['jobs'] || {})['verify'] || {}
defined = File.read(verify_path).scan(/^\s*"([a-z0-9-]+)\|(?:gradle|fn|shell)\|/).flatten
check(defined.size == defined.uniq.size, 'verify.sh defines each task once')
entries = ci_verify.dig('strategy', 'matrix', 'include') || []
check(entries.is_a?(Array) && !entries.empty?, 'ci verify runs as a matrix')
check(ci_verify.dig('strategy', 'fail-fast') == false, 'a failing entry does not cancel the others')
covered = entries.flat_map { |entry| entry['tasks'].to_s.split }
check(covered.sort == defined.sort, "ci matrix covers every verify.sh task exactly once (#{covered.sort} vs #{defined.sort})")
check(entries.map { |entry| entry['artifact'] }.compact.uniq.size == entries.size,
      'each matrix entry has its own artifact name')
check(entries.all? { |entry| entry['name'].to_s != '' }, 'each matrix entry has a readable name')
uploads = (ci_verify['steps'] || []).select { |s| s['uses'].to_s.start_with?('actions/upload-artifact') }
check(!uploads.empty?, 'ci verify uploads its output')
uploads.each do |step|
  check(step['if'] == 'always()', 'ci verify uploads on every outcome, not only a failure')
  check(step.dig('with', 'name').to_s.start_with?('verification-'), 'ci verify artifacts are per matrix entry')
end
check(uploads.map { |step| step.dig('with', 'name') }.uniq.size == uploads.size,
      'ci verify artifact names are unique')

# ---- the release workflows ---------------------------------------------------------------------
# Five reusable workflows carry the release process (docs/releasing.md). Each is callable only, hands
# its inputs to scripts through env, pins every action it uses, and keeps the inputs, secrets and
# outputs an app's caller and docs name. play-promote is the one that calls the setup action by
# local path, out of the app's sage/ submodule, because a reusable workflow cannot name the SAGE tag
# it was itself loaded from.
#
# None of them dispatches Pages: a called workflow can only narrow what the caller grants, and a
# nested job that asks for `actions: write` fails the whole run at startup when the caller grants
# only `actions: read`, even when the job is skipped. The app's own job dispatches the site after
# the publish job. `caller_permissions` below is what keeps every job within the caller example each
# workflow's header comment documents.
release_dir = File.dirname(workflow_path)
release_pieces = %w[release-cut release-publish nightly-prepare nightly-publish play-promote]
release = {}
release_pieces.each do |name|
  path = File.join(release_dir, "#{name}.yml")
  check(File.exist?(path), "the release workflow #{name}.yml exists")
  release[name] = File.exist?(path) ? load(path) : nil
end

release.each do |name, doc|
  next if doc.nil?

  check((trigger(doc) || {}).keys == ['workflow_call'], "#{name} runs only when called")
  check(!(doc['jobs'] || {}).empty?, "#{name} has a job")
  steps_of(doc).each do |step|
    if step['run']
      check(!step['run'].include?('${{'), "#{name}: step #{step['name'] || '?'} has no ${{ }} in its script")
    end
    uses = step['uses']
    next unless uses

    if uses == './sage/.github/actions/setup'
      check(name == 'play-promote', "#{name}: only play-promote uses the setup action from the submodule")
    else
      check(uses =~ /\A[\w.-]+\/[\w.-]+(\/[\w.\/-]+)?@(v\d+|v\d+\.\d+\.\d+|[0-9a-f]{40})\z/,
            "#{name}: #{uses} is pinned to a version tag or a full commit")
    end
  end
  text = File.read(File.join(release_dir, "#{name}.yml"))
  check(text !~ /secrets:\s*inherit/, "#{name}: secrets are passed one by one, never inherited")
  check(text !~ /pull_request_target/, "#{name}: no pull_request_target")
  (doc['jobs'] || {}).each do |id, job|
    check(job['permissions'].is_a?(Hash), "#{name}: job #{id} declares its own permissions")
  end
end

# A called workflow's job can only narrow what the calling job grants; asking for more fails the
# whole run at startup, skipped or not. Each workflow's header comment carries the caller example it
# documents, docs/releasing.md repeats it, and no job may ask for more than either grants.
PERMISSION_RANK = { 'write' => 2, 'read' => 1 }.freeze
caller_grant = lambda do |doc, name|
  next nil unless doc.is_a?(Hash) && doc['jobs'].is_a?(Hash)

  job = doc['jobs'].values.find { |j| j.is_a?(Hash) && j['uses'].to_s.include?("workflows/#{name}.yml@") }
  next nil if job.nil?

  # A job's permissions fall back to the workflow's, which is where docs/releasing.md's release-cut
  # example puts them.
  if job['permissions'].is_a?(Hash)
    job['permissions']
  elsif doc['permissions'].is_a?(Hash)
    doc['permissions']
  else
    {}
  end
end
yaml_or_nil = lambda do |text|
  YAML.safe_load(text, aliases: false)
rescue StandardError
  nil
end
header_grant = lambda do |name|
  lines = File.read(File.join(release_dir, "#{name}.yml")).lines.map(&:chomp)
  first = lines.index { |line| line.start_with?('#') } || lines.size
  header = lines.drop(first).take_while { |line| line.start_with?('#') }
  chunks = header.map { |line| line.sub(/\A#\s?/, '') }.slice_when { |_before, after| after.strip.empty? }
  chunks.map { |chunk| yaml_or_nil.call(chunk.join("\n").strip) }.compact
        .map { |doc| caller_grant.call(doc, name) }.compact.first
end
releasing_md = File.expand_path(File.join(release_dir, '..', '..', 'docs', 'releasing.md'))
release_doc_examples = File.read(releasing_md).scan(/^```yaml\n(.*?)^```$/m).flatten
                           .map { |block| yaml_or_nil.call(block) }.compact
docs_grant = lambda do |name|
  release_doc_examples.map { |doc| caller_grant.call(doc, name) }.compact.first
end
release.each do |name, doc|
  next if doc.nil?

  granted = header_grant.call(name)
  check(granted.is_a?(Hash) && !granted.empty?, "#{name} documents its caller's permissions in its header example")
  check(docs_grant.call(name) == granted, "#{name}: docs/releasing.md's caller example grants what the header's does")
  next unless granted.is_a?(Hash)

  (doc['jobs'] || {}).each do |id, job|
    asked = job['permissions'] || {}
    unknown = asked.keys - granted.keys
    check(unknown.empty?, "#{name}: job #{id} asks for #{unknown.join(', ')}, which the caller example does not grant")
    asked.each do |scope, level|
      next unless granted.key?(scope)

      check(PERMISSION_RANK.fetch(level.to_s, 0) <= PERMISSION_RANK.fetch(granted[scope].to_s, 0),
            "#{name}: job #{id} asks for #{scope}: #{level}, more than the caller example grants")
    end
  end
end

# `gh` infers the repository from the checkout, so a job that never checks out has none: every
# step there that runs it must be handed GH_REPO. `gh api` with a full path is not enough, since the
# steps also use `gh release` and `gh workflow`, which take the repository from the context.
release.each do |name, doc|
  next if doc.nil?

  (doc['jobs'] || {}).each do |id, job|
    steps = job['steps'] || []
    next if steps.any? { |step| step['uses'].to_s.start_with?('actions/checkout@') }

    steps.each do |step|
      next unless step['run'].to_s =~ /(^|[^\w-])gh\s/
      check((step['env'] || {}).key?('GH_REPO'),
            "#{name}: job #{id} has no checkout, so step #{step['name'] || '?'} runs gh without GH_REPO")
    end
  end
end

released = lambda do |name|
  (trigger(release[name]) || {})['workflow_call'] || {}
end
runs_of = lambda do |name|
  steps_of(release[name]).map { |step| step['run'].to_s }.join("\n")
end

# release-cut: a required version, the CI gate, and the cut through the script over the deploy key.
cut = released.call('release-cut')
check(cut.dig('inputs', 'version', 'required') == true, 'release-cut requires a version')
check(cut.dig('inputs', 'source-ref', 'default') == 'main', 'release-cut releases main by default')
check(cut.dig('inputs', 'ci-workflow', 'default') == 'ci.yml', 'release-cut gates on ci.yml by default')
check(cut.dig('secrets', 'release-deploy-key', 'required') == true, 'release-cut needs the release deploy key')
%w[version release-commit source-commit].each do |name|
  check(cut.dig('outputs', name, 'value').to_s.include?("jobs.cut.outputs.#{name}"),
        "release-cut exposes the #{name} output")
end
check(runs_of.call('release-cut').include?('cut-release.sh'), 'release-cut cuts with cut-release.sh')
check(runs_of.call('release-cut').include?('--push'), 'release-cut cuts and pushes')
check(cut.dig('inputs', 'adopt-existing-release', 'default') == false,
      'release-cut adopts a pre-existing release branch only when asked')
check(runs_of.call('release-cut').include?("args+=(--adopt-existing-release)"),
      'release-cut passes --adopt-existing-release from its input')
check(runs_of.call('release-cut').include?('gh run list'), 'release-cut refuses without a green CI run')
cut_checkout = steps_of(release['release-cut']).find { |s| s['uses'] == 'actions/checkout@v4' }
check(!cut_checkout.nil? && (cut_checkout['with'] || {}).key?('ssh-key'),
      'release-cut checks out with the deploy key')
# The deploy key opens its own repository only, so the SAGE submodule (an ssh URL in an app) is
# fetched over https, with the submodule checkout off on the first pass.
check(cut_checkout.dig('with', 'submodules') == false, 'release-cut checks out without submodules')
check(!(cut_checkout['with'] || {}).key?('ssh-known-hosts'), 'release-cut does not name ssh-known-hosts')
cut_run = runs_of.call('release-cut')
check(cut_run.include?('url."https://github.com/".insteadOf="git@github.com:"') &&
      cut_run.include?('submodule update --init --depth 1 sage'),
      'release-cut fetches the SAGE submodule over https')
check(cut_run.include?("git config user.name 'github-actions[bot]'") &&
      cut_run.include?("git config user.email '41898282+github-actions[bot]@users.noreply.github.com'"),
      'release-cut cuts with the GitHub Actions bot identity')
check(File.read(File.join(release_dir, 'release-cut.yml')).include?('GITHUB_TOKEN') &&
      File.read(File.join(release_dir, 'release-cut.yml')).include?('does not start'),
      'release-cut says why the push is not made with GITHUB_TOKEN')

# release-publish: the three checks, then the release. Pages is the app's own job.
pub = released.call('release-publish')
check(pub.dig('inputs', 'artifact-pattern', 'default') == 'release-*', "release-publish attaches release-* by default")
check(!(pub['inputs'] || {}).key?('pages-workflow'),
      'release-publish has no pages input: the app dispatches Pages from its own job')
publish_run = runs_of.call('release-publish')
check(publish_run.include?("^(0|[1-9][0-9]*)\\.[0-9]\\.[0-9]$"),
      'release-publish requires a strict X.Y.Z tag with no leading zero')
check(publish_run.include?('merge-base --is-ancestor'), 'release-publish checks the tag is on origin/release')
check(publish_run.include?('Source-Commit'), 'release-publish requires the Source-Commit trailer')
check(publish_run.include?('gh release create "$TAG" --verify-tag --generate-notes'),
      'release-publish creates the release with --verify-tag')
check(!publish_run.include?('gh workflow run'), 'release-publish dispatches no workflow')

# nightly-prepare: the date, the default branch's tip, and whether this commit already has a nightly.
prep = released.call('nightly-prepare')
check(prep.dig('inputs', 'force', 'type') == 'boolean' && prep.dig('inputs', 'force', 'default') == false,
      'nightly-prepare takes a boolean force, off by default')
%w[date sha skip].each do |name|
  check(prep.dig('outputs', name, 'value').to_s.include?("jobs.prepare.outputs.#{name}"),
        "nightly-prepare exposes the #{name} output")
end
prep_run = runs_of.call('nightly-prepare')
check(prep_run.include?('date -u +%y%m%d'), 'nightly-prepare dates the build in UTC as YYMMDD')
check(prep_run.include?('commits/nightly'), 'nightly-prepare reads where the nightly tag points')
# A failed publish can leave the tag moved with no release, so the tag alone must not skip.
check(prep_run.include?('releases/tags/nightly'), 'nightly-prepare checks that the nightly release exists')
check(prep_run.include?('[ -n "$release" ] && [ "$nightly" = "$sha" ]'),
      'nightly-prepare skips only on an existing release whose tag points at this commit')

# nightly-publish: the rolling release and tag, replaced rather than created once.
nightly = released.call('nightly-publish')
%w[date sha].each do |name|
  check(nightly.dig('inputs', name, 'required') == true, "nightly-publish requires #{name}")
end
check(nightly.dig('inputs', 'artifact-pattern', 'default') == 'nightly-*',
      'nightly-publish attaches nightly-* by default')
check(!(nightly['inputs'] || {}).key?('pages-workflow'),
      'nightly-publish has no pages input: the app dispatches Pages from its own job')
nightly_run = runs_of.call('nightly-publish')
check(nightly_run.include?('gh release delete nightly'), 'nightly-publish deletes the previous nightly release')
check(nightly_run.include?('git/refs/tags/nightly') && nightly_run.include?('-F force=true'),
      'nightly-publish force-moves the nightly tag')
check(nightly_run.include?('gh release create nightly --prerelease'), 'nightly-publish recreates nightly as a prerelease')
check(!nightly_run.include?('gh workflow run'), 'nightly-publish dispatches no workflow')

# play-promote: nothing is rebuilt; the bundle on one track goes to another.
play = released.call('play-promote')
check(play.dig('inputs', 'from-track', 'default') == 'beta', 'play-promote promotes from beta by default')
check(play.dig('inputs', 'to-track', 'default') == 'production', 'play-promote promotes to production by default')
check(play.dig('inputs', 'release-status', 'default') == 'completed', "play-promote releases as completed by default")
check(play.dig('inputs', 'gradle-task', 'default') == ':apps:android:promoteReleaseArtifact',
      'play-promote runs the gradle-play-publisher promote task')
check(play.dig('secrets', 'play-credentials', 'required') == true, 'play-promote needs the Play credentials')
play_run = runs_of.call('play-promote')
%w[--from-track --promote-track --release-status --user-fraction].each do |flag|
  check(play_run.include?(flag), "play-promote passes #{flag}")
end
play_steps = steps_of(release['play-promote'])
play_checkout = play_steps.index { |s| s['uses'] == 'actions/checkout@v4' }
play_setup = play_steps.index { |s| s['uses'] == './sage/.github/actions/setup' }
check(!play_checkout.nil? && !play_setup.nil? && play_checkout < play_setup,
      'play-promote checks out before it loads the setup action from sage/')
check(play_steps.find { |s| s['uses'] == './sage/.github/actions/setup' }.dig('with', 'checkout') == 'false',
      'play-promote turns the setup action\'s own checkout off')
play_run_step = play_steps.find { |s| s['run'].to_s.include?('gradlew') }
check(play_run_step && (play_run_step['env'] || {})['ANDROID_PUBLISHER_CREDENTIALS'] == '${{ secrets.play-credentials }}',
      'play-promote hands the Play credentials to gradle-play-publisher')
check(play.dig('inputs', 'user-fraction', 'description').to_s.include?('inProgress'),
      'play-promote says a user fraction needs a staged status')
check(play_run.include?('release-status inProgress or halted'),
      'play-promote refuses a user fraction on a completed release')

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

# locate: a package the runner image already has is neither cached nor installed. sdkmanager's
# source.properties under <root>/<id with ; as /> is the marker; the image ships the NDK.
image_sdk="$WORK/image-sdk"
mkdir -p "$image_sdk/ndk/29.0.14206865" "$image_sdk/cmake/3.22.1"
locate_in() { # <NATIVE>
  OUT="$WORK/locate-$RANDOM$RANDOM"
  : > "$OUT"
  GITHUB_OUTPUT="$OUT" NATIVE="$1" ANDROID_SDK_ROOT="$image_sdk" ANDROID_HOME=/ignored RUNNER_OS=Linux \
    bash "$SDK" locate > "$WORK/log" 2>&1
  rc=$?
}
touch "$image_sdk/ndk/29.0.14206865/source.properties"
locate_in 'ndk;29.0.14206865 cmake;3.22.1'
expect 'locate: one package present, one missing' "$rc" 0
expect 'locate: only the missing package is installed' "$(output_of "$OUT" missing)" 'cmake;3.22.1'
expect 'locate: only the missing package is cached' "$(output_of "$OUT" native-paths)" "$image_sdk/cmake/3.22.1"
expect 'locate: the key covers only the missing ids' "$(output_of "$OUT" native-key)" \
  'sage-android-native-Linux-cmake;3.22.1'
if grep -q 'already has: ndk;29.0.14206865' "$WORK/log"; then ok; else bad 'locate: says what the image already has'; fi
touch "$image_sdk/cmake/3.22.1/source.properties"
locate_in 'ndk;29.0.14206865 cmake;3.22.1'
expect 'locate: every package present' "$rc" 0
expect 'locate: nothing missing' "$(output_of "$OUT" missing)" ''
expect 'locate: nothing cached' "$(output_of "$OUT" native-paths)" ''
expect 'locate: no cache key' "$(output_of "$OUT" native-key)" ''

# install: the located sdkmanager under the SDK root receives each id as its own argument.
install_sdk="$WORK/install-sdk"
mkdir -p "$install_sdk/cmdline-tools/latest/bin"
printf '#!/usr/bin/env bash\nprintf "[%%s]" "$@" > "%s/sdkmanager-args"\n' "$WORK" \
  > "$install_sdk/cmdline-tools/latest/bin/sdkmanager"
chmod +x "$install_sdk/cmdline-tools/latest/bin/sdkmanager"
ANDROID_HOME="$install_sdk" NATIVE='ndk;29.0.14206865 cmake;3.22.1' bash "$SDK" install > "$WORK/log" 2>&1
expect 'install: runs sdkmanager with the ids' "$(cat "$WORK/sdkmanager-args" 2>/dev/null)" '[ndk;29.0.14206865][cmake;3.22.1]'

# sdk: the runner's own sdkmanager (never a download), licences once, then every package in one
# call; cmdline-tools/latest wins over other versions, the newest version next; the SDK root and
# both directories are exported for later steps.
sdk_root="$WORK/sdk-root"
sdk_stub() { # <cmdline-tools version>
  mkdir -p "$sdk_root/cmdline-tools/$1/bin"
  printf '#!/usr/bin/env bash\nprintf "%%s\\n" "$*" >> "%s/used-%s"\n' "$WORK" "$1" \
    > "$sdk_root/cmdline-tools/$1/bin/sdkmanager"
  chmod +x "$sdk_root/cmdline-tools/$1/bin/sdkmanager"
  : > "$WORK/used-$1"
}
mkdir -p "$sdk_root/platform-tools"
sdk_stub latest
sdk_stub 9.0
ENVF="$WORK/sdk-env"
PATHF="$WORK/sdk-path"
: > "$ENVF"
: > "$PATHF"
GITHUB_ENV="$ENVF" GITHUB_PATH="$PATHF" ANDROID_HOME="$sdk_root" ANDROID_SDK_ROOT=/ignored \
  PACKAGES='platform-tools platforms;android-37.0 build-tools;37.0.0' bash "$SDK" sdk > "$WORK/log" 2>&1
expect 'sdk: succeeds' "$?" 0
expect 'sdk: accepts licenses once' "$(grep -cx -- '--licenses' "$WORK/used-latest")" 1
expect 'sdk: installs every package in one call' "$(grep -vx -- '--licenses' "$WORK/used-latest")" \
  'platform-tools platforms;android-37.0 build-tools;37.0.0'
if [ -s "$WORK/used-9.0" ]; then bad 'sdk: an older cmdline-tools was used despite latest'; else ok; fi
expect 'sdk: exports ANDROID_HOME' "$(output_of "$ENVF" ANDROID_HOME)" "$sdk_root"
expect 'sdk: exports ANDROID_SDK_ROOT' "$(output_of "$ENVF" ANDROID_SDK_ROOT)" "$sdk_root"
expect 'sdk: adds the cmdline-tools and platform-tools directories to PATH' "$(cat "$PATHF")" \
  "$sdk_root/cmdline-tools/latest/bin
$sdk_root/platform-tools"

# Without latest, the newest version (20.0 over 9.0) is used.
rm -rf "$sdk_root/cmdline-tools/latest"
sdk_stub 20.0
: > "$PATHF"
GITHUB_ENV="$ENVF" GITHUB_PATH="$PATHF" ANDROID_HOME="$sdk_root" PACKAGES='platform-tools' \
  bash "$SDK" sdk > "$WORK/log" 2>&1
expect 'sdk: no latest still succeeds' "$?" 0
expect 'sdk: falls back to the newest cmdline-tools' "$(grep -vx -- '--licenses' "$WORK/used-20.0")" 'platform-tools'
if [ -s "$WORK/used-9.0" ]; then bad 'sdk: an older cmdline-tools beat the newest'; else ok; fi

# No sdkmanager under the root: a clear error that changes nothing.
: > "$ENVF"
: > "$PATHF"
GITHUB_ENV="$ENVF" GITHUB_PATH="$PATHF" ANDROID_HOME="$WORK/sdk-empty" ANDROID_SDK_ROOT= \
  PACKAGES='platform-tools' bash "$SDK" sdk > "$WORK/log" 2>&1
expect 'sdk: fails with no sdkmanager' "$?" 1
if grep -q "::error::no sdkmanager under the SDK root" "$WORK/log"; then ok; else bad 'sdk: the error names the SDK root'; fi
if [ -s "$ENVF" ] || [ -s "$PATHF" ]; then bad 'sdk: a failed run exported environment'; else ok; fi
(unset ANDROID_HOME ANDROID_SDK_ROOT; GITHUB_ENV="$ENVF" GITHUB_PATH="$PATHF" PACKAGES='platform-tools' \
  bash "$SDK" sdk) > "$WORK/log" 2>&1
expect 'sdk: fails with no SDK root' "$?" 1
if grep -q "::error::neither ANDROID_HOME nor ANDROID_SDK_ROOT" "$WORK/log"; then ok; else bad 'sdk: no root, a clear error'; fi

# A package id that is not id_ok never reaches sdkmanager.
: > "$WORK/used-20.0"
GITHUB_ENV="$ENVF" GITHUB_PATH="$PATHF" ANDROID_HOME="$sdk_root" PACKAGES='platform-tools x;' \
  bash "$SDK" sdk > "$WORK/log" 2>&1
expect 'sdk: rejects a bad package id' "$?" 1
if [ -s "$WORK/used-20.0" ]; then bad 'sdk: a bad id reached sdkmanager'; else ok; fi

# ---- Windows runners ---------------------------------------------------------------------------
# There ANDROID_HOME is a Windows path (`C:\Android\android-sdk`) and the command-line tools are
# `sdkmanager.bat`: Git Bash runs a .bat given by path, but never resolves a bare `sdkmanager` to it.
# Most roots below are POSIX (this runs on Linux and macOS), so those cases prove the .bat search and
# the located-path run; the last one puts a cygpath stub on PATH for the Windows root.
win_sdk_root="$WORK/win-sdk"
mkdir -p "$win_sdk_root/platform-tools"
bat_stub() { # <cmdline-tools version>
  mkdir -p "$win_sdk_root/cmdline-tools/$1/bin"
  printf '#!/usr/bin/env bash\nprintf "%%s\\n" "$*" >> "%s/used-bat-%s"\n' "$WORK" "$1" \
    > "$win_sdk_root/cmdline-tools/$1/bin/sdkmanager.bat"
  chmod +x "$win_sdk_root/cmdline-tools/$1/bin/sdkmanager.bat"
  : > "$WORK/used-bat-$1"
}
bat_stub latest
: > "$ENVF"
: > "$PATHF"
GITHUB_ENV="$ENVF" GITHUB_PATH="$PATHF" ANDROID_HOME="$win_sdk_root" ANDROID_SDK_ROOT= \
  PACKAGES='platform-tools build-tools;37.0.0' bash "$SDK" sdk > "$WORK/log" 2>&1
expect 'sdk .bat: succeeds' "$?" 0
expect 'sdk .bat: accepts licenses once' "$(grep -cx -- '--licenses' "$WORK/used-bat-latest")" 1
expect 'sdk .bat: installs every package in one call' "$(grep -vx -- '--licenses' "$WORK/used-bat-latest")" \
  'platform-tools build-tools;37.0.0'

# install: nothing on PATH, so the located .bat is the only way in.
: > "$WORK/used-bat-latest"
NATIVE='cmake;3.22.1' ANDROID_HOME="$win_sdk_root" bash "$SDK" install > "$WORK/log" 2>&1
expect 'install .bat: succeeds' "$?" 0
expect 'install .bat: runs the located sdkmanager.bat' "$(cat "$WORK/used-bat-latest")" 'cmake;3.22.1'

# Only a versioned cmdline-tools: the same newest-first search finds the .bat.
rm -rf "$win_sdk_root/cmdline-tools/latest"
bat_stub 13.0
bat_stub 12.0
: > "$PATHF"
GITHUB_ENV="$ENVF" GITHUB_PATH="$PATHF" ANDROID_HOME="$win_sdk_root" ANDROID_SDK_ROOT= \
  PACKAGES='platform-tools' bash "$SDK" sdk > "$WORK/log" 2>&1
expect 'sdk .bat: no latest still succeeds' "$?" 0
expect 'sdk .bat: found by the versioned search' "$(grep -vx -- '--licenses' "$WORK/used-bat-13.0")" \
  'platform-tools'
if [ -s "$WORK/used-bat-12.0" ]; then bad 'sdk .bat: an older version beat the newest'; else ok; fi

# Neither tool under the root: the message names both, and nothing is exported.
: > "$ENVF"
: > "$PATHF"
GITHUB_ENV="$ENVF" GITHUB_PATH="$PATHF" ANDROID_HOME="$WORK/sdk-empty" ANDROID_SDK_ROOT= \
  PACKAGES='platform-tools' bash "$SDK" sdk > "$WORK/log" 2>&1
expect 'sdk: fails with neither sdkmanager nor sdkmanager.bat' "$?" 1
if grep -q '::error::no sdkmanager under the SDK root' "$WORK/log" && grep -q 'sdkmanager\.bat' "$WORK/log"; then
  ok
else
  bad 'sdk: the error mentions sdkmanager.bat'
fi
if [ -s "$ENVF" ] || [ -s "$PATHF" ]; then bad 'sdk: a failed run exported environment'; else ok; fi

# Both tools in one directory: `sdkmanager` wins, as it did before .bat support.
rm -rf "$win_sdk_root/cmdline-tools"
bat_stub latest
printf '#!/usr/bin/env bash\nprintf "%%s\\n" "$*" >> "%s/used-plain"\n' "$WORK" \
  > "$win_sdk_root/cmdline-tools/latest/bin/sdkmanager"
chmod +x "$win_sdk_root/cmdline-tools/latest/bin/sdkmanager"
: > "$WORK/used-plain"
: > "$PATHF"
GITHUB_ENV="$ENVF" GITHUB_PATH="$PATHF" ANDROID_HOME="$win_sdk_root" ANDROID_SDK_ROOT= \
  PACKAGES='platform-tools' bash "$SDK" sdk > "$WORK/log" 2>&1
expect 'sdk: sdkmanager wins over sdkmanager.bat' "$(grep -vx -- '--licenses' "$WORK/used-plain")" \
  'platform-tools'
if [ -s "$WORK/used-bat-latest" ]; then bad 'sdk: the .bat ran despite sdkmanager'; else ok; fi

# A Windows-style root: `cygpath -u` converts it for every file test, `find` and the sdkmanager
# path; $GITHUB_PATH gets the Windows form back, because the runner reads that file as Windows paths
# and the later Windows processes (Gradle, java) look the entries up on PATH. Later bash steps are
# unaffected: MSYS turns PATH into POSIX form when the shell starts.
win_dir_sdk="$WORK/win-dir-sdk"
mkdir -p "$win_dir_sdk/cmdline-tools/latest/bin" "$win_dir_sdk/platform-tools"
printf '#!/usr/bin/env bash\nprintf "%%s\\n" "$*" >> "%s/used-cygwin"\n' "$WORK" \
  > "$win_dir_sdk/cmdline-tools/latest/bin/sdkmanager.bat"
chmod +x "$win_dir_sdk/cmdline-tools/latest/bin/sdkmanager.bat"
: > "$WORK/used-cygwin"
mkdir -p "$WORK/cygpath-bin"
cat > "$WORK/cygpath-bin/cygpath" <<'CYGPATH_EOF'
#!/usr/bin/env bash
# The harness's cygpath: the fake Windows SDK root maps to $WIN_SDK, and paths under $WIN_SDK map
# back. It refuses any other -u argument, so the script must convert the root it was given.
case "$1" in
  -u)
    [ "$2" = 'C:\Android\android-sdk' ] || { echo "unexpected cygpath -u $2" >&2; exit 1; }
    printf '%s\n' "$WIN_SDK"
    ;;
  -w)
    printf '%s\n' "C:\\Android\\android-sdk${2#$WIN_SDK}" | sed 's|/|\\|g'
    ;;
esac
CYGPATH_EOF
chmod +x "$WORK/cygpath-bin/cygpath"
: > "$ENVF"
: > "$PATHF"
PATH="$WORK/cygpath-bin:$PATH" WIN_SDK="$win_dir_sdk" GITHUB_ENV="$ENVF" GITHUB_PATH="$PATHF" \
  ANDROID_HOME='C:\Android\android-sdk' ANDROID_SDK_ROOT= PACKAGES='platform-tools' \
  bash "$SDK" sdk > "$WORK/log" 2>&1
expect 'windows root: succeeds' "$?" 0
expect 'windows root: the .bat under the converted root ran' "$(grep -vx -- '--licenses' "$WORK/used-cygwin")" \
  'platform-tools'
expect 'windows root: keeps ANDROID_HOME in the form Gradle needs' "$(output_of "$ENVF" ANDROID_HOME)" \
  'C:\Android\android-sdk'
expect 'windows root: $GITHUB_PATH gets Windows paths' "$(cat "$PATHF")" \
  'C:\Android\android-sdk\cmdline-tools\latest\bin
C:\Android\android-sdk\platform-tools'

# ---- cache-url, through the action's own export script ----------------------------------------
EXPORT="$WORK/export.sh"
ruby -ryaml -e '
  doc = YAML.safe_load(File.read(ARGV[0]), aliases: false)
  step = doc["runs"]["steps"].find { |s| s["name"] == "Export the build environment" }
  File.write(ARGV[1], step["run"])
' "$ROOT/.github/actions/setup/action.yml" "$EXPORT"

# Runs the export with cache-url $1 and cache-read-only $2 (default empty); the GITHUB_ENV file in
# $ENVF, stdout in $WORK/log, status in $rc.
export_with() {
  ENVF="$WORK/env-$RANDOM$RANDOM"
  : > "$ENVF"
  GITHUB_ENV="$ENVF" CACHE_URL="$1" CACHE_READ_ONLY="${2:-}" CACHE_USER='' CACHE_PASSWORD='' \
    CACHE_USER_VAR=GRADLE_CACHE_USER CACHE_PASSWORD_VAR=GRADLE_CACHE_PASSWORD EXTRA_ENV='' \
    bash "$EXPORT" > "$WORK/log" 2>&1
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

# cache-read-only: '', 'true' and 'false' pass; anything else fails before the environment is written.
export_with 'https://cache.example/cache/' 'true'
expect 'cache-read-only true: accepted' "$rc" 0
export_with 'https://cache.example/cache/' 'false'
expect 'cache-read-only false: accepted' "$rc" 0
export_with 'https://cache.example/cache/'
expect 'cache-read-only empty: accepted' "$rc" 0
for bad_read_only in 'yes' 'TRUE' '1' ' true' 'true false'; do
  export_with 'https://cache.example/cache/' "$bad_read_only"
  expect "cache-read-only '$bad_read_only' is rejected" "$rc" 1
  if grep -q '::error::cache-read-only must be' "$WORK/log"; then ok; else bad "cache-read-only '$bad_read_only': a clear error"; fi
  if [ -s "$ENVF" ]; then bad "cache-read-only '$bad_read_only' wrote the environment"; else ok; fi
done

# ---- play-promote's staged-rollout guard, through its own script -------------------------------
# Play accepts a user fraction only on an inProgress or halted release. A completed release with a
# fraction must fail here, before Gradle runs, rather than at the API with a vaguer message.
PLAY="$WORK/play-promote.sh"
ruby -ryaml -e '
  doc = YAML.safe_load(File.read(ARGV[0]), aliases: false)
  step = doc["jobs"].values.flat_map { |j| j["steps"] }.find { |s| s["run"].to_s.include?("gradlew") }
  File.write(ARGV[1], step["run"])
' "$ROOT/.github/workflows/play-promote.yml" "$PLAY"

play_dir="$WORK/play"
mkdir -p "$play_dir"
printf '#!/bin/sh\nprintf "%%s\\n" "$@" > "%s/play-args"\n' "$WORK" > "$play_dir/gradlew"
chmod +x "$play_dir/gradlew"
# Runs the step with a release status and a user fraction; the stub gradlew records its arguments.
play_promote() {
  : > "$WORK/play-args"
  (
    cd "$play_dir" || exit 1
    ANDROID_PUBLISHER_CREDENTIALS='{"type":"service_account"}' GRADLE_TASK=':apps:android:promoteReleaseArtifact' \
      FROM_TRACK=beta TO_TRACK=production RELEASE_STATUS="$1" USER_FRACTION="$2" bash "$PLAY"
  ) > "$WORK/log" 2>&1
  rc=$?
}
play_promote completed ''
expect 'play: a full release passes' "$rc" 0
play_promote completed '0.1'
expect 'play: a fraction on a completed release is refused' "$rc" 1
if grep -q '::error::user-fraction needs release-status inProgress or halted' "$WORK/log"; then ok; else bad 'play: the fraction error names the statuses'; fi
if [ -s "$WORK/play-args" ]; then bad 'play: a refused fraction still ran Gradle'; else ok; fi
play_promote inProgress '0.1'
expect 'play: a fraction on an inProgress release passes' "$rc" 0
expect 'play: the fraction reaches Gradle' "$(grep -x -- '0.1' "$WORK/play-args")" '0.1'
play_promote halted '0.5'
expect 'play: a fraction on a halted release passes' "$rc" 0
play_promote inProgress '1.5'
expect 'play: a fraction above 1 is refused' "$rc" 1

# ---- nightly-prepare's decision, through its own script ----------------------------------------
# A missing release or ref is not an error for the step, but `gh api` does not agree: it exits 1 and
# prints the 404 body to stdout, so a reader that keeps that output sees a release that is not
# there. A stub `gh` over a state directory answers the two reads that matter and fails like the
# real one on a missing one; the case that matters is a missing release with the tag at the tip,
# which must still build.
mkdir -p "$WORK/gh-api-bin"
cat > "$WORK/gh-api-bin/gh" <<'GH'
#!/usr/bin/env bash
set -uo pipefail
state="$GH_STATE"
[ "${1:-}" = 'api' ] || { echo "unexpected gh $*" >&2; exit 1; }
path="$2"
case "$path" in
  "repos/$GH_REPO") cat "$state/branch" ;;
  "repos/$GH_REPO/commits/nightly")
    if [ -f "$state/nightly" ]; then cat "$state/nightly"
    else echo '{"message":"Not Found","documentation_url":"https://docs.github.com/rest","status":"404"}'; exit 1; fi
    ;;
  "repos/$GH_REPO/commits/"*) cat "$state/sha" ;;
  "repos/$GH_REPO/releases/tags/nightly")
    if [ -f "$state/release" ]; then cat "$state/release"
    else echo '{"message":"Not Found","documentation_url":"https://docs.github.com/rest","status":"404"}'; exit 1; fi
    ;;
  *) echo "unexpected gh api $path" >&2; exit 1 ;;
esac
GH
chmod +x "$WORK/gh-api-bin/gh"

PREP="$WORK/nightly-prepare.sh"
ruby -ryaml -e '
  doc = YAML.safe_load(File.read(ARGV[0]), aliases: false)
  step = doc["jobs"].values.flat_map { |j| j["steps"] }.find { |s| s["run"].to_s.include?("releases/tags/nightly") }
  File.write(ARGV[1], step["run"])
' "$ROOT/.github/workflows/nightly-prepare.yml" "$PREP"

TIP='1111111111111111111111111111111111111111'
OTHER='2222222222222222222222222222222222222222'
# The stub's state: a default branch, the tip, and a nightly release (tag_name) and tag (sha).
prep_state() { # <release tag or ''> <nightly ref sha or ''>
  STATE="$WORK/prep-$RANDOM$RANDOM"
  mkdir -p "$STATE"
  printf 'main\n' > "$STATE/branch"
  printf '%s\n' "$TIP" > "$STATE/sha"
  if [ -n "$1" ]; then printf '%s\n' "$1" > "$STATE/release"; fi
  if [ -n "$2" ]; then printf '%s\n' "$2" > "$STATE/nightly"; fi
}
# nightly-prepare writes single-line outputs as plain `name=value`, not `name<<delim` blocks.
plain_of() { grep -m1 "^$2=" "$1" 2>/dev/null | cut -d= -f2-; }
# Runs the step with force $1; its outputs land in $OUT, stdout in $WORK/log, status in $rc.
prep_run() {
  OUT="$STATE/out"
  : > "$OUT"
  PATH="$WORK/gh-api-bin:$PATH" GH_STATE="$STATE" GH_REPO='owner/repo' FORCE="${1:-false}" \
    GITHUB_OUTPUT="$OUT" bash "$PREP" > "$WORK/log" 2>&1
  rc=$?
}

prep_state nightly "$TIP"
prep_run false
expect 'prepare: release and tag at the tip succeeds' "$rc" 0
expect 'prepare: release and tag at the tip skips' "$(plain_of "$OUT" skip)" 'true'
expect 'prepare: reports the tip' "$(plain_of "$OUT" sha)" "$TIP"
expect 'prepare: dates the build in UTC' "$(plain_of "$OUT" date)" "$(date -u +%y%m%d)"

# The regression: gh exits 1 and prints {"message":"Not Found",…} to stdout for the missing
# release. Reading that as a tag makes the release look present and skips a build that never ran.
prep_state '' "$TIP"
prep_run false
expect 'prepare: a missing release succeeds' "$rc" 0
expect 'prepare: a missing release does not skip a build at the tip' "$(plain_of "$OUT" skip)" 'false'

prep_state nightly ''
prep_run false
expect 'prepare: a missing tag does not skip' "$(plain_of "$OUT" skip)" 'false'

prep_state nightly "$OTHER"
prep_run false
expect 'prepare: a tag on another commit does not skip' "$(plain_of "$OUT" skip)" 'false'

prep_state nightly "$TIP"
prep_run true
expect 'prepare: force builds anyway' "$(plain_of "$OUT" skip)" 'false'

# ---- the web workflow's input checks, through its own scripts ----------------------------------
# Writes the `run` of web.yml's step named $1 to file $2.
web_step() {
  ruby -ryaml -e '
    doc = YAML.safe_load(File.read(ARGV[0]), aliases: false)
    step = doc["jobs"].values.flat_map { |j| j["steps"] }.find { |s| s["name"] == ARGV[1] }
    File.write(ARGV[2], step ? step["run"] : "exit 99")
  ' "$ROOT/.github/workflows/web.yml" "$1" "$2"
}
WEB_CHECK="$WORK/web-check.sh"
web_step 'Check the web inputs' "$WEB_CHECK"

# Runs the input check with the image inputs of a valid call, overridden by the NAME=value arguments.
web_check() {
  (
    export TOOL_CACHE_PATH='' TOOL_CACHE_KEY_FILES='' IMAGE_DOCKERFILE=Dockerfile IMAGE_TARGET=smoke \
      IMAGE_DIST_PATH=apps/server/build/install/app-server IMAGE_CONTEXT=. IMAGE_NAME=sage-web:ci \
      IMAGE_PLATFORM=linux/amd64 IMAGE_BUILD_ARGS=''
    for assignment in "$@"; do export "${assignment?}"; done
    bash "$WEB_CHECK"
  ) > "$WORK/log" 2>&1
  rc=$?
}
web_check
expect 'web: a valid image call passes' "$rc" 0
web_check IMAGE_DOCKERFILE='' IMAGE_DIST_PATH='' IMAGE_PLATFORM='nonsense'
expect 'web: no image, the image inputs are not checked' "$rc" 0
web_check IMAGE_BUILD_ARGS=$'APP_VERSION=1.2.3\n\nAPP_COMMIT=abc=def'
expect 'web: NAME=value build args pass' "$rc" 0
web_check IMAGE_PLATFORM=linux/arm64/v8
expect 'web: a platform with a variant passes' "$rc" 0
web_check IMAGE_DIST_PATH=''
expect 'web: an image needs image-dist-path' "$rc" 1
if grep -q '::error::image-dockerfile needs image-dist-path' "$WORK/log"; then ok; else bad 'web: missing dist path, a clear error'; fi
web_check TOOL_CACHE_PATH='~/sdk'
expect 'web: tool-cache-path needs key files' "$rc" 1
web_check TOOL_CACHE_PATH='~/sdk' TOOL_CACHE_KEY_FILES='tools/sdk-version'
expect 'web: tool cache with key files passes' "$rc" 0
for bad_dist in /abs/dist ../outside 'apps/../../x' $'apps/server\nother=/etc'; do
  web_check IMAGE_DIST_PATH="$bad_dist"
  expect "web: image-dist-path '$bad_dist' is rejected" "$rc" 1
done
for bad_platform in 'linux/amd64,linux/arm64' 'linux' $'linux/amd64\nlinux/arm64' 'linux/amd64 '; do
  web_check IMAGE_PLATFORM="$bad_platform"
  expect "web: image-platform '$bad_platform' is rejected" "$rc" 1
done
for bad_name in 'Sage:ci' $'sage:ci\nother:tag' 'sage web' ':ci'; do
  web_check IMAGE_NAME="$bad_name"
  expect "web: image-name '$bad_name' is rejected" "$rc" 1
done
web_check IMAGE_TARGET='smoke;rm'
expect 'web: a bad target is rejected' "$rc" 1
web_check IMAGE_DOCKERFILE=/etc/Dockerfile
expect 'web: an absolute Dockerfile is rejected' "$rc" 1
for bad_arg in 'NOEQUALS' '1BAD=x' 'A B=x'; do
  web_check IMAGE_BUILD_ARGS="$bad_arg"
  expect "web: build arg '$bad_arg' is rejected" "$rc" 1
done

# The Node and Yarn pins: the input, or the first line of the named file, trimmed and validated.
WEB_PINS="$WORK/web-pins.sh"
web_step 'Read the Node and Yarn pins' "$WEB_PINS"
pins_repo="$(new_repo pins)"
printf '22.14.0\r\n' > "$pins_repo/node-version"
printf '  1.22.19  \n# comment\n' > "$pins_repo/yarn-version"
printf 'latest\n' > "$pins_repo/bad-version"
# Runs the pins script in the pins repository; $1..$4 are node-version, -file, yarn-version, -file.
web_pins() {
  OUT="$WORK/out-$RANDOM$RANDOM"
  : > "$OUT"
  (cd "$pins_repo" && GITHUB_OUTPUT="$OUT" NODE_VERSION="$1" NODE_VERSION_FILE="$2" YARN_VERSION="$3" \
    YARN_VERSION_FILE="$4" bash "$WEB_PINS") > "$WORK/log" 2>&1
  rc=$?
}
web_pins 22 '' 1.22.22 ''
expect 'web pins: inputs pass' "$rc" 0
expect 'web pins: node from the input' "$(grep '^node=' "$OUT")" 'node=22'
expect 'web pins: yarn from the input' "$(grep '^yarn=' "$OUT")" 'yarn=1.22.22'
web_pins 22 node-version 1.22.22 yarn-version
expect 'web pins: files pass' "$rc" 0
expect 'web pins: node from the file, CR dropped' "$(grep '^node=' "$OUT")" 'node=22.14.0'
expect 'web pins: yarn from the file, trimmed' "$(grep '^yarn=' "$OUT")" 'yarn=1.22.19'
web_pins 22 missing-file 1.22.22 ''
expect 'web pins: a missing file fails' "$rc" 1
web_pins 22 bad-version 1.22.22 ''
expect 'web pins: a non-version node pin fails' "$rc" 1
web_pins 22 '' '1.22.22; touch pwned' ''
expect 'web pins: a non-version yarn pin fails' "$rc" 1
if [ -s "$OUT" ]; then bad 'web pins: a bad pin wrote outputs'; else ok; fi

# ---- the pull-request cache cleanup, through its own script ------------------------------------
CLEANUP="$WORK/pr-cache-cleanup.sh"
ruby -ryaml -e '
  doc = YAML.safe_load(File.read(ARGV[0]), aliases: false)
  step = doc["jobs"].values.flat_map { |j| j["steps"] }.find { |s| s["run"] }
  File.write(ARGV[1], step["run"])
' "$ROOT/.github/workflows/pr-cache-cleanup.yml" "$CLEANUP"

# A stub gh over a state directory: `cache list` prints the first 100 ids of $state/caches and
# insists on the ref it was given; `cache delete` drops one id, unless $state/read-only says the
# token cannot (a fork's pull request).
mkdir -p "$WORK/gh-bin"
cat > "$WORK/gh-bin/gh" <<'GH'
#!/usr/bin/env bash
set -euo pipefail
state="$GH_STATE"
case "${1:-} ${2:-}" in
  'cache list')
    [ "${4:-}" = "$GH_REF" ] || { echo "wrong ref: ${4:-}" >&2; exit 1; }
    head -n 100 "$state/caches" 2>/dev/null || true
    ;;
  'cache delete')
    [ -e "$state/read-only" ] && { echo "HTTP 403" >&2; exit 1; }
    grep -vx "${3:-}" "$state/caches" > "$state/caches.next" || true
    mv "$state/caches.next" "$state/caches"
    printf '%s\n' "${3:-}" >> "$state/deleted"
    ;;
  *)
    echo "unexpected gh $*" >&2
    exit 1
    ;;
esac
GH
chmod +x "$WORK/gh-bin/gh"

cleanup_state() {
  STATE="$WORK/pr-$RANDOM$RANDOM"
  mkdir -p "$STATE"
  : > "$STATE/deleted"
}
cleanup_run() { # <pull-request number>
  PATH="$WORK/gh-bin:$PATH" GH_STATE="$STATE" GH_REF="refs/pull/$1/merge" PR_NUMBER="$1" \
    bash "$CLEANUP" > "$WORK/log" 2>&1
  rc=$?
}

# More than gh's 100-entry page: every entry goes, and the ref is the pull request's merge ref.
cleanup_state
seq 1 250 > "$STATE/caches"
cleanup_run 7
expect 'pr caches: succeeds' "$rc" 0
expect 'pr caches: every entry deleted across pages' "$(wc -l < "$STATE/deleted" | tr -d ' ')" 250
expect 'pr caches: none left under the ref' "$(wc -l < "$STATE/caches" | tr -d ' ')" 0
if grep -q 'Deleted 250 caches under refs/pull/7/merge' "$WORK/log"; then ok; else bad 'pr caches: says what it deleted'; fi

# A fork's read-only token: warnings, not a failure, and no endless retry.
cleanup_state
seq 1 3 > "$STATE/caches"
touch "$STATE/read-only"
cleanup_run 7
expect 'pr caches: a read-only token still succeeds' "$rc" 0
if grep -q '::warning::could not delete cache' "$WORK/log"; then ok; else bad 'pr caches: a failed delete warns'; fi
expect 'pr caches: a failed delete ends the loop' "$(wc -l < "$STATE/caches" | tr -d ' ')" 3

# The number is validated before it becomes a ref.
cleanup_state
cleanup_run '7;touch pwned'
expect 'pr caches: a number that is not digits is rejected' "$rc" 1
if grep -q '::error::no pull-request number' "$WORK/log"; then ok; else bad 'pr caches: a clear error'; fi

echo "ci-actions-test (shell): $passed passed, $failed failed"
[ "$structure_status" -eq 0 ] && [ "$failed" -eq 0 ]
