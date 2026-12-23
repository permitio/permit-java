// What the tests of the Maven repository share: signed files, a checkout and a web server.
import { copyFile, mkdir, mkdtemp, readFile, rm, writeFile } from 'node:fs/promises';
import { createServer } from 'node:http';
import type { AddressInfo } from 'node:net';
import { tmpdir } from 'node:os';
import { basename, dirname, join } from 'node:path';
import type { TestContext } from 'node:test';

import {
  addRelease,
  type Release,
  releasePaths,
  testedFiles,
  writeManifest,
} from '#ci/maven-repository.ts';

export const JAR = 'io/permit/permit-sdk-java/2.3.0/permit-sdk-java-2.3.0.jar';
export const METADATA = 'io/permit/permit-sdk-java/maven-metadata.xml';
export const RELEASE: Release = { artifact: 'permit-sdk-java', version: '2.3.0' };

/** Start with an empty repository and return the steps that fill it. */
export async function setUp(context: TestContext) {
  const temp = await mkdtemp(join(tmpdir(), 'maven-repository-'));
  context.after(() => rm(temp, { recursive: true }));
  const directories = {
    candidate: join(temp, 'candidate'),
    repository: join(temp, 'maven/public'),
    signed: join(temp, 'signed'),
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
    const digest = await writeManifest(directories.signed, release);
    return testedFiles(directories.signed, release, digest);
  }
  async function build(release: Release, name?: string) {
    const files = await sign(release, name);
    await mkdir(directories.candidate, { recursive: true });
    for (const { path } of files) {
      await copyFile(join(directories.signed, path), join(directories.candidate, basename(path)));
    }
    return files;
  }
  async function publishVersion(version: string, artifact = RELEASE.artifact) {
    const release = { artifact, version };
    await addRelease(directories.repository, release, await sign(release));
  }
  const published = (path: string) => readFile(join(directories.repository, path));
  return { temp, directories, sign, build, publishVersion, published };
}

/** Serve a folder as GitHub Pages does. */
export async function serve(context: TestContext, folder: string): Promise<string> {
  const server = createServer(async (request, response) => {
    try {
      response.end(await readFile(join(folder, request.url ?? '')));
    } catch {
      response.writeHead(404).end();
    }
  });
  await new Promise<void>((resolve) => {
    server.listen(0, '127.0.0.1', resolve);
  });
  context.after(() => server.close());
  return `http://127.0.0.1:${(server.address() as AddressInfo).port}`;
}
