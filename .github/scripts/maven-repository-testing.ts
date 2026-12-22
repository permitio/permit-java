// What the tests of maven-repository.ts share: an empty repository and signed files.
import { copyFile, mkdir, mkdtemp, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { basename, dirname, join } from 'node:path';
import type { TestContext } from 'node:test';

import { startFakeGcs, TOKEN } from '#ci/fake-gcs.ts';
import { Bucket } from '#ci/gcs.ts';
import { publish, type Release, releasePaths, stage, testedFiles } from '#ci/maven-repository.ts';

export const BUCKET = 'fixture-bucket';
export const JAR = 'io/permit/permit-sdk-java/2.3.0/permit-sdk-java-2.3.0.jar';
export const METADATA = 'io/permit/permit-sdk-java/maven-metadata.xml';
const log = () => {};

export const RELEASE: Release = { artifact: 'permit-sdk-java', version: '2.3.0' };

/** The path that the first staged copy of the JAR has. */
export function stagedJar(names: Iterable<string>): string {
  return [...names].find((name) => name.startsWith('staging/') && name.endsWith(`/${JAR}`)) ?? '';
}

/** Start an empty repository and return the steps that fill it. */
export async function setUp(context: TestContext) {
  const gcs = await startFakeGcs(BUCKET);
  const temp = await mkdtemp(join(tmpdir(), 'maven-repository-'));
  context.after(async () => {
    await gcs.close();
    await rm(temp, { recursive: true });
  });
  const bucket = new Bucket({
    name: BUCKET,
    token: TOKEN,
    endpoint: gcs.endpoint,
    retryDelayMs: 0,
  });
  const directories = {
    signed: join(temp, 'signed'),
    staged: join(temp, 'staged'),
    candidate: join(temp, 'candidate'),
  };

  async function sign(release: Release, name = 'build') {
    for (const path of releasePaths(release)) {
      const file = join(directories.signed, path);
      await mkdir(dirname(file), { recursive: true });
      // Bytes that are not valid UTF-8 show that nothing treats a JAR as text.
      await writeFile(
        file,
        Buffer.concat([Buffer.from([255, 0, 13, 10]), Buffer.from(`${path} ${name}`)]),
      );
    }
  }
  async function build(release: Release, name?: string) {
    await sign(release, name);
    await mkdir(directories.candidate, { recursive: true });
    for (const path of releasePaths(release)) {
      const file = join(directories.candidate, basename(path));
      await copyFile(join(directories.signed, path), file);
    }
  }
  async function stageRelease(release: Release, name?: string) {
    await sign(release, name);
    const digest = await stage(bucket, release, directories, log);
    return testedFiles(directories.staged, release, digest);
  }
  async function publishVersion(version: string, artifact = 'permit-sdk-java') {
    const target = { artifact, version };
    await publish(bucket, target, await stageRelease(target), { log });
  }
  return { gcs, temp, bucket, directories, sign, build, stageRelease, publishVersion };
}
