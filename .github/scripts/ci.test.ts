import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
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
  'timeout-minutes': number;
  steps: { run?: string }[];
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
  assert.deepEqual(workflow.on, { pull_request: null, push: { branches: ['master'] } });
  assert.deepEqual(workflow.permissions, { contents: 'read' });
  for (const job of Object.values(jobs)) {
    if (job.uses) {
      assert.equal(job.uses, './.github/workflows/build.yml');
    } else {
      assert.ok(job['timeout-minutes'] > 0);
    }
  }
  assert.equal(jobs.ci.name, 'CI');
  assert.equal(jobs.ci.if, 'always()');
  const gates = Object.keys(jobs).filter((name) => name !== 'ci' && name !== 'alert');
  assert.deepEqual(jobs.ci.needs.toSorted(), gates.toSorted());
});

test('a cancelled, failed or unexpectedly skipped check blocks CI', () => {
  const gate = jobs.ci.steps[0]?.run;
  assert.ok(gate);
  for (const event of ['pull_request', 'push']) {
    const results = Object.fromEntries(
      jobs.ci.needs.map((name) => [
        name,
        { result: name === 'review' && event === 'push' ? 'skipped' : 'success' },
      ]),
    );
    const run = (overrides: Record<string, { result: string }>): number | null =>
      spawnSync('bash', ['-euo', 'pipefail', '-c', gate], {
        env: { GITHUB_EVENT_NAME: event, RESULTS: JSON.stringify({ ...results, ...overrides }) },
      }).status;
    assert.equal(run({}), 0);
    for (const name of jobs.ci.needs) {
      for (const result of ['failure', 'cancelled', 'skipped']) {
        if (results[name]?.result !== result) {
          assert.equal(run({ [name]: { result } }), 1);
        }
      }
    }
  }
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
  const run = (webhook: string) =>
    spawnSync('bash', ['-euo', 'pipefail', '-c', alert], {
      encoding: 'utf8',
      env: {
        PATH: `${folder}:${process.env['PATH']}`,
        WEBHOOK: webhook,
        GITHUB_SERVER_URL: 'https://github.com',
        GITHUB_REPOSITORY: 'example/sdk',
        GITHUB_RUN_ID: '123',
      },
    });
  const missing = run('');
  assert.equal(missing.status, 0);
  assert.match(missing.stdout, /notice/u);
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

test('a release must be published from a matching tag on master', (context) => {
  const folder = tempDirectory(context);
  writeFileSync(
    join(folder, 'git'),
    `#!/usr/bin/env bash
set -euo pipefail
case "$1" in
  rev-parse) echo "$GITHUB_SHA" ;;
  merge-base) test "$ANCESTOR" = true && test "$4" = refs/remotes/origin/master ;;
  *) exit 2 ;;
esac
`,
    { mode: 0o700 },
  );
  const run = (tag: string, prerelease: boolean, ancestor = true) =>
    spawnSync('bash', ['.github/scripts/check-release.sh'], {
      env: {
        PATH: `${folder}:${process.env['PATH']}`,
        GITHUB_SHA: 'a'.repeat(40),
        GITHUB_REF: `refs/tags/${tag}`,
        RELEASE_TAG: tag,
        RELEASE_PRERELEASE: String(prerelease),
        ANCESTOR: String(ancestor),
      },
    }).status;
  assert.equal(run('1.2.3', false), 0);
  assert.equal(run('1.2.3-rc.1', true), 0);
  assert.equal(run('1.2.3', true), 1);
  assert.equal(run('1.2.3', false, false), 1);
  for (const tag of ['1.2', 'v1.2.3', '1.2.3/../abc']) {
    assert.equal(run(tag, false), 1);
  }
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

test('only a published release can deploy the checked files', () => {
  const release = parse(readFileSync('.github/workflows/publish.yaml', 'utf8')) as {
    on: { release: { types: string[] } };
    jobs: { build: { uses: string }; publish: Job & { needs: string; environment: string } };
  };
  assert.deepEqual(release.on, { release: { types: ['published'] } });
  assert.equal(release.jobs.build.uses, './.github/workflows/build.yml');
  assert.equal(release.jobs.publish.needs, 'build');
  assert.equal(release.jobs.publish.environment, 'release');
  assert.doesNotMatch(JSON.stringify(release.jobs.publish.steps), /gradlew/u);
});

test('Central must confirm publication, including after pending states', (context) => {
  const folder = tempDirectory(context);
  writeFileSync(
    join(folder, 'curl'),
    `#!/usr/bin/env bash
set -euo pipefail
[[ $* != *"Authorization"* ]]
[[ $(cat) == "Authorization: Bearer "* ]]
if [[ $* == *upload* ]]; then
  echo "$DEPLOYMENT"
elif [[ -e "$RUNNER_TEMP/pending" ]]; then
  printf '{"deploymentState":"%s"}' "$RESULT"
else
  touch "$RUNNER_TEMP/pending"
  echo '{"deploymentState":"PENDING"}'
fi
`,
    { mode: 0o700 },
  );
  writeFileSync(join(folder, 'sleep'), '#!/usr/bin/env bash\nset -euo pipefail\nexit 0\n', {
    mode: 0o700,
  });
  const run = (result: string, deployment = 'a'.repeat(36), password = 'fixture') =>
    spawnSync('bash', ['.github/scripts/central.sh'], {
      env: {
        PATH: `${folder}:${process.env['PATH']}`,
        RUNNER_TEMP: folder,
        MAVEN_CENTRAL_USERNAME: 'example',
        MAVEN_CENTRAL_PASSWORD: password,
        DEPLOYMENT: deployment,
        RESULT: result,
      },
    }).status;
  assert.equal(run('PUBLISHED'), 0);
  assert.equal(run('FAILED'), 1);
  assert.equal(run('UNKNOWN'), 1);
  assert.equal(run('PUBLISHED', 'bad-id'), 1);
  assert.equal(run('PUBLISHED', 'a'.repeat(36), ''), 1);
});
