import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { readFile } from 'node:fs/promises';
import { join } from 'node:path';
import { text } from 'node:stream/consumers';
import { test } from 'node:test';

import { TOKEN } from '#ci/fake-gcs.ts';
import { BUCKET, METADATA, RELEASE, setUp } from '#ci/maven-repository-testing.ts';

test('the command stages, publishes and reports errors without the token', async (context) => {
  const { gcs, temp, build } = await setUp(context);
  await build(RELEASE);
  const output = join(temp, 'output');
  const run = async (command: string, env: Record<string, string> = {}) => {
    const child = spawn(
      process.execPath,
      [join(import.meta.dirname, 'maven-repository.ts'), command],
      {
        env: {
          PATH: process.env['PATH'],
          ARTIFACT_ID: RELEASE.artifact,
          RELEASE_VERSION: RELEASE.version,
          RUNNER_TEMP: temp,
          GITHUB_OUTPUT: output,
          MAVEN_REPO_BUCKET: BUCKET,
          GCS_TOKEN: TOKEN,
          GCS_ENDPOINT: gcs.endpoint,
          ...env,
        },
      },
    );
    const [stdout, stderr, status] = await Promise.all([
      text(child.stdout),
      text(child.stderr),
      new Promise((resolve) => {
        child.on('close', resolve);
      }),
    ]);
    assert.ok(!`${stdout}${stderr}`.includes(TOKEN));
    return { status, stdout };
  };
  assert.equal((await run('signatures')).status, 0);
  assert.equal((await run('stage')).status, 0);
  const digest = /^digest=([0-9a-f]{64})\n$/u.exec(await readFile(output, 'utf8'))?.[1];
  assert.ok(digest);
  const refused = await run('publish', { STAGED_DIGEST: 'a'.repeat(64) });
  assert.equal(refused.status, 1);
  assert.match(refused.stdout, /^::error::The files do not match/mu);
  assert.equal((await run('publish', { STAGED_DIGEST: digest })).status, 0);
  assert.ok(gcs.objects.has(METADATA));
  assert.equal((await run('publish', { MAVEN_REPO_BUCKET: '' })).status, 1);
  assert.equal((await run('unknown')).status, 1);
});
