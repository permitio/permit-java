import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { mkdtempSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test, type TestContext } from 'node:test';
import { parse } from 'yaml';

const ACTION = 'permitio/actions/slack-notify@';
const FOLDER = '.github/workflows';

/** The workflows that post to Slack, with the job and the secret that names the channel. */
const POSTS = {
  'publish.yaml': ['notify', 'PERMITIO_RND_SLACK_WEBHOOK_URL'],
  'scratch-env-sweep.yml': ['notify', 'PERMITIO_RND_SLACK_WEBHOOK_URL'],
  'security.yml': ['notify', 'PERMITIO_SECURITY_ALERTS_SLACK_WEBHOOK_URL'],
  'spec-drift.yml': ['notify', 'PERMITIO_RND_SLACK_WEBHOOK_URL'],
  'tests.yml': ['alert', 'PERMITIO_RND_SLACK_WEBHOOK_URL'],
} as const;

interface Step {
  id?: string;
  if?: string;
  uses?: string;
  run?: string;
  env?: Record<string, string>;
  with?: Record<string, string>;
}

interface Job {
  needs?: string | string[];
  permissions?: Record<string, string>;
  outputs?: Record<string, string>;
  steps?: Step[];
}

function jobsOf(file: string) {
  const workflow = parse(readFileSync(join(FOLDER, file), 'utf8')) as { jobs: Record<string, Job> };
  return workflow.jobs;
}

function postOf(file: string, name: string) {
  const jobs = jobsOf(file);
  const { needs = [], permissions, steps = [] } = jobs[name] ?? {};
  const [post, last] = steps.slice(-2);
  assert.ok(post && last);
  assert.ok(post.uses?.startsWith(ACTION), `${file} does not end with the action and its backup`);
  return { jobs, needs: [needs].flat(), permissions, steps, post, last };
}

/** Every string in a configuration, with the key that holds it. */
function strings(value: unknown, key = ''): [string, string][] {
  if (typeof value === 'string') return [[key, value]];
  if (typeof value !== 'object' || value === null) return [];
  return Object.entries(value).flatMap(([name, inner]) => strings(inner, name));
}

test('only these workflows post to Slack', () => {
  const files = readdirSync(FOLDER).filter((file) =>
    /slack/iu.test(readFileSync(join(FOLDER, file), 'utf8')),
  );
  assert.deepEqual(files.toSorted(), Object.keys(POSTS));
});

for (const [file, [name, secret]] of Object.entries(POSTS)) {
  const { jobs, needs, steps, post, last } = postOf(file, name);
  const config: unknown = JSON.parse(post.with?.['config'] ?? '');

  test(`${file} posts to its own channel and waits for the jobs it reports`, () => {
    assert.equal(post.if, '${{ always() }}');
    assert.equal(post.with?.['webhook-url'], `\${{ secrets.${secret} }}`);
    assert.equal(post.with?.['needs'], '${{ toJSON(needs) }}');
    // GitHub fills in an expression before the action reads the JSON, so it could change it.
    assert.doesNotMatch(post.with?.['config'] ?? '', /\$\{\{/u);
    const secrets = JSON.stringify(steps).match(/secrets\.\w+/gu) ?? [];
    assert.deepEqual(new Set(secrets), new Set([`secrets.${secret}`]));
  });

  test(`${file} configures only jobs, outputs and steps that exist`, () => {
    const ids = steps.flatMap(({ id }) => id ?? []);
    for (const [key, text] of strings(config)) {
      if (key === 'job') assert.ok(needs.includes(text), `job ${text}`);
      if (key === 'step') assert.ok(ids.includes(text), `step ${text}`);
      for (const [, job = '', output = ''] of text.matchAll(
        /\{needs\.([\w-]+)\.outputs\.([\w-]+)\}/gu,
      )) {
        assert.ok(needs.includes(job), text);
        assert.ok(Object.hasOwn(jobs[job]?.outputs ?? {}, output), text);
      }
      for (const [, step = ''] of text.matchAll(/\{steps\.([\w-]+)\./gu)) {
        assert.ok(ids.includes(step), text);
        assert.equal(post.with?.['steps'], '${{ toJSON(steps) }}');
      }
    }
  });

  test(`${file} still posts when GitHub could not start the action`, (context) => {
    assert.equal(last.if, `\${{ always() && steps.${post.id}.outputs.outcome == '' }}`);
    assert.equal(last.env?.['WEBHOOK'], `\${{ secrets.${secret} }}`);
    // Nothing escapes this text, so it must not hold a name from outside.
    assert.doesNotMatch(last.env?.['TEXT'] ?? '', /\$\{\{/u);
    const env = {
      WEBHOOK: 'https://hooks.example.com/test',
      RUN: 'https://github.com/example/sdk/actions/runs/123',
      TEXT: last.env?.['TEXT'] ?? '',
    };
    const folder = stub(context, 'curl', 'cat >"$BODY"; cat "${@: -1}" >&2; exit "$CURL_EXIT"');
    const body = join(folder, 'body');
    const run = (code: string) => runStep(last, folder, { ...env, BODY: body, CURL_EXIT: code });
    assert.equal(run('0').status, 0);
    const { text } = JSON.parse(readFileSync(body, 'utf8')) as { text: string };
    assert.equal(text, `${env.TEXT} <${env.RUN}|View the run>`);
    assert.match(text, /^:rotating_light: .*permit-java/u);
    const refused = run('22');
    assert.equal(refused.status, 22);
    assert.equal(refused.stderr, `url = "${env.WEBHOOK}"\n`);
  });
}

test('the release message lists every job of the release and runs no code of the tag', () => {
  const { needs, permissions, steps, post } = postOf('publish.yaml', 'notify');
  const { jobs } = JSON.parse(post.with?.['config'] ?? '') as { jobs: { job: string }[] };
  assert.deepEqual(
    jobs.map(({ job }) => job),
    needs,
  );
  assert.equal(steps.length, 2);
  assert.deepEqual(permissions, {});
});

test('the sweep hands over its exit code, without which each day would be an alert', (context) => {
  const sweep = jobsOf('scratch-env-sweep.yml')['sweep']?.steps?.find(({ id }) => id === 'sweep');
  for (const code of [0, 1]) {
    const folder = stub(context, 'node', `echo "found=2" >>"$GITHUB_OUTPUT"; exit ${code}`);
    const output = join(folder, 'output');
    assert.equal(runStep(sweep, folder, { GITHUB_OUTPUT: output }).status, code);
    assert.equal(readFileSync(output, 'utf8'), `found=2\nexit-code=${code}\n`);
  }
});

/** A folder for PATH in which a command is replaced. */
function stub(context: TestContext, command: string, body: string): string {
  const folder = mkdtempSync(join(tmpdir(), 'slack-messages-'));
  context.after(() => rmSync(folder, { recursive: true }));
  writeFileSync(join(folder, command), `#!/usr/bin/env bash\nset -euo pipefail\n${body}\n`, {
    mode: 0o700,
  });
  return folder;
}

function runStep(step: Step | undefined, folder: string, env: Record<string, string>) {
  assert.ok(step?.run);
  return spawnSync('bash', ['--noprofile', '--norc', '-euo', 'pipefail', '-c', step.run], {
    encoding: 'utf8',
    env: { PATH: `${folder}:${process.env['PATH']}`, ...env },
  });
}
