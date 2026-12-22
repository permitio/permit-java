import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { readFile, rm, writeFile } from 'node:fs/promises';
import { dirname, join } from 'node:path';
import { test } from 'node:test';

import { Bucket } from '#ci/gcs.ts';
import { parseMetadata } from '#ci/maven-metadata.ts';
import { BUCKET, JAR, METADATA, RELEASE, setUp, stagedJar } from '#ci/maven-repository-testing.ts';
import {
  CACHED,
  fetchSignatures,
  publish,
  releasePaths,
  stage,
  testedFiles,
  UNCACHED,
  verify,
} from '#ci/maven-repository.ts';

const log = () => {};

test('staging uploads every file privately and publishes nothing', async (context) => {
  const { gcs, stageRelease } = await setUp(context);
  const files = await stageRelease(RELEASE);
  assert.equal(files.length, 30);
  const jar = stagedJar(gcs.written);
  assert.match(jar, /^staging\/2\.3\.0\/[0-9a-f]{16}\/io\//u);
  const folder = jar.slice(0, -JAR.length);
  assert.deepEqual(
    gcs.written,
    releasePaths(RELEASE).map((path) => `${folder}${path}`),
  );
  assert.equal(gcs.objects.get(jar)?.cacheControl, 'private, no-store');
  const response = await fetch(`${gcs.endpoint}/${jar}`);
  assert.equal(response.status, 404);
});

test('publishing copies artifacts first, the POM after them and metadata last', async (context) => {
  const { gcs, bucket, stageRelease } = await setUp(context);
  const files = await stageRelease(RELEASE);
  gcs.written.length = 0;
  await publish(bucket, RELEASE, files, { log });
  assert.deepEqual(gcs.written, [
    ...releasePaths(RELEASE),
    METADATA,
    ...['md5', 'sha1', 'sha256', 'sha512'].map((name) => `${METADATA}.${name}`),
  ]);
  assert.ok(gcs.written[29]?.endsWith('.pom'));
  assert.equal(gcs.objects.get(JAR)?.cacheControl, CACHED);
  const metadata = gcs.objects.get(METADATA);
  assert.ok(metadata);
  assert.equal(metadata.cacheControl, UNCACHED);
  assert.equal(
    gcs.objects.get(`${METADATA}.sha1`)?.body.toString(),
    createHash('sha1').update(metadata.body).digest('hex'),
  );
  await verify(RELEASE, files, { baseUrl: gcs.endpoint, attempts: 1, log });
});

test('a rerun with identical bytes writes nothing', async (context) => {
  const { gcs, bucket, stageRelease } = await setUp(context);
  await publish(bucket, RELEASE, await stageRelease(RELEASE), { log });
  gcs.written.length = 0;
  await publish(bucket, RELEASE, await stageRelease(RELEASE), { log });
  assert.deepEqual(gcs.written, []);
});

test('a rerun finishes a partial publish', async (context) => {
  const { gcs, bucket, stageRelease } = await setUp(context);
  const files = await stageRelease(RELEASE);
  gcs.beforeWrite = (name) => (name === JAR ? 400 : 0);
  await assert.rejects(publish(bucket, RELEASE, files, { log }), /answered 400/u);
  assert.equal(gcs.objects.has(METADATA), false);
  gcs.beforeWrite = () => 0;
  gcs.written.length = 0;
  await publish(bucket, RELEASE, files, { log });
  assert.equal(gcs.written[0], JAR);
  await verify(RELEASE, files, { baseUrl: gcs.endpoint, attempts: 1, log });
});

test('different bytes fail before anything is written', async (context) => {
  const { gcs, bucket, stageRelease } = await setUp(context);
  const files = await stageRelease(RELEASE);
  // A conflict on the last file must also stop the first ones.
  gcs.put(releasePaths(RELEASE).at(-1) ?? '', 'other');
  gcs.written.length = 0;
  await assert.rejects(publish(bucket, RELEASE, files, { log }), /different bytes/u);
  await assert.rejects(stageRelease(RELEASE), /different bytes/u);
  assert.deepEqual(gcs.written, []);
});

test('another build is staged beside the first until one is published', async (context) => {
  const { gcs, bucket, stageRelease } = await setUp(context);
  await stageRelease(RELEASE, 'first');
  const second = await stageRelease(RELEASE, 'second');
  assert.equal(new Set(gcs.written.map((name) => name.split('/')[2])).size, 2);
  await publish(bucket, RELEASE, second, { log });
  await verify(RELEASE, second, { baseUrl: gcs.endpoint, attempts: 1, log });
  await assert.rejects(stageRelease(RELEASE, 'first'), /different bytes/u);
});

test('a file created by a concurrent run passes only with identical bytes', async (context) => {
  for (const same of [true, false]) {
    const { gcs, bucket, stageRelease } = await setUp(context);
    const files = await stageRelease(RELEASE);
    const body = files.find(({ path }) => path === JAR)?.body ?? '';
    gcs.beforeWrite = (name) => {
      if (name === JAR) gcs.put(JAR, same ? body : 'other', CACHED);
      return 0;
    };
    const result = publish(bucket, RELEASE, files, { log });
    await (same ? result : assert.rejects(result, /different bytes/u));
    assert.equal(gcs.objects.has(METADATA), same);
  }
});

test('temporary failures and lost answers are retried', async (context) => {
  const { gcs, bucket, stageRelease } = await setUp(context);
  const failed = new Set<string>();
  const once = (name: string) => {
    if (failed.has(name)) return 0;
    failed.add(name);
    return 503;
  };
  gcs.beforeWrite = once;
  const files = await stageRelease(RELEASE);
  gcs.beforeWrite = () => 0;
  failed.clear();
  gcs.afterWrite = once;
  await publish(bucket, RELEASE, files, { log });
  await verify(RELEASE, files, { baseUrl: gcs.endpoint, attempts: 1, log });
});

test('lasting failures and denied writes stop with the reason', async (context) => {
  const { gcs, bucket, sign, stageRelease, directories } = await setUp(context);
  await sign(RELEASE);
  gcs.beforeWrite = () => 503;
  await assert.rejects(stage(bucket, RELEASE, directories, log), /failed 5 times.*503/u);
  gcs.beforeWrite = () => 403;
  await assert.rejects(stage(bucket, RELEASE, directories, log), /refused to create.*denied/u);
  gcs.beforeWrite = () => 0;
  const files = await stageRelease(RELEASE);
  gcs.beforeWrite = (name) => (name === JAR ? 403 : 0);
  await assert.rejects(publish(bucket, RELEASE, files, { log }), /refused to create.*denied/u);
  gcs.beforeWrite = (name) => (name.startsWith(METADATA) ? 403 : 0);
  await assert.rejects(publish(bucket, RELEASE, files, { log }), /denied the update/u);
  const stranger = new Bucket({ name: BUCKET, token: 'wrong', endpoint: gcs.endpoint });
  await assert.rejects(stranger.read(JAR), /answered 401.*storage\.objects\.get/u);
});

test('releases add to the version list and keep the two artifacts apart', async (context) => {
  const { gcs, publishVersion } = await setUp(context);
  await publishVersion('2.3.0');
  await publishVersion('3.0.0-rc.1', 'permit-java');
  await publishVersion('3.0.0', 'permit-java');
  await publishVersion('2.3.1');
  const versions = (artifact: string) => {
    const xml = gcs.objects.get(`io/permit/${artifact}/maven-metadata.xml`)?.body.toString();
    return parseMetadata(xml ?? '', artifact).versions;
  };
  assert.deepEqual(versions('permit-sdk-java'), ['2.3.0', '2.3.1']);
  assert.deepEqual(versions('permit-java'), ['3.0.0-rc.1', '3.0.0']);
});

for (const target of [METADATA, `${METADATA}.sha256`]) {
  test(`a concurrent release while writing ${target} loses no version`, async (context) => {
    const { gcs, bucket, stageRelease, publishVersion } = await setUp(context);
    const files = await stageRelease(RELEASE);
    let raced = false;
    const other = { artifact: 'permit-sdk-java', version: '2.3.1' };
    const otherFiles = await stageRelease(other);
    // The other release runs in full after this one has read the metadata it will replace.
    const { write } = bucket;
    bucket.write = async (...args) => {
      if (args[0] === target && !raced) {
        raced = true;
        await publish(bucket, other, otherFiles, { log });
      }
      return write.apply(bucket, args);
    };
    await publish(bucket, RELEASE, files, { log });
    bucket.write = write;
    assert.ok(raced);
    await verify(RELEASE, files, { baseUrl: gcs.endpoint, attempts: 1, log });
    await verify(other, otherFiles, { baseUrl: gcs.endpoint, attempts: 1, log });
    await publishVersion('2.3.2');
  });
}

test('checksums always match metadata that another release changed in between', async (context) => {
  const { gcs, bucket, stageRelease } = await setUp(context);
  const files = await stageRelease(RELEASE);
  const other = { artifact: 'permit-sdk-java', version: '2.3.1' };
  const otherFiles = await stageRelease(other);
  // The other release finishes just before this one looks up the last checksum to replace.
  const { read } = bucket;
  bucket.read = async (name) => {
    if (name === `${METADATA}.sha512`) {
      bucket.read = read;
      await publish(bucket, other, otherFiles, { log });
    }
    return read.call(bucket, name);
  };
  await publish(bucket, RELEASE, files, { log });
  await verify(RELEASE, files, { baseUrl: gcs.endpoint, attempts: 1, log });
  await verify(other, otherFiles, { baseUrl: gcs.endpoint, attempts: 1, log });
});

test('the staged files must be the ones that were tested', async (context) => {
  const { gcs, bucket, directories, stageRelease, sign } = await setUp(context);
  await sign(RELEASE);
  const digest = await stage(bucket, RELEASE, directories, log);
  const files = await testedFiles(directories.staged, RELEASE, digest);
  await assert.rejects(testedFiles(directories.staged, RELEASE, 'a'.repeat(64)), /do not match/u);
  await writeFile(join(directories.staged, JAR), 'replaced');
  await assert.rejects(testedFiles(directories.staged, RELEASE, digest), /do not match/u);
  await writeFile(join(directories.staged, dirname(JAR), 'extra.jar'), 'extra');
  await assert.rejects(testedFiles(directories.staged, RELEASE, digest), /Unexpected/u);

  const jar = stagedJar(gcs.written);
  gcs.put(jar, 'replaced');
  await assert.rejects(publish(bucket, RELEASE, files, { log }), /different bytes/u);
  gcs.objects.delete(jar);
  await assert.rejects(publish(bucket, RELEASE, files, { log }), /Rerun the stage job/u);
  assert.equal(gcs.objects.has(JAR), false);
  await rm(join(directories.staged, dirname(JAR), 'extra.jar'));
  await publish(bucket, RELEASE, await stageRelease(RELEASE), { log });
});

test('a rehearsal can be staged but never published', async (context) => {
  const { gcs, bucket, stageRelease } = await setUp(context);
  const rehearsal = { artifact: 'permit-sdk-java', version: '2.3.0-rehearsal.42' };
  const files = await stageRelease(rehearsal);
  await assert.rejects(publish(bucket, rehearsal, files, { log }), /is not a version/u);
  assert.ok(gcs.written.every((name) => name.startsWith('staging/2.3.0-rehearsal.42/')));
});

test('signatures of the same build are reused, also after staging expired', async (context) => {
  const { gcs, bucket, directories, temp, build, stageRelease } = await setUp(context);
  let attempts = 0;
  const fetchAgain = async () => {
    attempts += 1;
    const signed = join(temp, `attempt-${attempts}`);
    await fetchSignatures(bucket, RELEASE, { candidate: directories.candidate, signed });
    return readFile(join(signed, `${JAR}.asc`)).catch(() => 'none');
  };
  await build(RELEASE);
  assert.equal(await fetchAgain(), 'none');
  const files = await stageRelease(RELEASE);
  const signature = files.find(({ path }) => path === `${JAR}.asc`)?.body;
  assert.deepEqual(await fetchAgain(), signature);
  await build(RELEASE, 'other');
  assert.equal(await fetchAgain(), 'none');
  await publish(bucket, RELEASE, files, { log });
  await assert.rejects(fetchAgain(), /different bytes/u);
  await build(RELEASE);
  for (const name of gcs.objects.keys()) {
    if (name.startsWith('staging/')) gcs.objects.delete(name);
  }
  assert.deepEqual(await fetchAgain(), signature);
});

test('verification finds each kind of wrong public file', async (context) => {
  const { gcs, bucket, stageRelease } = await setUp(context);
  const files = await stageRelease(RELEASE);
  const check = () => verify(RELEASE, files, { baseUrl: gcs.endpoint, attempts: 1, log });
  await assert.rejects(check(), /answered 404/u);
  await publish(bucket, RELEASE, files, { log });
  const metadata = gcs.objects.get(METADATA);
  assert.ok(metadata);
  for (const [name, body, cacheControl, expected] of [
    [JAR, 'other', CACHED, /different bytes/u],
    [METADATA, metadata.body.toString().replaceAll('2.3.0', '2.2.9'), UNCACHED, /does not list/u],
    [METADATA, metadata.body.toString().replace(/<release>.*/u, ''), UNCACHED, /wrong order/u],
    [`${METADATA}.md5`, 'other', UNCACHED, /does not match/u],
  ] as const) {
    const original = gcs.objects.get(name);
    assert.ok(original);
    gcs.put(name, body, cacheControl);
    await assert.rejects(check(), expected);
    gcs.objects.set(name, original);
  }
  await check();
});

test('verification waits for caches', async (context) => {
  const { gcs, bucket, stageRelease } = await setUp(context);
  const files = await stageRelease(RELEASE);
  const lines: string[] = [];
  const record = (line: string) => {
    lines.push(line);
    if (lines.length === 1) void publish(bucket, RELEASE, files, { log });
  };
  await verify(RELEASE, files, {
    baseUrl: gcs.endpoint,
    attempts: 200,
    delayMs: 10,
    log: record,
  });
  assert.match(lines[0] ?? '', /Attempt 1: .*404/u);
  assert.match(lines.at(-1) ?? '', /serves io\.permit:permit-sdk-java:2\.3\.0/u);
});
