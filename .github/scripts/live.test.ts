import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import {
  existsSync,
  mkdirSync,
  mkdtempSync,
  readdirSync,
  readFileSync,
  rmSync,
  writeFileSync,
} from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test, type TestContext } from 'node:test';

const KEY = 'permit_key_FAKE_environment';
const IMAGE = `permitio/pdp-v2:0.9.17@sha256:${'a'.repeat(64)}`;

function temp(context: TestContext): string {
  const folder = mkdtempSync(join(tmpdir(), 'live-'));
  context.after(() => rmSync(folder, { recursive: true }));
  return folder;
}

// Records each call. FAIL is a docker command that fails, STATE is the state of the container.
const DOCKER = `echo "$*" >>"$FOLDER/calls"
if [[ $1 == "\${FAIL:-}" ]]; then echo "::error::\${MESSAGE:-refused}"; exit 1; fi
case "$1" in
  run) printf '%s %s' "$PDP_API_KEY" "$PDP_CONTROL_PLANE" >"$FOLDER/container" ;;
  container) echo "\${STATE:-running}" ;;
  logs)
    printf '"GET /healthy HTTP/1.1"\\n::error::from the PDP\\n'
    for ((i = 0; i < \${REFUSALS:-0}; i++)); do
      echo 'CRITICAL | An invalid API key was specified. Please verify it.'
    done
    for reason in \${REASONS:-}; do echo "[$RANDOM] Health check failed: $reason"; done ;;
esac`;

function pdp(context: TestContext) {
  const folder = temp(context);
  const stub = (name: string, body: string) =>
    writeFileSync(join(folder, name), `#!/usr/bin/env bash\nset -euo pipefail\n${body}\n`, {
      mode: 0o700,
    });
  stub('docker', DOCKER);
  stub('curl', 'printf "${HEALTH:-200}"');
  stub('sleep', '/bin/sleep 0.1');
  return (command: string, env: Record<string, string> = {}) => {
    const result = spawnSync('bash', ['.github/scripts/pdp.sh', command], {
      encoding: 'utf8',
      env: {
        PATH: `${folder}:${process.env['PATH']}`,
        FOLDER: folder,
        PDP_IMAGE: IMAGE,
        PERMIT_LIVE_API_URL: 'https://api.example.com',
        PERMIT_LIVE_ENV_API_KEY: KEY,
        PDP_HEALTH_TIMEOUT: '1',
        ...env,
      },
    });
    const calls = join(folder, 'calls');
    const container = join(folder, 'container');
    return {
      status: result.status,
      log: result.stdout + result.stderr,
      calls: existsSync(calls) ? readFileSync(calls, 'utf8') : '',
      container: existsSync(container) ? readFileSync(container, 'utf8') : '',
    };
  };
}

test('the PDP gets the key of the environment by name and listens locally', (context) => {
  const { status, log, calls, container } = pdp(context)('up');
  assert.equal(status, 0, log);
  assert.equal(container, `${KEY} https://api.example.com`);
  assert.match(calls, /--publish 127\.0\.0\.1:7766:7000/u);
  assert.ok(calls.includes(IMAGE));
  assert.ok(!`${calls}${log}`.includes(KEY));
});

test('a PDP that stops, stays unhealthy or cannot start fails the step', (context) => {
  const run = pdp(context);
  assert.match(run('up', { STATE: 'exited' }).log, /::error title=PDP::.*exited/u);
  assert.match(run('up', { HEALTH: '503' }).log, /not healthy after 1 seconds/u);
  for (const env of [
    { STATE: 'exited' },
    { HEALTH: '503' },
    { FAIL: 'pull' },
    { FAIL: 'run' },
    { PDP_IMAGE: 'permitio/pdp-v2' },
    { PDP_IMAGE: '--privileged' },
    { PERMIT_LIVE_ENV_API_KEY: '' },
  ]) {
    assert.equal(run('up', env as Record<string, string>).status, 2, JSON.stringify(env));
  }
});

test('a refused API key fails the step before the time is up', (context) => {
  const run = pdp(context);
  const unhealthy = { HEALTH: '503', PDP_HEALTH_TIMEOUT: '30' };
  const refused = run('up', { ...unhealthy, REFUSALS: '10' });
  assert.equal(refused.status, 2);
  assert.match(refused.log, /::error title=PDP::Permit refused the API key/u);
  assert.doesNotMatch(refused.log, /not healthy after/u);
  // The PDP tries again by itself, so a few refusals can still end well.
  assert.equal(run('up', { REFUSALS: '3' }).status, 0);
  assert.match(run('up', { HEALTH: '503', REFUSALS: '3' }).log, /not healthy after 1 seconds/u);
});

test('the log of the PDP has a failed health check once for each reason', (context) => {
  const { log } = pdp(context)('logs', { REASONS: 'opa opa opa horizon horizon' });
  assert.deepEqual(log.match(/(?<=Health check failed: )\w+/gu), ['opa', 'horizon']);
});

test('the log of the PDP runs no workflow command and leaves out health checks', (context) => {
  const { status, log } = pdp(context)('logs');
  assert.equal(status, 0);
  assert.match(log, /^::stop-commands::(\w+)\n::error::from the PDP\n::\1::\n$/u);
});

test('removing a PDP that never started succeeds', (context) => {
  const run = pdp(context);
  assert.equal(run('down').status, 0);
  assert.equal(run('down', { FAIL: 'rm', MESSAGE: 'No such container' }).status, 0);
  assert.equal(run('down', { FAIL: 'rm' }).status, 2);
  assert.equal(run('restart').status, 2);
});

test('live tests that ran nothing or skipped a scenario fail', (context) => {
  const folder = temp(context);
  const sources = join(folder, 'src/test/java/io/permit/client/live');
  const reports = join(folder, 'build/test-results/liveTest');
  mkdirSync(sources, { recursive: true });
  mkdirSync(reports, { recursive: true });
  const check = (leg: string) =>
    spawnSync('bash', [join(import.meta.dirname, 'check-live-tests.sh'), leg], { cwd: folder })
      .status;
  const report = (name: string, total: number, skipped: number, failures = 0) =>
    writeFileSync(
      join(reports, `TEST-io.permit.client.live.${name}.xml`),
      `<testsuite tests="${total}" skipped="${skipped}" failures="${failures}" errors="0"/>`,
    );
  assert.equal(check('pinned'), 1);
  writeFileSync(join(sources, 'RoleScenarios.java'), '');
  assert.equal(check('pinned'), 1);
  report('RoleScenarios', 0, 0);
  assert.equal(check('pinned'), 1);
  report('RoleScenarios', 2, 1);
  assert.equal(check('pinned'), 1);
  report('RoleScenarios', 2, 0, 1);
  assert.equal(check('pinned'), 1);
  report('RoleScenarios', 2, 0);
  assert.equal(check('pinned'), 0);
  writeFileSync(join(sources, 'FactsContainerPdpScenarios.java'), '');
  assert.equal(check('pinned'), 1);
  assert.equal(check('cloud'), 0);
  assert.equal(readdirSync(reports).length, 1);
});
