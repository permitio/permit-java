import assert from 'node:assert/strict';
import { mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test, type TestContext } from 'node:test';
import {
  ENVIRONMENT_SECRET,
  type FakePermit,
  PROJECT_ID,
  PROJECT_KEY,
  startFakePermit,
} from '#ci/fake-permit.ts';
import { main } from '#ci/scratch-env.ts';

const KEY = 'javasdk-ci-42-1-pinned';
const NOW = Date.parse('2026-12-22T12:00:00Z');
const OLD = '2026-12-22T05:59:59Z';

interface Result {
  readonly code: number;
  readonly log: string;
  readonly exported: string;
  readonly outputs: string;
  readonly summary: string;
  readonly waited: number;
}

async function start(context: TestContext) {
  const permit = await startFakePermit();
  const folder = mkdtempSync(join(tmpdir(), 'scratch-env-'));
  context.after(async () => {
    await permit.close();
    rmSync(folder, { recursive: true });
  });
  const run = async (args: string[], changes: Record<string, string> = {}): Promise<Result> => {
    const files = ['env', 'output', 'summary'].map((name) => join(folder, name));
    for (const file of files) writeFileSync(file, '');
    const lines: string[] = [];
    let waited = 0;
    const code = await main(args, {
      env: {
        PERMIT_LIVE_PROJECT_KEY: PROJECT_KEY,
        PERMIT_LIVE_API_URL: permit.url,
        GITHUB_RUN_ID: '42',
        GITHUB_RUN_ATTEMPT: '1',
        GITHUB_ENV: files[0],
        GITHUB_OUTPUT: files[1],
        GITHUB_STEP_SUMMARY: files[2],
        ...changes,
      },
      fetch: (url, init) => fetch(url, init),
      sleep: async (ms) => {
        waited += ms;
      },
      now: () => NOW + waited,
      log: (line) => lines.push(line),
    });
    const [exported = '', outputs = '', summary = ''] = files.map((file) =>
      readFileSync(file, 'utf8'),
    );
    const log = lines.join('\n');
    assert.ok(!`${log}${summary}`.includes(PROJECT_KEY), 'the project key was printed');
    return { code, log, exported, outputs, summary, waited };
  };
  return { permit, run };
}

const keys = (permit: FakePermit) => [...permit.environments.values()].map(({ key }) => key);

test('create exports the environment and masks its key first', async (context) => {
  const { permit, run } = await start(context);
  const { code, log, exported } = await run(['create', 'pinned']);
  assert.equal(code, 0, log);
  assert.deepEqual(keys(permit), [KEY]);
  const [id] = permit.environments.keys();
  assert.equal(
    exported,
    `PERMIT_LIVE_ENV_KEY=${KEY}\nPERMIT_LIVE_ENV_ID=${id}\n` +
      `PERMIT_LIVE_PROJECT_ID=${PROJECT_ID}\nPERMIT_LIVE_ENV_API_KEY=${ENVIRONMENT_SECRET}\n`,
  );
  assert.equal(log.split(ENVIRONMENT_SECRET).length, 2);
  assert.ok(log.includes(`::add-mask::${ENVIRONMENT_SECRET}`));
});

test('an environment whose create reply is lost can still be deleted', async (context) => {
  const { permit, run } = await start(context);
  permit.after = (request) => (request.startsWith('POST') ? { status: 0 } : null);
  const created = await run(['create', 'pinned']);
  assert.equal(created.code, 1);
  assert.equal(created.exported, `PERMIT_LIVE_ENV_KEY=${KEY}\n`);
  assert.equal(permit.requests.filter((request) => request.startsWith('POST')).length, 1);
  assert.deepEqual(keys(permit), [KEY]);
  const deleted = await run(['delete'], { PERMIT_LIVE_ENV_KEY: KEY });
  assert.equal(deleted.code, 0, deleted.log);
  assert.deepEqual(keys(permit), []);
});

for (const [name, scope] of [
  ['an environment-level key', { project_id: PROJECT_ID, environment_id: 'env' }],
  ['an organization-level key', { project_id: null, environment_id: null }],
] as const) {
  test(`create refuses ${name}`, async (context) => {
    const { permit, run } = await start(context);
    permit.scope = scope;
    const { code, log, exported } = await run(['create', 'pinned']);
    assert.equal(code, 1);
    assert.match(log, /project-level/u);
    assert.equal(exported, '');
    assert.deepEqual(keys(permit), []);
  });
}

test('create refuses an API key that could end the exported line', async (context) => {
  const { permit, run } = await start(context);
  permit.after = (request) =>
    request.startsWith(`GET /v2/api-key/${PROJECT_ID}/`)
      ? { status: 200, body: { secret: 'permit_key_x\nPATH=/evil' } }
      : null;
  const { code, log, exported } = await run(['create', 'pinned']);
  assert.equal(code, 1);
  assert.doesNotMatch(`${log}${exported}`, /evil/u);
});

test('missing or invalid inputs do nothing', async (context) => {
  const { permit, run } = await start(context);
  for (const [args, changes] of [
    [['create', 'pinned'], { PERMIT_LIVE_PROJECT_KEY: '' }],
    [['create', 'pinned'], { GITHUB_RUN_ID: 'x' }],
    [['create', 'Not a leg'], {}],
    [['create'], {}],
    [[], {}],
    [['create', 'pinned'], { PERMIT_LIVE_API_URL: 'http://api.example.com' }],
    [['delete'], { PERMIT_LIVE_ENV_KEY: 'production' }],
    [['delete'], { PERMIT_LIVE_ENV_KEY: KEY, PERMIT_LIVE_ENV_ID: '../other' }],
  ] as [string[], Record<string, string>][]) {
    assert.equal((await run(args, changes)).code, 2, `${args.join(' ')}`);
  }
  assert.deepEqual(permit.requests, []);
});

test('delete does nothing when no environment was created', async (context) => {
  const { permit, run } = await start(context);
  assert.equal((await run(['delete'])).code, 0);
  assert.deepEqual(permit.requests, []);
});

test('delete removes what the scenarios created and nothing else', async (context) => {
  const { permit, run } = await start(context);
  const others = Array.from({ length: 150 }, (_value, index) => `customer-${index}`);
  others.push('javasdk-ci-42-1-pinnedx', 'javasdk-ci-42-2-pinned', 'gosdk-ci-42-1-pinned');
  for (const key of others) permit.add(key);
  const { id } = permit.add(KEY);
  permit.add(`${KEY}-copy`);
  const { code, log } = await run(['delete'], {
    PERMIT_LIVE_ENV_KEY: KEY,
    PERMIT_LIVE_ENV_ID: id,
  });
  assert.equal(code, 0, log);
  assert.deepEqual(keys(permit), others);
  assert.ok(permit.requests.every((request) => !request.includes('javasdk')));
});

test('delete refuses the ID of an environment with another key', async (context) => {
  const { permit, run } = await start(context);
  const { id } = permit.add('production');
  const { code } = await run(['delete'], { PERMIT_LIVE_ENV_KEY: KEY, PERMIT_LIVE_ENV_ID: id });
  assert.equal(code, 2);
  assert.deepEqual(keys(permit), ['production']);
});

test('delete tries again after a refused or failed request', async (context) => {
  const { permit, run } = await start(context);
  const { id } = permit.add(KEY);
  const answers = [{ status: 429, headers: { 'retry-after': '7' } }, { status: 503 }];
  permit.before = (request) => (request.startsWith('DELETE') ? (answers.shift() ?? null) : null);
  const { code, waited } = await run(['delete'], {
    PERMIT_LIVE_ENV_KEY: KEY,
    PERMIT_LIVE_ENV_ID: id,
  });
  assert.equal(code, 0);
  assert.ok(waited >= 7000);
  assert.deepEqual(keys(permit), []);
});

test('an environment that stays is reported within the time limit', async (context) => {
  const { permit, run } = await start(context);
  const { id } = permit.add(KEY);
  permit.before = (request) => (request.startsWith('DELETE') ? { status: 409 } : null);
  const { code, log, summary, waited } = await run(['delete'], {
    PERMIT_LIVE_ENV_KEY: KEY,
    PERMIT_LIVE_ENV_ID: id,
  });
  assert.equal(code, 1);
  assert.ok(log.includes('::warning'));
  assert.ok(summary.includes(KEY));
  assert.ok(waited >= 150_000 && waited <= 240_000, `${waited}`);
});

test('a refused key stops the delete at once', async (context) => {
  const { permit, run } = await start(context);
  permit.before = () => ({ status: 403 });
  const { code, waited } = await run(['delete'], { PERMIT_LIVE_ENV_KEY: KEY });
  assert.equal(code, 1);
  assert.equal(waited, 0);
});

function leftovers(permit: FakePermit) {
  permit.add('javasdk-ci-7-1-cloud', OLD);
  permit.add('javasdk-ci-7-1-pinned-copy', OLD);
  permit.add('javasdk-ci-8-1-pinned', '2026-12-22T06:00:01Z');
  permit.add('javasdk-ci-9-1-pinned');
  permit.add('javasdk-ci-notes', OLD);
  permit.add('my-javasdk-ci-7-1-cloud', OLD);
  permit.add('gosdk-ci-7-1-pinned', OLD);
}

test('the sweep only lists until an administrator turns deletes on', async (context) => {
  const { permit, run } = await start(context);
  leftovers(permit);
  for (const changes of [{}, { SCRATCH_ENV_SWEEP: '' }, { SCRATCH_ENV_SWEEP: 'yes' }]) {
    const { code, outputs, summary } = await run(['sweep'], changes as Record<string, string>);
    assert.equal(code, 0);
    assert.equal(outputs, 'mode=list\nfound=2\ndeleted=0\nfailed=0\n');
    assert.match(summary, /javasdk-ci-7-1-cloud/u);
    assert.doesNotMatch(summary, /gosdk|notes|my-/u);
  }
  assert.equal(permit.environments.size, 7);
});

test('the sweep deletes only old environments of this repository', async (context) => {
  const { permit, run } = await start(context);
  leftovers(permit);
  const { code, outputs } = await run(['sweep'], { SCRATCH_ENV_SWEEP: 'delete' });
  assert.equal(code, 0);
  assert.equal(outputs, 'mode=delete\nfound=2\ndeleted=2\nfailed=0\n');
  assert.deepEqual(keys(permit), [
    'javasdk-ci-8-1-pinned',
    'javasdk-ci-9-1-pinned',
    'javasdk-ci-notes',
    'my-javasdk-ci-7-1-cloud',
    'gosdk-ci-7-1-pinned',
  ]);
});

test('a sweep that cannot delete counts it and fails', async (context) => {
  const { permit, run } = await start(context);
  const { id } = permit.add('javasdk-ci-7-1-cloud', OLD);
  permit.add('javasdk-ci-7-1-pinned', OLD);
  permit.before = (request) =>
    request.startsWith('DELETE') && request.endsWith(id) ? { status: 409 } : null;
  const { code, outputs } = await run(['sweep'], { SCRATCH_ENV_SWEEP: 'delete' });
  assert.equal(code, 1);
  assert.equal(outputs, 'mode=delete\nfound=2\ndeleted=1\nfailed=1\n');
});

test('a sweep without a list of environments sets no counts', async (context) => {
  const { permit, run } = await start(context);
  permit.before = () => ({ status: 500 });
  const { code, outputs } = await run(['sweep']);
  assert.equal(code, 1);
  assert.equal(outputs, '');
});
