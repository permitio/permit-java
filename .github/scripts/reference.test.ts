import assert from 'node:assert/strict';
import { execFileSync, spawnSync } from 'node:child_process';
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test, type TestContext } from 'node:test';
import { renderMetadata } from '#ci/maven-metadata.ts';
import { parse } from 'yaml';

const FOLDER = 'https://maven.permit.io/io/permit/permit-java';

/** A public repository with the given versions, whose Javadoc JARs hold the given files. */
function repository(context: TestContext, versions: string[], files: string[]) {
  const folder = mkdtempSync(join(tmpdir(), 'java-reference-'));
  context.after(() => rmSync(folder, { recursive: true }));
  const tools = join(folder, 'tools');
  const pages = join(folder, 'pages');
  mkdirSync(tools);
  mkdirSync(join(pages, 'META-INF'), { recursive: true });
  for (const file of files) writeFileSync(join(pages, file), `content of ${file}`);
  execFileSync('zip', ['-qr', join(folder, 'javadoc.jar'), '.'], { cwd: pages });
  const metadata = renderMetadata('permit-java', { versions, lastUpdated: '20270101000000' });
  writeFileSync(join(folder, 'metadata.xml'), metadata);
  const stub = (name: string, body: string) =>
    writeFileSync(join(tools, name), `#!/usr/bin/env bash\nset -euo pipefail\n${body}\n`, {
      mode: 0o700,
    });
  stub(
    'curl',
    `url=\${!#}
echo "$url" >>"$FIXTURE/requests"
while [[ $1 != --output ]]; do shift; done
case $url in
*/maven-metadata.xml) cp "$FIXTURE/metadata.xml" "$2" ;;
*) cp "$FIXTURE/javadoc.jar" "$2" ;;
esac`,
  );
  stub('gh', 'echo "$*" >"$FIXTURE/verified"; exit "$ATTESTATION"');
  const read = (name: string) => readFileSync(join(folder, name), 'utf8');
  return {
    folder,
    read,
    run: (attestation = '0') =>
      spawnSync('bash', [join(import.meta.dirname, 'reference.sh')], {
        encoding: 'utf8',
        env: {
          PATH: `${tools}:${process.env['PATH']}`,
          RUNNER_TEMP: folder,
          FIXTURE: folder,
          ATTESTATION: attestation,
          GITHUB_REPOSITORY: 'example/sdk',
        },
      }),
  };
}

test('the site is the attested Javadoc of the newest final version', (context) => {
  const versions = ['3.0.0', '3.10.0', '3.9.1', '4.0.0-rc.1'];
  const { folder, read, run } = repository(context, versions, [
    'index.html',
    'META-INF/MANIFEST.MF',
  ]);
  const result = run();
  assert.equal(result.status, 0, result.stdout + result.stderr);
  assert.equal(
    read('requests'),
    `${FOLDER}/maven-metadata.xml\n${FOLDER}/3.10.0/permit-java-3.10.0-javadoc.jar\n`,
  );
  const verified = read('verified');
  assert.match(verified, /^attestation verify \S+permit-java-3\.10\.0-javadoc\.jar /u);
  assert.match(verified, /--repo example\/sdk/u);
  assert.match(verified, /--source-ref refs\/tags\/3\.10\.0/u);
  assert.match(verified, /--signer-workflow example\/sdk\/\.github\/workflows\/publish\.yaml/u);
  assert.equal(read('reference/index.html'), 'content of index.html');
  assert.equal(existsSync(join(folder, 'reference/META-INF')), false);
});

test('nothing is unpacked without an attestation', (context) => {
  const { folder, run } = repository(context, ['3.0.0'], ['index.html']);
  assert.notEqual(run('1').status, 0);
  assert.equal(existsSync(join(folder, 'reference')), false);
});

test('a repository without a final version or a JAR without pages has no site', (context) => {
  const candidates = repository(context, ['3.0.0-rc.1'], ['index.html']);
  const refused = candidates.run();
  assert.equal(refused.status, 1);
  assert.match(refused.stdout, /no final version/u);
  assert.equal(candidates.read('requests').trim(), `${FOLDER}/maven-metadata.xml`);
  assert.notEqual(repository(context, ['3.0.0'], ['other.html']).run().status, 0);
});

interface Job {
  needs?: string | string[];
  if?: string;
  uses?: string;
  environment?: { name: string };
  permissions?: Record<string, string>;
  outputs?: Record<string, string>;
  steps?: { uses?: string; run?: string; with?: Record<string, string> }[];
}

interface Workflow {
  on: Record<string, unknown>;
  permissions: Record<string, string>;
  jobs: Record<string, Job>;
}

function workflow(file: string) {
  return parse(readFileSync(`.github/workflows/${file}`, 'utf8')) as Workflow;
}

test('only a published release or a person deploys the site', () => {
  const { on, permissions, jobs } = workflow('reference.yml');
  assert.deepEqual(on, { workflow_call: null, workflow_dispatch: null });
  assert.deepEqual(permissions, {});
  assert.deepEqual(Object.keys(jobs), ['build', 'deploy']);
  assert.deepEqual(jobs['build']?.permissions, {
    attestations: 'read',
    contents: 'read',
    pages: 'read',
  });

  // The job that can write runs no code of this repository.
  const { deploy } = jobs;
  assert.deepEqual(deploy?.permissions, { 'id-token': 'write', pages: 'write' });
  assert.equal(deploy?.environment?.name, 'github-pages');
  assert.equal(deploy?.steps?.length, 1);
  assert.match(deploy?.steps?.[0]?.uses ?? '', /^actions\/deploy-pages@[\da-f]{40}$/u);
  assert.equal(deploy?.steps?.[0]?.with?.['artifact_name'], '${{ needs.build.outputs.artifact }}');
  const upload = jobs['build']?.steps?.at(-1);
  assert.equal(upload?.with?.['name'], jobs['build']?.outputs?.['artifact']);

  const release = workflow('publish.yaml').jobs;
  assert.equal(release['reference']?.uses, './.github/workflows/reference.yml');
  assert.equal(release['reference']?.needs, 'verify');
  assert.equal(release['reference']?.if, '${{ !github.event.release.prerelease }}');
  const others = Object.values(workflow('tests.yml').jobs).map((job) => job.uses);
  assert.ok(!others.includes('./.github/workflows/reference.yml'));
});

test('every pull request builds the Javadoc and fails on a warning', () => {
  const build = workflow('build.yml').jobs['test']?.steps ?? [];
  assert.ok(
    build.some(({ run }) => /gradlew .*--warning-mode fail .*\bjavadoc\b/u.test(run ?? '')),
  );
  const gradle = readFileSync('build.gradle', 'utf8');
  const start = gradle.indexOf("tasks.named('javadoc')");
  const task = gradle.slice(start, gradle.indexOf('\n}', start));
  assert.match(task, /addBooleanOption\('Werror', true\)/u);
  assert.match(task, /addBooleanOption\('Xdoclint:all/u);
});
