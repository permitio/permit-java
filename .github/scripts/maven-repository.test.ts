import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { readFile, rm, writeFile } from 'node:fs/promises';
import { dirname, join } from 'node:path';
import { test } from 'node:test';

import { parseMetadata } from '#ci/maven-metadata.ts';
import { JAR, METADATA, RELEASE, serve, setUp } from '#ci/maven-repository-testing.ts';
import {
  addRelease,
  releasePaths,
  reuseSignatures,
  testedFiles,
  verify,
  writeManifest,
} from '#ci/maven-repository.ts';

const log = () => {};

test('a release adds every file unchanged and lists its version', async (context) => {
  const { directories, published, sign } = await setUp(context);
  const files = await sign(RELEASE);
  assert.equal(files.length, 30);
  await addRelease(directories.repository, RELEASE, files);
  for (const { path, body } of files) assert.deepEqual(await published(path), body);
  const metadata = await published(METADATA);
  assert.deepEqual(parseMetadata(metadata.toString(), RELEASE.artifact).versions, ['2.3.0']);
  for (const name of ['md5', 'sha1', 'sha256', 'sha512']) {
    const checksum = (await published(`${METADATA}.${name}`)).toString();
    assert.equal(checksum, createHash(name).update(metadata).digest('hex'));
  }
});

test('adding the same release again changes nothing, whatever the time', async (context) => {
  const { directories, published, publishVersion, sign } = await setUp(context);
  await publishVersion('2.3.0');
  const before = await published(METADATA);
  const files = await sign(RELEASE);
  await addRelease(directories.repository, RELEASE, files, new Date('2040-01-01'));
  assert.deepEqual(await published(METADATA), before);
});

test('different bytes fail before anything is written', async (context) => {
  const { directories, published, publishVersion, sign } = await setUp(context);
  await publishVersion('2.3.0');
  // A conflict on the last file must also stop the first ones.
  const files = await sign(RELEASE, 'other');
  const last = releasePaths(RELEASE).at(-1) ?? '';
  for (const { path } of files) {
    if (path !== last) await rm(join(directories.repository, path));
  }
  await assert.rejects(addRelease(directories.repository, RELEASE, files), /different bytes/u);
  await assert.rejects(published(JAR), /ENOENT/u);
});

test('releases add to the version list and keep the two artifacts apart', async (context) => {
  const { published, publishVersion } = await setUp(context);
  await publishVersion('2.3.0');
  await publishVersion('3.0.0-rc.1', 'permit-java');
  await publishVersion('3.0.0', 'permit-java');
  await publishVersion('2.3.1');
  const versions = async (artifact: string) => {
    const xml = await published(`io/permit/${artifact}/maven-metadata.xml`);
    return parseMetadata(xml.toString(), artifact).versions;
  };
  assert.deepEqual(await versions('permit-sdk-java'), ['2.3.0', '2.3.1']);
  assert.deepEqual(await versions('permit-java'), ['3.0.0-rc.1', '3.0.0']);
});

test('the signed files must be the ones that were tested', async (context) => {
  const { directories, sign } = await setUp(context);
  await sign(RELEASE);
  const digest = await writeManifest(directories.signed, RELEASE);
  const check = (expected = digest) => testedFiles(directories.signed, RELEASE, expected);
  await check();
  await assert.rejects(check('a'.repeat(64)), /do not match/u);
  await writeFile(join(directories.signed, dirname(JAR), 'extra.jar'), 'extra');
  await assert.rejects(check(), /Unexpected release files: .*extra\.jar/u);
  await assert.rejects(writeManifest(directories.signed, RELEASE), /Unexpected release files/u);
  await rm(join(directories.signed, dirname(JAR), 'extra.jar'));
  await writeFile(join(directories.signed, JAR), 'replaced');
  await assert.rejects(check(), /do not match/u);
  await rm(join(directories.signed, `${JAR}.asc`));
  await assert.rejects(writeManifest(directories.signed, RELEASE), /ENOENT.*\.asc/u);
});

test('a rehearsal can be signed but never published', async (context) => {
  const { directories, published, sign } = await setUp(context);
  const rehearsal = { artifact: 'permit-sdk-java', version: '2.3.0-rehearsal.42' };
  const files = await sign(rehearsal);
  await assert.rejects(addRelease(directories.repository, rehearsal, files), /is not a version/u);
  await assert.rejects(published(METADATA), /ENOENT/u);
});

test('only the signatures of the same published build are reused', async (context) => {
  const { directories, temp, build, publishVersion } = await setUp(context);
  let attempts = 0;
  const reuse = async () => {
    attempts += 1;
    const signed = join(temp, `attempt-${attempts}`);
    await reuseSignatures(RELEASE, { ...directories, signed });
    return readFile(join(signed, `${JAR}.asc`)).catch(() => 'none');
  };
  const files = await build(RELEASE);
  assert.equal(await reuse(), 'none');
  await publishVersion('2.3.0');
  assert.deepEqual(await reuse(), files.find(({ path }) => path === `${JAR}.asc`)?.body);
  await build(RELEASE, 'other');
  await assert.rejects(reuse(), /different bytes/u);
});

test('verification finds each kind of wrong public file', async (context) => {
  const { directories, published, publishVersion, sign } = await setUp(context);
  const baseUrl = await serve(context, directories.repository);
  const files = await sign(RELEASE);
  const check = () => verify(RELEASE, files, { baseUrl, attempts: 1, log });
  await assert.rejects(check(), /answered 404/u);
  await publishVersion('2.3.0');
  const metadata = (await published(METADATA)).toString();
  for (const [name, body, expected] of [
    [JAR, 'other', /different bytes/u],
    [METADATA, metadata.replaceAll('2.3.0', '2.2.9'), /does not list/u],
    [METADATA, metadata.replace(/<release>.*/u, ''), /wrong order/u],
    [`${METADATA}.md5`, 'other', /does not match/u],
  ] as const) {
    const original = await published(name);
    await writeFile(join(directories.repository, name), body);
    await assert.rejects(check(), expected);
    await writeFile(join(directories.repository, name), original);
  }
  await check();
});

test('verification waits for the deployment', async (context) => {
  const { directories, publishVersion, sign } = await setUp(context);
  const baseUrl = await serve(context, directories.repository);
  const files = await sign(RELEASE);
  const lines: string[] = [];
  const record = (line: string) => {
    lines.push(line);
    if (lines.length === 1) void publishVersion('2.3.0');
  };
  await verify(RELEASE, files, { baseUrl, attempts: 200, delayMs: 10, log: record });
  assert.match(lines[0] ?? '', /Attempt 1: .*404/u);
  assert.match(lines.at(-1) ?? '', /serves io\.permit:permit-sdk-java:2\.3\.0/u);
});
