// Prepare a signed release, add it to a checkout of permitio/maven and check what is served.
// Published files never change. Only maven-metadata.xml and its checksums are replaced.
import { createHash } from 'node:crypto';
import { appendFile, copyFile, mkdir, readdir, readFile, writeFile } from 'node:fs/promises';
import { basename, dirname, join } from 'node:path';
import { setTimeout as delay } from 'node:timers/promises';

import {
  mergeMetadata,
  parseMetadata,
  renderMetadata,
  requirePublishable,
} from '#ci/maven-metadata.ts';

export const PUBLIC_URL = 'https://maven.permit.io';
const BUILT = ['.jar', '-sources.jar', '-javadoc.jar', '.module', '.pom'] as const;
const CHECKSUMS = ['md5', 'sha1', 'sha256', 'sha512'] as const;
const MANIFEST = 'SHA256SUMS';

export interface Release {
  readonly artifact: string;
  readonly version: string;
}

interface File {
  readonly path: string;
  readonly body: Buffer;
}

export type Log = (line: string) => void;

function hash(algorithm: string, body: Buffer | string): string {
  return createHash(algorithm).update(body).digest('hex');
}

function artifactPath({ artifact }: Release): string {
  return `io/permit/${artifact}`;
}

/** Every file of a version. */
export function releasePaths(release: Release): string[] {
  const { artifact, version } = release;
  const stem = `${artifactPath(release)}/${version}/${artifact}-${version}`;
  return BUILT.flatMap((suffix) =>
    [...CHECKSUMS.map((name) => `.${name}`), '.asc', ''].map((end) => `${stem}${suffix}${end}`),
  );
}

function requireSame(name: string, existing: Buffer, expected: Buffer): void {
  if (!existing.equals(expected)) {
    throw new Error(`${name} already exists with different bytes. Use a new version.`);
  }
}

/** Read a file, or return undefined if it does not exist. */
async function readExisting(path: string): Promise<Buffer | undefined> {
  try {
    return await readFile(path);
  } catch (error) {
    if (error instanceof Error && 'code' in error && error.code === 'ENOENT') return undefined;
    throw error;
  }
}

function manifestOf(files: readonly File[]): string {
  return files.map(({ path, body }) => `${hash('sha256', body)}  ${path}\n`).join('');
}

/** Read exactly the files of the release from a directory. */
async function localFiles(directory: string, release: Release): Promise<File[]> {
  const paths = releasePaths(release);
  const folder = dirname(paths[0] ?? '');
  const found = (await readdir(join(directory, folder))).map((name) => `${folder}/${name}`);
  const unexpected = found.filter((path) => !paths.includes(path));
  if (unexpected.length > 0) throw new Error(`Unexpected release files: ${unexpected.join(', ')}.`);
  return Promise.all(
    paths.map(async (path) => ({ path, body: await readFile(join(directory, path)) })),
  );
}

/** Read the unsigned files of the build job, which are all in one folder. */
async function builtFiles(directory: string, release: Release): Promise<File[]> {
  const paths = releasePaths(release).filter((path) =>
    BUILT.some((suffix) => path.endsWith(`-${release.version}${suffix}`)),
  );
  return Promise.all(
    paths.map(async (path) => ({ path, body: await readFile(join(directory, basename(path))) })),
  );
}

/** Reuse the signatures of a published version, since signing again gives different bytes. */
export async function reuseSignatures(
  release: Release,
  directories: { candidate: string; repository: string; signed: string },
): Promise<void> {
  for (const { path, body } of await builtFiles(directories.candidate, release)) {
    const published = await readExisting(join(directories.repository, path));
    if (published) {
      requireSame(path, published, body);
      const signature = join(directories.signed, `${path}.asc`);
      await mkdir(dirname(signature), { recursive: true });
      await copyFile(join(directories.repository, `${path}.asc`), signature);
    }
  }
}

/**
 * List the signed files in a manifest.
 * @returns the SHA-256 of the manifest.
 */
export async function writeManifest(directory: string, release: Release): Promise<string> {
  const manifest = manifestOf(await localFiles(directory, release));
  await writeFile(join(directory, MANIFEST), manifest);
  return hash('sha256', manifest);
}

/** Check the files that were tested against the digest that the sign job reported. */
export async function testedFiles(
  directory: string,
  release: Release,
  digest: string,
): Promise<File[]> {
  const manifest = await readFile(join(directory, MANIFEST), 'utf8');
  const files = await localFiles(directory, release);
  if (hash('sha256', manifest) !== digest || manifest !== manifestOf(files)) {
    throw new Error('The files do not match the signed release that was tested.');
  }
  return files;
}

/** Add the tested files to a checkout and list the version in the metadata. */
export async function addRelease(
  repository: string,
  release: Release,
  files: readonly File[],
  now = new Date(),
): Promise<void> {
  requirePublishable(release.version);
  for (const { path, body } of files) {
    const published = await readExisting(join(repository, path));
    if (published) requireSame(path, published, body);
  }
  for (const { path, body } of files) {
    await mkdir(dirname(join(repository, path)), { recursive: true });
    await writeFile(join(repository, path), body);
  }
  const metadata = join(repository, artifactPath(release), 'maven-metadata.xml');
  const current = (await readExisting(metadata))?.toString();
  const merged = mergeMetadata(current, release.artifact, release.version, now);
  await writeFile(metadata, merged);
  for (const name of CHECKSUMS) await writeFile(`${metadata}.${name}`, hash(name, merged));
}

async function download(url: string): Promise<Response> {
  return fetch(url, { redirect: 'error', signal: AbortSignal.timeout(60_000) });
}

async function checkPublic(baseUrl: string, release: Release, files: readonly File[]) {
  for (const { path, body } of files) {
    const response = await download(`${baseUrl}/${path}`);
    if (!response.ok) throw new Error(`${path} answered ${response.status}.`);
    requireSame(path, Buffer.from(await response.arrayBuffer()), body);
  }
  const path = `${artifactPath(release)}/maven-metadata.xml`;
  const response = await download(`${baseUrl}/${path}`);
  if (!response.ok) throw new Error(`${path} answered ${response.status}.`);
  const xml = await response.text();
  const metadata = parseMetadata(xml, release.artifact);
  if (!metadata.versions.includes(release.version)) {
    throw new Error(`${path} does not list ${release.version} yet.`);
  }
  if (renderMetadata(release.artifact, metadata) !== xml) {
    throw new Error(`${path} has a wrong order, latest or release.`);
  }
  for (const name of CHECKSUMS) {
    const checksum = await download(`${baseUrl}/${path}.${name}`);
    if (!checksum.ok || (await checksum.text()) !== hash(name, xml)) {
      throw new Error(`${path}.${name} does not match the metadata yet.`);
    }
  }
}

/**
 * Compare the public repository with the tested files. The deployment takes a few minutes, and
 * GitHub Pages lets caches keep the old version list for 10 more.
 */
export async function verify(
  release: Release,
  files: readonly File[],
  {
    baseUrl = PUBLIC_URL,
    attempts = 50,
    delayMs = 30_000,
    log,
  }: { baseUrl?: string; attempts?: number; delayMs?: number; log: Log },
): Promise<void> {
  for (let attempt = 1; ; attempt += 1) {
    try {
      await checkPublic(baseUrl, release, files);
      log(`${baseUrl} serves io.permit:${release.artifact}:${release.version}`);
      return;
    } catch (error) {
      if (attempt === attempts) throw error;
      log(`Attempt ${attempt}: ${error instanceof Error ? error.message : String(error)}`);
      await delay(delayMs);
    }
  }
}

function setting(name: string): string {
  const value = process.env[name];
  if (!value) throw new Error(`Set ${name}.`);
  return value;
}

function print(line: string): void {
  console.log(line);
}

async function main(command: string | undefined): Promise<void> {
  const release = { artifact: setting('ARTIFACT_ID'), version: setting('RELEASE_VERSION') };
  const temp = setting('RUNNER_TEMP');
  const signed = join(temp, 'signed');
  // clone-maven.sh puts the checkout here. GitHub Pages serves its public folder.
  const repository = join(temp, 'maven/public');
  const tested = () => testedFiles(signed, release, setting('SIGNED_DIGEST'));
  switch (command) {
    case 'signatures': {
      await reuseSignatures(release, { candidate: join(temp, 'candidate'), repository, signed });
      break;
    }
    case 'manifest': {
      const digest = await writeManifest(signed, release);
      await appendFile(setting('GITHUB_OUTPUT'), `digest=${digest}\n`);
      break;
    }
    case 'add': {
      await addRelease(repository, release, await tested());
      break;
    }
    case 'verify': {
      await verify(release, await tested(), { log: print });
      break;
    }
    default: {
      throw new Error('Usage: maven-repository.ts signatures|manifest|add|verify');
    }
  }
}

if (import.meta.main) {
  try {
    await main(process.argv[2]);
  } catch (error) {
    console.log(`::error::${error instanceof Error ? error.message : String(error)}`);
    process.exitCode = 1;
  }
}
