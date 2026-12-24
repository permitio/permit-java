import assert from 'node:assert/strict';
import { execFileSync, spawnSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import {
  cpSync,
  existsSync,
  mkdirSync,
  mkdtempSync,
  readFileSync,
  rmSync,
  writeFileSync,
} from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test, type TestContext } from 'node:test';
import { parse } from 'yaml';

const SCRIPTS = import.meta.dirname;
const ARTIFACT_ID = 'permit-sdk-java';
const RELEASE_VERSION = '2.3.0';
const STEM = `${ARTIFACT_ID}-${RELEASE_VERSION}`;
const BUILT = ['.jar', '-sources.jar', '-javadoc.jar', '.pom', '.module'].map((end) => STEM + end);

function tempDirectory(context: TestContext) {
  const folder = mkdtempSync(join(tmpdir(), 'java-release-'));
  context.after(() => rmSync(folder, { recursive: true }));
  return folder;
}

function stub(folder: string, name: string, body: string) {
  mkdirSync(folder, { recursive: true });
  writeFileSync(join(folder, name), `#!/usr/bin/env bash\nset -euo pipefail\n${body}\n`, {
    mode: 0o700,
  });
}

function declare(folder: string, artifact: string, version: string) {
  writeFileSync(join(folder, 'settings.gradle'), `rootProject.name = '${artifact}'\n`);
  writeFileSync(
    join(folder, 'build.gradle'),
    `version = providers.gradleProperty('releaseVersion').getOrElse('${version}-local')\n`,
  );
}

function releaseLine(folder: string, fact: string) {
  return spawnSync('bash', [join(SCRIPTS, 'release-line.sh'), fact], {
    encoding: 'utf8',
    env: { PATH: process.env['PATH'], RELEASE_ROOT: folder },
  });
}

test('each artifact has its own major versions, package and oldest Java', (context) => {
  const folder = tempDirectory(context);
  for (const [artifact, version, name, java] of [
    ['permit-sdk-java', '2.3.0', 'io.permit.sdk', '8'],
    ['permit-java', '3.0.0', 'io.permit.client', '17'],
  ] as const) {
    declare(folder, artifact, version);
    const facts = ['artifact', 'version', 'package', 'java'].map((fact) =>
      releaseLine(folder, fact).stdout.trim(),
    );
    assert.deepEqual(facts, [artifact, version, name, java]);
  }
  for (const [artifact, version] of [
    ['permit-sdk-java', '3.0.0'],
    ['permit-java', '2.3.0'],
    ['other', '2.3.0'],
    ['permit-java', '3.0'],
  ] as const) {
    declare(folder, artifact, version);
    assert.equal(releaseLine(folder, 'artifact').status, 1);
  }
});

test('this checkout declares a version that has a changelog entry', () => {
  const root = join(SCRIPTS, '../..');
  const version = releaseLine(root, 'version').stdout.trim();
  assert.ok(readFileSync(join(root, 'CHANGELOG.md'), 'utf8').includes(`\n## ${version}\n`));
});

test('the SBOM names the dependencies and the copy of Gson in the JAR', () => {
  const root = join(SCRIPTS, '../..');
  const catalog = readFileSync(join(root, 'gradle/libs.versions.toml'), 'utf8');
  const versionOf = (library: string) =>
    new RegExp(`^${library} = ".*:([^:"]+)"$`, 'mu').exec(catalog)?.[1];
  const sbom = JSON.parse(
    execFileSync('bash', ['.github/scripts/sbom.sh', 'permit-java', '3.0.0', 'gradle.lockfile'], {
      cwd: root,
      encoding: 'utf8',
    }),
  );
  assert.deepEqual(sbom.metadata.component, {
    type: 'library',
    group: 'io.permit',
    name: 'permit-java',
    version: '3.0.0',
  });
  assert.deepEqual(
    sbom.components.map((component: { purl: string }) => component.purl),
    [
      `pkg:maven/com.google.code.gson/gson@${versionOf('gson')}`,
      `pkg:maven/org.jspecify/jspecify@${versionOf('jspecify')}`,
    ],
  );
});

const PASSED = { app: { slug: 'github-actions' }, conclusion: 'success' };

/** A repository with a commit on master, one on release/3.0 and one on neither. */
function releaseRepository(context: TestContext) {
  const folder = tempDirectory(context);
  const git = (...args: string[]) =>
    execFileSync(
      'git',
      ['-c', 'user.name=Test', '-c', 'user.email=test@example.com', '-C', folder, ...args],
      { encoding: 'utf8' },
    ).trim();
  git('init', '--quiet');
  declare(folder, 'permit-java', '3.0.1');
  writeFileSync(join(folder, 'CHANGELOG.md'), '# Changes\n\n## 3.0.1\n\n- Fix.\n\n## 3.0.0\n');
  git('add', '.');
  const commit = (branch: string) => {
    git('-c', 'commit.gpgsign=false', 'commit', '--quiet', '--allow-empty', '-m', branch);
    git('update-ref', `refs/remotes/origin/${branch}`, 'HEAD');
    return git('rev-parse', 'HEAD');
  };
  const master = commit('master');
  const maintenance = commit('release/3.0');
  const feature = commit('feature');
  const tools = join(folder, 'tools');
  stub(
    tools,
    'gh',
    '[[ $2 == *"/commits/$GITHUB_SHA/check-runs?check_name=CI&"* ]]; echo "$CHECKS"',
  );
  return {
    folder,
    git,
    commits: { master, maintenance, feature },
    run: (sha: string, overrides: Record<string, string> = {}, checks: unknown[] = [PASSED]) => {
      git('checkout', '--quiet', '--detach', sha);
      const output = join(folder, 'output');
      writeFileSync(output, '');
      const tag = overrides['RELEASE_TAG'] ?? '3.0.1';
      const result = spawnSync('bash', [join(SCRIPTS, 'check-release.sh')], {
        cwd: folder,
        encoding: 'utf8',
        env: {
          PATH: `${tools}:${process.env['PATH']}`,
          RELEASE_ROOT: folder,
          GITHUB_REPOSITORY: 'example/sdk',
          GITHUB_EVENT_NAME: 'release',
          GITHUB_OUTPUT: output,
          GITHUB_REF: `refs/tags/${tag}`,
          GITHUB_RUN_ID: '42',
          GITHUB_SHA: sha,
          RELEASE_TAG: tag,
          RELEASE_PRERELEASE: String(tag.includes('-')),
          CHECKS: JSON.stringify({ check_runs: checks }),
          ...overrides,
        },
      });
      return { ...result, output: readFileSync(output, 'utf8') };
    },
  };
}

test('a release comes from a matching tag on master or a release branch', (context) => {
  const { commits, git, run } = releaseRepository(context);
  for (const commit of [commits.master, commits.maintenance]) {
    const result = run(commit);
    assert.equal(result.status, 0, result.stdout + result.stderr);
    assert.equal(result.output, 'version=3.0.1\nartifact=permit-java\njava=17\n');
  }
  const rejected = run(commits.feature);
  assert.match(rejected.stdout, /master or a release\/\* branch/u);
  // The notify job trusts the commit only if this script reported a version.
  assert.equal(rejected.output, '');
  // Rules for release/* do not protect a branch that is just called release.
  git('update-ref', '-d', 'refs/remotes/origin/release/3.0');
  git('update-ref', 'refs/remotes/origin/release', commits.feature);
  assert.match(run(commits.feature).stdout, /master or a release\/\* branch/u);
  assert.equal(run(commits.master, { RELEASE_TAG: '3.0.1-rc.1' }).status, 0);
  assert.equal(run(commits.master, { RELEASE_PRERELEASE: 'true' }).status, 1);
  assert.equal(
    run(commits.master, { RELEASE_TAG: '3.0.1-rc.1', RELEASE_PRERELEASE: 'false' }).status,
    1,
  );
  assert.equal(run(commits.master, { GITHUB_REF: 'refs/heads/master' }).status, 1);
  assert.equal(run(commits.master, { GITHUB_SHA: commits.feature }).status, 1);
  assert.equal(run(commits.master, { GITHUB_EVENT_NAME: 'pull_request' }).status, 1);
  assert.match(run(commits.master, { RELEASE_TAG: '3.0.2' }).stdout, /declares 3\.0\.1/u);
  for (const tag of ['3.0', 'v3.0.1', '3.0.1/../abc', '3.0.1-rc', '3.0.1-rc.0', '3.0.1-beta.1']) {
    assert.match(run(commits.master, { RELEASE_TAG: tag }).stdout, /Release tags must match/u);
  }
});

test('a manual run is a rehearsal with a version of its own', (context) => {
  const { commits, run } = releaseRepository(context);
  const manual = {
    GITHUB_EVENT_NAME: 'workflow_dispatch',
    GITHUB_REF: 'refs/heads/master',
    RELEASE_TAG: '',
    RELEASE_PRERELEASE: '',
  };
  const result = run(commits.master, manual);
  assert.equal(result.status, 0, result.stdout + result.stderr);
  assert.match(result.output, /^version=3\.0\.1-rehearsal\.42$/mu);
  assert.equal(run(commits.feature, manual).status, 1);
});

test('a release needs changelog notes and a passed CI check', (context) => {
  const { folder, commits, run } = releaseRepository(context);
  for (const checks of [
    [],
    [{ ...PASSED, conclusion: null }],
    [PASSED, { ...PASSED, conclusion: 'failure' }],
    [{ ...PASSED, app: { slug: 'other' } }],
  ]) {
    assert.match(run(commits.master, {}, checks).stdout, /CI check has not passed/u);
  }
  for (const changelog of ['## 3.0.1\n\n## 3.0.0\n\n- Notes.\n', '## 3.0.10\n\n- Notes.\n']) {
    writeFileSync(join(folder, 'CHANGELOG.md'), changelog);
    assert.match(run(commits.master).stdout, /needs notes/u);
  }
});

/** Write the files that the build job hands over. */
function candidate(folder: string) {
  const directory = join(folder, 'candidate');
  mkdirSync(directory);
  for (const file of BUILT) writeFileSync(join(directory, file), `content of ${file}`);
  return directory;
}

function sha256(content: string) {
  return createHash('sha256').update(content).digest('hex');
}

test('a changed file or a replaced manifest stops the release', (context) => {
  const directory = candidate(tempDirectory(context));
  const manifest = BUILT.map((file) => `${sha256(`content of ${file}`)}  ${file}\n`).join('');
  const run = () =>
    spawnSync('bash', [join(SCRIPTS, 'check-files.sh'), directory, sha256(manifest)]).status;
  writeFileSync(join(directory, 'SHA256SUMS'), manifest);
  assert.equal(run(), 0);
  // The publish job attests every JAR of the folder, so a file outside the manifest is refused.
  writeFileSync(join(directory, 'extra.jar'), 'extra');
  assert.notEqual(run(), 0);
  rmSync(join(directory, 'extra.jar'));
  assert.equal(run(), 0);
  writeFileSync(join(directory, `${STEM}.jar`), 'replaced');
  assert.notEqual(run(), 0);
  writeFileSync(join(directory, 'SHA256SUMS'), `${sha256('replaced')}  ${STEM}.jar\n`);
  assert.notEqual(run(), 0);
});

/** The files of a build, throwaway keys, and a way to sign the files with them. */
function signing(context: TestContext) {
  // GnuPG limits the length of the path to its socket, so the default folder can be too deep.
  const folder = mkdtempSync('/tmp/sign-');
  const home = join(folder, 'home');
  mkdirSync(home, { mode: 0o700 });
  const gpg = (...args: string[]) =>
    execFileSync(
      'gpg',
      [
        '--homedir',
        home,
        '--batch',
        '--pinentry-mode',
        'loopback',
        '--passphrase',
        'fixture',
        '--armor',
        ...args,
      ],
      { encoding: 'utf8', stdio: 'pipe' },
    );
  context.after(() => {
    spawnSync('gpgconf', ['--homedir', home, '--kill', 'gpg-agent']);
    rmSync(folder, { recursive: true });
  });
  candidate(folder);
  return {
    gpg,
    signed: join(folder, 'signed/io/permit', ARTIFACT_ID, RELEASE_VERSION),
    createKey: (name: string) => {
      const user = `${name}@example.com`;
      gpg('--quick-generate-key', user, 'ed25519', 'sign', 'never');
      const fingerprint = /^fpr:+([0-9A-F]{40}):$/mu.exec(
        gpg('--with-colons', '--list-keys', user),
      )?.[1];
      assert.ok(fingerprint);
      // GnuPG signs with a subkey if there is one. Users compare the primary key.
      gpg('--quick-add-key', fingerprint, 'ed25519', 'sign', 'never');
      return { fingerprint, secret: gpg('--export-secret-keys', fingerprint) };
    },
    run: (key: string, fingerprint?: string) =>
      spawnSync('bash', [join(SCRIPTS, 'sign.sh')], {
        encoding: 'utf8',
        env: {
          PATH: process.env['PATH'],
          RUNNER_TEMP: folder,
          ARTIFACT_ID,
          RELEASE_VERSION,
          GPG_SIGNING_KEY: key,
          GPG_SIGNING_PASSPHRASE: 'fixture',
          GPG_SIGNING_FINGERPRINT: fingerprint,
        },
      }),
  };
}

test('signing covers every file and keeps valid signatures', (context) => {
  const { createKey, run, signed } = signing(context);
  const { fingerprint, secret } = createKey('release');
  const first = run(secret, fingerprint);
  assert.equal(first.status, 0, first.stdout + first.stderr);
  const read = (file: string) => readFileSync(join(signed, file), 'utf8');
  const signatures = BUILT.map((file) => read(`${file}.asc`));
  assert.equal(read(`${STEM}.pom.sha256`).trim(), sha256(`content of ${STEM}.pom`));
  assert.equal(run(secret, fingerprint).status, 0);
  assert.deepEqual(
    BUILT.map((file) => read(`${file}.asc`)),
    signatures,
  );
  writeFileSync(join(signed, `${STEM}.jar.asc`), read(`${STEM}.pom.asc`));
  assert.notEqual(run(secret, fingerprint).status, 0);
});

test('nothing is signed unless the key is exactly the expected one', (context) => {
  const { createKey, gpg, run, signed } = signing(context);
  const expected = createKey('release');
  const other = createKey('other');
  const both = gpg('--export-secret-keys', expected.fingerprint, other.fingerprint);
  const withoutSecret = gpg('--export', expected.fingerprint);
  const { fingerprint } = expected;
  const refused = [
    [run(other.secret, fingerprint), `holds ${other.fingerprint}, not ${fingerprint}`],
    [run(both, fingerprint), `holds ${fingerprint} ${other.fingerprint}, not ${fingerprint}`],
    [run(withoutSecret, fingerprint), `holds no secret key, not ${fingerprint}`],
    [run('', fingerprint), 'Configure GPG_SIGNING_KEY'],
    // A fingerprint that is not set must never mean that any key will do.
    [run(expected.secret), 'Set GPG_SIGNING_FINGERPRINT'],
    [run(expected.secret, ''), 'Set GPG_SIGNING_FINGERPRINT'],
  ] as const;
  for (const [{ status, stdout, stderr }, message] of refused) {
    assert.notEqual(status, 0, message);
    assert.ok((stdout + stderr).includes(message), `${message}\n${stdout}${stderr}`);
  }
  assert.equal(existsSync(signed), false);
});

test('a kept signature of another key is refused', (context) => {
  const { createKey, gpg, run, signed } = signing(context);
  const { fingerprint, secret } = createKey('release');
  const other = createKey('other');
  mkdirSync(signed, { recursive: true });
  const file = join(signed, `${STEM}.jar`);
  writeFileSync(file, `content of ${STEM}.jar`);
  gpg('--local-user', other.fingerprint, '--detach-sign', file);
  // With its public key beside the signing key, GnuPG itself accepts the signature.
  const result = run(secret + gpg('--export', other.fingerprint), fingerprint);
  assert.notEqual(result.status, 0);
  assert.match(result.stdout, new RegExp(`signed by ${other.fingerprint}, not`, 'u'));
});

test('GitHub Packages accepts identical files and refuses other or partial ones', (context) => {
  const folder = tempDirectory(context);
  const directory = candidate(folder);
  const registry = join(folder, 'registry');
  const tools = join(folder, 'tools');
  mkdirSync(registry);
  stub(
    tools,
    'curl',
    `[[ $* != *Authorization* && $(cat) == "Authorization: Basic "* ]]
file="\${!#}"
file="$REGISTRY/\${file##*/}"
while [[ $1 != --output ]]; do shift; done
if [[ $STATUS != 200 ]]; then printf '%s' "$STATUS"
elif [[ -e $file ]]; then cp "$file" "$2"; printf 200
else printf 404; fi`,
  );
  stub(join(folder, 'maven/bin'), 'mvn', 'echo deployed; cp -- * "$REGISTRY/"');
  const run = (status = '200') =>
    spawnSync('bash', [join(SCRIPTS, 'github-packages.sh')], {
      encoding: 'utf8',
      env: {
        PATH: `${tools}:${process.env['PATH']}`,
        RUNNER_TEMP: folder,
        REGISTRY: registry,
        STATUS: status,
        ARTIFACT_ID,
        RELEASE_VERSION,
        GITHUB_ACTOR: 'example',
        GITHUB_TOKEN: 'fixture',
      },
    });
  assert.match(run('500').stdout, /answered 500/u);
  const first = run();
  assert.equal(first.status, 0, first.stdout + first.stderr);
  assert.match(first.stdout, /deployed/u);
  const again = run();
  assert.equal(again.status, 0);
  assert.doesNotMatch(again.stdout, /deployed/u);
  rmSync(join(registry, `${STEM}.pom`));
  assert.match(run().stdout, /has part of/u);
  cpSync(join(directory, `${STEM}.pom`), join(registry, `${STEM}.pom`));
  writeFileSync(join(registry, `${STEM}.jar`), 'other');
  const different = run();
  assert.equal(different.status, 1);
  assert.match(different.stdout, /different bytes/u);
});

test('an environment that is missing or needs no review stops the release', (context) => {
  const folder = tempDirectory(context);
  stub(folder, 'gh', '[[ $2 == */environments/release-publish && -n $ANSWER ]]; echo "$ANSWER"');
  const review = {
    type: 'required_reviewers',
    prevent_self_review: true,
    reviewers: [{ type: 'Team' }],
  };
  const good = {
    name: 'release-publish',
    can_admins_bypass: false,
    deployment_branch_policy: { protected_branches: false, custom_branch_policies: true },
    protection_rules: [review],
  };
  const run = (answer: object | string) =>
    spawnSync('bash', [join(SCRIPTS, 'check-environment.sh'), 'release-publish'], {
      env: {
        PATH: `${folder}:${process.env['PATH']}`,
        GITHUB_REPOSITORY: 'example/sdk',
        ANSWER: typeof answer === 'string' ? answer : JSON.stringify(answer),
      },
    }).status;
  assert.equal(run(good), 0);
  // The team is small, so whoever starts a release may also approve it.
  const selfReview = { ...good, protection_rules: [{ ...review, prevent_self_review: false }] };
  assert.equal(run(selfReview), 0);
  for (const answer of [
    '',
    'not JSON',
    {},
    { ...good, name: 'release' },
    { ...good, can_admins_bypass: true },
    { ...good, can_admins_bypass: undefined },
    { ...good, protection_rules: [] },
    { ...good, protection_rules: [{ type: 'branch_policy' }] },
    { ...good, protection_rules: [{ ...review, reviewers: [] }] },
    { ...good, deployment_branch_policy: null },
  ]) {
    assert.equal(run(answer), 1, JSON.stringify(answer));
  }
});

interface Job {
  needs?: string | string[];
  if?: string;
  environment?: string;
  permissions?: Record<string, string>;
  steps?: {
    id?: string;
    uses?: string;
    run?: string;
    env?: Record<string, string>;
    with?: Record<string, unknown>;
  }[];
}

test('the workflow names the signing key that users are told to trust', () => {
  const { jobs } = parse(readFileSync('.github/workflows/publish.yaml', 'utf8')) as {
    jobs: Record<string, Job>;
  };
  const step = jobs['sign']?.steps?.find(({ run }) => run?.includes('sign.sh'));
  // Written out, since a secret or a variable can change or go missing without a review.
  const fingerprint = step?.env?.['GPG_SIGNING_FINGERPRINT'] ?? '';
  assert.match(fingerprint, /^[0-9A-F]{40}$/u);
  assert.ok(readFileSync('SECURITY.md', 'utf8').includes(fingerprint));
});

test('the workflow asks for two approvals and publishes only tested files', () => {
  const source = readFileSync('.github/workflows/publish.yaml', 'utf8');
  const { on, concurrency, jobs } = parse(source) as {
    on: Record<string, unknown>;
    concurrency: { group: string; queue: string; 'cancel-in-progress': boolean };
    jobs: Record<string, Job>;
  };
  assert.deepEqual(on, { release: { types: ['published'] }, workflow_dispatch: null });
  // A waiting rehearsal must not hold up a release, and no waiting release may be dropped.
  assert.match(concurrency.group, /'maven-release' \|\| github\.run_id/u);
  assert.equal(concurrency.queue, 'max');
  assert.equal(concurrency['cancel-in-progress'], false);
  const approved = Object.keys(jobs).filter((name) => jobs[name]?.environment !== undefined);
  assert.deepEqual(approved, ['sign', 'publish']);
  assert.equal(jobs['sign']?.environment, 'release');
  assert.equal(jobs['publish']?.environment, 'release-publish');
  // Naming a missing environment creates it without protection, so check before each use.
  const steps = (name: string) => JSON.stringify(jobs[name]?.steps);
  assert.match(steps('validate'), /check-environment\.sh release release-publish"/u);
  assert.match(steps('check-approval'), /check-environment\.sh release-publish"/u);
  // "Re-run failed jobs" skips the jobs above, so each approved job checks again before it
  // does anything else.
  for (const name of approved) {
    const [checkout, check] = jobs[name]?.steps ?? [];
    assert.match(checkout?.uses ?? '', /^actions\/checkout@/u);
    assert.equal(
      check?.run,
      `bash .github/scripts/check-environment.sh ${jobs[name]?.environment}`,
    );
    assert.equal(jobs[name]?.permissions?.['actions'], 'read');
  }
  assert.equal(jobs['check-approval']?.needs, 'test-signed');
  assert.deepEqual(jobs['publish'].needs, [
    'validate',
    'build',
    'sign',
    'test-signed',
    'check-approval',
  ]);
  assert.equal(jobs['publish'].if, "github.event_name == 'release'");
  for (const [name, job] of Object.entries(jobs)) {
    const text = JSON.stringify(job);
    // The key of the app and the signing key are secrets of the environments with an approval.
    assert.equal(/MAVEN_APP_PRIVATE_KEY/u.test(text), name === 'publish');
    assert.equal(/GPG_SIGNING_KEY/u.test(text), name === 'sign');
    assert.equal(job.permissions?.['attestations'] === 'write', name === 'publish');
    // Nothing that resolves or builds a project may run beside the credentials.
    if (approved.includes(name)) assert.doesNotMatch(text, /gradlew|mvn|consumer\.sh/u);
  }
  // The app gets a token for one repository, after the attestations that its check needs.
  const publishing = jobs['publish'].steps ?? [];
  const attested = publishing.flatMap((step) => step.with?.['subject-path'] ?? []).join('\n');
  for (const name of ['jar', 'module', 'pom', 'asc']) assert.ok(attested.includes(`*.${name}\n`));
  const position = (pattern: RegExp) =>
    publishing.findIndex(({ uses, run }) => pattern.test(uses ?? run ?? ''));
  const app = publishing[position(/create-github-app-token@/u)]?.with;
  assert.equal(app?.['repositories'], 'maven');
  assert.deepEqual(
    Object.entries(app ?? {}).filter(([name]) => name.startsWith('permission-')),
    [
      ['permission-contents', 'write'],
      ['permission-pull-requests', 'write'],
      ['permission-checks', 'read'],
      ['permission-statuses', 'read'],
    ],
  );
  assert.ok(position(/actions\/attest@/u) < position(/publish-maven\.sh/u));
  // The message must fit the workflow that released, but a rejected commit gets no secret.
  assert.equal(
    jobs['notify']?.steps?.[0]?.with?.['ref'],
    "${{ needs.validate.outputs.version && github.sha || 'refs/heads/master' }}",
  );
  const copy = jobs['github-packages'];
  assert.match(copy?.if ?? '', /!cancelled\(\) && needs\.publish\.outputs\.approved == 'true'/u);
  const waiting = Object.keys(jobs).filter((name) =>
    jobs[name]?.needs?.includes('github-packages'),
  );
  assert.deepEqual(waiting, ['notify']);
  assert.doesNotMatch(source, /central|sonatype|google/iu);
});
