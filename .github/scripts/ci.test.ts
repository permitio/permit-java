import assert from 'node:assert/strict';
import { execFileSync, spawnSync } from 'node:child_process';
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test, type TestContext } from 'node:test';
import { parse } from 'yaml';
import { WEBHOOK } from '#ci/slack-testing.ts';

interface Job {
  name: string;
  uses?: string;
  if?: string;
  with?: { leg: string; pdp: string };
  secrets?: Record<string, string>;
  'timeout-minutes': number;
  steps: Step[];
}

interface Step {
  name?: string;
  if?: string;
  run?: string;
  env?: Record<string, string>;
  'continue-on-error'?: boolean;
}

interface Workflow {
  on: { pull_request: null; push: { branches: string[] } };
  permissions: { contents: string };
  jobs: Record<string, Job> & {
    ci: Job & { needs: string[] };
    alert: Job;
  };
}

const workflow = parse(readFileSync('.github/workflows/tests.yml', 'utf8')) as Workflow;
const { jobs } = workflow;

test('Dependabot updates the private workflow tooling at the repository root', () => {
  const config = parse(readFileSync('.github/dependabot.yml', 'utf8')) as {
    updates: { 'package-ecosystem': string; directory: string; ignore?: unknown }[];
  };
  const npm = config.updates.filter((entry) => entry['package-ecosystem'] === 'npm');
  assert.deepEqual(
    npm.map((entry) => entry.directory),
    ['/'],
  );
  assert.deepEqual(npm[0]?.ignore, [
    { 'dependency-name': '@types/node', 'update-types': ['version-update:semver-major'] },
  ]);

  const tooling = JSON.parse(readFileSync('package.json', 'utf8')) as {
    private: boolean;
    engines: { node: string };
    devDependencies: { '@types/node': string };
  };
  assert.equal(tooling.private, true);
  assert.equal(
    tooling.devDependencies['@types/node'].split('.')[0],
    tooling.engines.node.split('.')[0],
  );
});

test('CI protects every PR and requires every relevant job', () => {
  assert.deepEqual(workflow.on, {
    pull_request: null,
    push: { branches: ['master', 'release/*'] },
  });
  assert.deepEqual(workflow.permissions, { contents: 'read' });
  for (const job of Object.values(jobs)) {
    if (job.uses) {
      assert.match(job.uses, /^\.\/\.github\/workflows\/(?:build|live)\.yml$/u);
    } else {
      assert.ok(job['timeout-minutes'] > 0);
    }
  }
  assert.equal(jobs.ci.name, 'CI');
  assert.equal(jobs.ci.if, 'always()');
  const gates = Object.keys(jobs).filter((name) => name !== 'ci' && name !== 'alert');
  assert.deepEqual(jobs.ci.needs.toSorted(), gates.toSorted());
});

const ADVISORY = ['live-newest', 'live-cloud'];

function runGate(event: string, results: Record<string, { result: string }>, fork = false) {
  const gate = jobs.ci.steps[0]?.run;
  assert.ok(gate);
  return spawnSync('bash', ['-euo', 'pipefail', '-c', gate], {
    encoding: 'utf8',
    env: {
      PATH: process.env['PATH'],
      GITHUB_EVENT_NAME: event,
      RESULTS: JSON.stringify(results),
      FORK: String(fork),
    },
  });
}

test('a cancelled, failed or unexpectedly skipped check blocks CI', () => {
  for (const event of ['pull_request', 'push']) {
    const results = Object.fromEntries(
      jobs.ci.needs.map((name) => [
        name,
        { result: name === 'review' && event === 'push' ? 'skipped' : 'success' },
      ]),
    );
    const run = (overrides: Record<string, { result: string }>) =>
      runGate(event, { ...results, ...overrides });
    assert.equal(run({}).status, 0);
    assert.doesNotMatch(run({}).stdout, /::(?:error|warning)/u);
    for (const name of jobs.ci.needs) {
      for (const result of ['failure', 'cancelled', 'skipped']) {
        if (results[name]?.result === result) continue;
        const { status, stdout } = run({ [name]: { result } });
        if (ADVISORY.includes(name)) {
          assert.equal(status, 0, `${name} ${result}`);
          assert.ok(stdout.includes(`::warning title=Advisory live tests::${name}: ${result}`));
        } else {
          assert.equal(status, 1, `${name} ${result}`);
        }
      }
    }
    const { live: _live, ...withoutLive } = results;
    assert.equal(runGate(event, withoutLive).status, 1);
  }
});

test('a run without the live tests blocks CI and says what a maintainer does', () => {
  const results = Object.fromEntries(
    jobs.ci.needs.map((name) => [
      name,
      { result: name.startsWith('live') ? 'skipped' : 'success' },
    ]),
  );
  const fork = runGate('pull_request', results, true);
  assert.equal(fork.status, 1);
  assert.match(fork.stdout, /::error.*branch of this repository/u);
  const dependabot = runGate('pull_request', results);
  assert.equal(dependabot.status, 1);
  assert.match(dependabot.stdout, /::error.*Push a commit/u);
});

const SECRET = 'PERMITIO_SDK_CI_PROJECT_API_KEY';

test('forks and Dependabot never get the key, and the pinned PDP is that of the specs', () => {
  const sources = readFileSync('api-specs/specs/sources.json', 'utf8');
  const legs = Object.values(jobs).filter((job) => job.uses?.endsWith('live.yml'));
  assert.deepEqual(
    legs.map((job) => job.with?.leg),
    ['pinned', 'newest', 'cloud'],
  );
  assert.ok(sources.includes(`"${jobs['live']?.with?.pdp}"`));
  for (const job of legs) {
    assert.match(job.if ?? '', /head\.repo\.full_name == github\.repository &&/u);
    assert.match(job.if ?? '', /github\.actor != 'dependabot\[bot\]'/u);
    assert.deepEqual(Object.keys(job.secrets ?? {}), [SECRET]);
  }
});

test('live tests hand the key only to the steps that need it and always clean up', () => {
  const live = parse(readFileSync('.github/workflows/live.yml', 'utf8')) as {
    env: Record<string, string>;
    jobs: { test: Job & { env?: unknown } };
  };
  const { test: job } = live.jobs;
  assert.ok(!JSON.stringify([live.env, job.env ?? null]).includes(SECRET));
  const withKey = job.steps.filter((step) => JSON.stringify(step).includes(SECRET));
  assert.deepEqual(
    withKey.map((step) => step.name),
    ['Create a scratch environment', 'Run the live scenarios', 'Delete the scratch environment'],
  );
  const last = job.steps.at(-1);
  assert.equal(last?.if, '${{ always() }}');
  assert.match(last?.run ?? '', /scratch-env\.ts delete$/u);
});

function tempDirectory(context: TestContext) {
  const folder = mkdtempSync(join(tmpdir(), 'java-ci-'));
  context.after(() => rmSync(folder, { recursive: true }));
  return folder;
}

test('a failed gate on master links the run, and a refused Slack post fails', (context) => {
  const alert = jobs.alert.steps[0]?.run;
  assert.ok(alert);
  const folder = tempDirectory(context);
  writeFileSync(join(folder, 'curl'), '#!/usr/bin/env bash\nset -euo pipefail\ncat\nexit 22\n', {
    mode: 0o700,
  });
  const run = (webhook: string, repository = 'example/sdk') =>
    spawnSync('bash', ['-euo', 'pipefail', '-c', alert], {
      encoding: 'utf8',
      env: {
        PATH: `${folder}:${process.env['PATH']}`,
        WEBHOOK: webhook,
        GITHUB_SERVER_URL: 'https://github.com',
        GITHUB_REPOSITORY: repository,
        GITHUB_RUN_ID: '123',
      },
    });
  const missing = run('');
  assert.equal(missing.status, 0);
  assert.match(missing.stdout, /::notice/u);
  // A fork cannot have the secret. In this repository, nobody would hear of the failure.
  const unset = run('', 'permitio/permit-java');
  assert.equal(unset.status, 1);
  assert.match(unset.stdout, /::error/u);
  assert.equal(run('https://example.invalid').status, 1);
  const refused = run(WEBHOOK);
  assert.equal(refused.status, 22);
  assert.match(refused.stdout, /example\/sdk\/actions\/runs\/123/u);
});

test('an unverified Gitleaks download is rejected before extraction', (context) => {
  const folder = tempDirectory(context);
  writeFileSync(
    join(folder, 'curl'),
    '#!/usr/bin/env bash\nset -euo pipefail\necho invalid > "$RUNNER_TEMP/gitleaks.tar.gz"\n',
    { mode: 0o700 },
  );
  const result = spawnSync('bash', ['.github/scripts/install-gitleaks.sh'], {
    encoding: 'utf8',
    env: { RUNNER_TEMP: folder, PATH: `${folder}:${process.env['PATH']}`, LC_ALL: 'C' },
  });
  assert.equal(result.status, 2);
  assert.match(result.stderr, /Gitleaks checksum mismatch/u);
});

test('Gitleaks rejects empty scans, failed git commands and findings', (context) => {
  const folder = tempDirectory(context);
  const scan = (message: string, code: number) => {
    writeFileSync(
      join(folder, 'gitleaks'),
      `#!/usr/bin/env bash\nset -euo pipefail\necho "${message}"\nexit ${code}\n`,
      { mode: 0o700 },
    );
    return spawnSync('bash', ['.github/scripts/scan-commits.sh'], {
      env: {
        PATH: `${folder}:${process.env['PATH']}`,
        RUNNER_TEMP: folder,
        SCAN_BASE: 'a'.repeat(40),
        SCAN_HEAD: 'b'.repeat(40),
      },
    }).status;
  };
  writeFileSync(
    join(folder, 'git'),
    `#!/usr/bin/env bash
set -euo pipefail
case "$1" in
rev-parse) echo false ;;
rev-list) echo 1 ;;
cat-file) exit 0 ;;
*) exit 2 ;;
esac
`,
    { mode: 0o700 },
  );
  assert.equal(scan('1 commits scanned.', 0), 0);
  assert.equal(scan('0 commits scanned.', 0), 2);
  assert.equal(scan('1 commits scanned. stderr is not empty', 0), 2);
  assert.equal(scan('1 commits scanned.', 10), 1);
  assert.equal(scan('1 commits scanned.', 127), 2);
});

test('a new release branch needs no scan only if master has all its commits', (context) => {
  const folder = tempDirectory(context);
  const git = (...args: string[]) =>
    execFileSync(
      'git',
      ['-c', 'user.name=Test', '-c', 'user.email=test@example.com', '-C', folder, ...args],
      { encoding: 'utf8' },
    ).trim();
  const commit = (message: string) => {
    git('-c', 'commit.gpgsign=false', 'commit', '--quiet', '--allow-empty', '-m', message);
    return git('rev-parse', 'HEAD');
  };
  git('init', '--quiet');
  const older = commit('older');
  git('update-ref', 'refs/remotes/origin/master', commit('newer'));
  const unreviewed = commit('unreviewed');
  const created = (head: string) =>
    spawnSync('bash', [join(import.meta.dirname, 'scan-commits.sh')], {
      cwd: folder,
      encoding: 'utf8',
      env: {
        PATH: process.env['PATH'],
        RUNNER_TEMP: folder,
        SCAN_BASE: '0'.repeat(40),
        SCAN_HEAD: head,
      },
    });
  const fromMaster = created(older);
  assert.equal(fromMaster.status, 0, fromMaster.stderr);
  const refused = created(unreviewed);
  assert.equal(refused.status, 2);
  assert.match(refused.stderr, /not on master/u);
});

test('coverage and nonempty test reports are required even when Gradle succeeds', (context) => {
  const folder = tempDirectory(context);
  const tests = join(folder, 'build/test-results/test');
  const coverage = join(folder, 'build/reports/jacoco/test');
  mkdirSync(tests, { recursive: true });
  mkdirSync(coverage, { recursive: true });
  writeFileSync(
    join(folder, 'git'),
    `#!/usr/bin/env bash
set -euo pipefail
echo "+++ src/main/java/sdk/Api.java"
echo "@@ -0,0 +2 @@"
echo "+sdk"
echo "~"
`,
    { mode: 0o700 },
  );
  const run = () =>
    spawnSync('bash', [join(import.meta.dirname, 'check-tests.sh')], {
      cwd: folder,
      env: {
        RUNNER_TEMP: folder,
        PATH: `${folder}:${process.env['PATH']}`,
        GITHUB_EVENT_NAME: 'pull_request',
        COVERAGE_BASE: 'a'.repeat(40),
      },
    }).status;
  const reports = (total: number, skipped: number, hits: number) => {
    writeFileSync(
      join(tests, 'TEST-Sdk.xml'),
      `<testsuite tests="${total}" skipped="${skipped}" failures="0" errors="0"/>`,
    );
    writeFileSync(
      join(coverage, 'jacocoTestReport.xml'),
      `<report><package name="sdk"><sourcefile name="Api.java">
        <line nr="1" ci="1"/><line nr="2" ci="${hits}"/>
      </sourcefile></package></report>`,
    );
  };
  assert.equal(run(), 1);
  reports(0, 0, 1);
  assert.equal(run(), 1);
  reports(3, 1, 1);
  assert.equal(run(), 1);
  reports(3, 0, 0);
  assert.equal(run(), 1);
  reports(3, 0, 1);
  assert.equal(run(), 0);
});
