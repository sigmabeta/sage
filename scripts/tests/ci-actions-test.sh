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
# steps agree with the composite's. Needs bash 3.2+ (macOS) or newer (Linux) and ruby.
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
%w[checkout ref submodules fetch-depth lfs java-version java-distribution android-packages gradle
   cache-user cache-password cache-user-var cache-password-var env maven-mirror].each do |name|
  check(action_inputs.key?(name), "setup action has input #{name}")
end
check(action_inputs.dig('submodules', 'default') == 'false', 'submodules default to off')
check(action_inputs.dig('fetch-depth', 'default') == '1', 'fetch-depth defaults to the checkout default')
check(action_inputs.dig('checkout', 'default') == 'true', 'the action checks out unless told not to')
check(action_inputs.dig('android-packages', 'default') == '', 'the Android SDK is opt-in')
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
%w[submodules fetch-depth lfs java-version java-distribution android-packages tasks gradle-args
   pre-script post-script env cache-user-var cache-password-var report-name report-path
   if-no-files-found].each do |name|
  check(workflow_inputs.key?(name), "static-analysis has input #{name}")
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
end

puts "ci-actions-test: #{$passed} passed, #{$failed} failed"
exit($failed.zero? ? 0 : 1)
RUBY
