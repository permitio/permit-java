// Stage a signed release in our Maven repository, publish it and check what is served.
// Published files never change. Only maven-metadata.xml and its checksums are replaced.
import { createHash } from 'node:crypto';
import { appendFile, mkdir, readdir, readFile, writeFile } from 'node:fs/promises';
import { basename, dirname, join } from 'node:path';
import { setTimeout as delay } from 'node:timers/promises';

import { Bucket, type Headers, type StoredObject } from '#ci/gcs.ts';
import {
  mergeMetadata,
  parseMetadata,
  renderMetadata,
  requirePublishable,
} from '#ci/maven-metadata.ts';

export const PUBLIC_URL = 'https://maven.permit.io';
// Files of a version never change. The version list must always be current.
// The load balancer has the same rules and ignores the header of cached files.
export const CACHED = 'public, max-age=86400';
export const UNCACHED = 'no-cache';
const STAGING = 'private, no-store';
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

/** Every file of a version. The POM is last because build tools ask for it first. */
export function releasePaths(release: Release): string[] {
  const { artifact, version } = release;
  const stem = `${artifactPath(release)}/${version}/${artifact}-${version}`;
  return BUILT.flatMap((suffix) =>
    [...CHECKSUMS.map((name) => `.${name}`), '.asc', ''].map((end) => `${stem}${suffix}${end}`),
  );
}

/**
 * Name the staging folder of one build. Staged files cannot be replaced, so another build of
 * the same version needs another folder.
 */
function stagingFolder(release: Release, files: readonly File[]): string {
  const { artifact, version } = release;
  const hashes = BUILT.map((suffix) => {
    const file = files.find(({ path }) => path.endsWith(`/${artifact}-${version}${suffix}`));
    if (!file) throw new Error(`The release has no ${suffix} file.`);
    return hash('sha256', file.body);
  });
  return `staging/${version}/${hash('sha256', hashes.join('\n')).slice(0, 16)}`;
}

function headers(path: string, cacheControl: string): Headers {
  const types: Record<string, string> = {
    jar: 'application/java-archive',
    module: 'application/json',
    pom: 'application/xml',
    xml: 'application/xml',
  };
  const extension = path.slice(path.lastIndexOf('.') + 1);
  return { cacheControl, contentType: types[extension] ?? 'text/plain; charset=utf-8' };
}

function requireSame(name: string, existing: Buffer, expected: Buffer): void {
  if (!existing.equals(expected)) {
    throw new Error(`${name} already exists with different bytes. Use a new version.`);
  }
}

async function requireUnpublishedOrSame(bucket: Bucket, files: readonly File[]): Promise<void> {
  for (const { path, body } of files) {
    const published = await bucket.read(path);
    if (published) requireSame(path, published.body, body);
  }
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

/** Reuse signatures of an earlier attempt, since signing again gives different bytes. */
export async function fetchSignatures(
  bucket: Bucket,
  release: Release,
  directories: { candidate: string; signed: string },
): Promise<void> {
  const files = await builtFiles(directories.candidate, release);
  await requireUnpublishedOrSame(bucket, files);
  const folder = stagingFolder(release, files);
  for (const { path } of files) {
    const name = `${path}.asc`;
    const signature = (await bucket.read(name)) ?? (await bucket.read(`${folder}/${name}`));
    if (signature) {
      await mkdir(dirname(join(directories.signed, name)), { recursive: true });
      await writeFile(join(directories.signed, name), signature.body);
    }
  }
}

/**
 * Upload the signed files to staging, then save the bytes that Cloud Storage returns.
 * @returns the SHA-256 of the manifest that lists those bytes.
 */
export async function stage(
  bucket: Bucket,
  release: Release,
  directories: { signed: string; staged: string },
  log: Log,
): Promise<string> {
  const files = await localFiles(directories.signed, release);
  await requireUnpublishedOrSame(bucket, files);
  const folder = stagingFolder(release, files);
  const lines: string[] = [];
  for (const { path, body } of files) {
    const name = `${folder}/${path}`;
    let result = 'unchanged';
    if (!(await bucket.read(name))) {
      result = await bucket.write(name, body, headers(path, STAGING), '0');
    }
    const stored = await bucket.read(name);
    if (!stored) throw new Error(`Cloud Storage refused to create ${name} (${result}).`);
    requireSame(name, stored.body, body);
    log(`${name}: ${result}`);
    await mkdir(dirname(join(directories.staged, path)), { recursive: true });
    await writeFile(join(directories.staged, path), stored.body);
    lines.push(`${hash('sha256', stored.body)}  ${path}\n`);
  }
  const manifest = lines.join('');
  await writeFile(join(directories.staged, MANIFEST), manifest);
  return hash('sha256', manifest);
}

/** Check the files that were tested against the digest that the stage job reported. */
export async function testedFiles(
  directory: string,
  release: Release,
  digest: string,
): Promise<File[]> {
  const manifest = await readFile(join(directory, MANIFEST), 'utf8');
  const files = await localFiles(directory, release);
  const expected = files.map(({ path, body }) => `${hash('sha256', body)}  ${path}\n`).join('');
  if (hash('sha256', manifest) !== digest || manifest !== expected) {
    throw new Error('The files do not match the staged release that was tested.');
  }
  return files;
}

async function publishMetadata(
  bucket: Bucket,
  release: Release,
  now: () => Date,
  log: Log,
): Promise<void> {
  const path = `${artifactPath(release)}/maven-metadata.xml`;
  const { artifact, version } = release;
  /** @returns false when another release changed the object first. */
  async function replace(name: string, body: string, current?: StoredObject): Promise<boolean> {
    if (current?.body.toString() === body) return true;
    const generation = current?.generation ?? '0';
    const result = await bucket.write(name, Buffer.from(body), headers(name, UNCACHED), generation);
    if (result === 'denied') throw new Error(`Cloud Storage denied the update of ${name}.`);
    log(`${name}: ${result}`);
    return result === 'written';
  }
  for (let attempt = 0; attempt < 10; attempt += 1) {
    const current = await bucket.read(path);
    const merged = mergeMetadata(current?.body.toString(), artifact, version, now());
    let complete = await replace(path, merged, current);
    for (const name of complete ? CHECKSUMS : []) {
      const checksum = `${path}.${name}`;
      const written = await replace(checksum, hash(name, merged), await bucket.read(checksum));
      complete &&= written;
    }
    // Another release may have changed the metadata while its checksums were written.
    if (complete && (await bucket.read(path))?.body.toString() === merged) return;
  }
  throw new Error('The metadata kept changing. Rerun this job when no other release is running.');
}

/** Copy the tested files to the public path, then list the version in the metadata. */
export async function publish(
  bucket: Bucket,
  release: Release,
  files: readonly File[],
  { log, now = () => new Date() }: { log: Log; now?: () => Date },
): Promise<void> {
  requirePublishable(release.version);
  const folder = stagingFolder(release, files);
  const missing: { path: string; body: Buffer; generation: string }[] = [];
  for (const { path, body } of files) {
    const published = await bucket.read(path);
    if (published) {
      requireSame(path, published.body, body);
      log(`${path}: unchanged`);
      continue;
    }
    const staged = await bucket.read(`${folder}/${path}`);
    if (!staged) throw new Error(`${folder}/${path} is missing. Rerun the stage job.`);
    requireSame(`${folder}/${path}`, staged.body, body);
    missing.push({ path, body, generation: staged.generation });
  }
  for (const { path, body, generation } of missing) {
    const source = `${folder}/${path}`;
    const result = await bucket.copy(source, generation, path, headers(path, CACHED));
    log(`${path}: ${result}`);
    if (result !== 'written') {
      const published = await bucket.read(path);
      if (!published) throw new Error(`Cloud Storage refused to create ${path} (${result}).`);
      requireSame(path, published.body, body);
    }
  }
  await publishMetadata(bucket, release, now, log);
}

async function download(url: string): Promise<Response> {
  return fetch(url, { redirect: 'error', signal: AbortSignal.timeout(60_000) });
}

async function checkPublic(baseUrl: string, release: Release, files: readonly File[]) {
  const folder = stagingFolder(release, files);
  for (const { path, body } of files) {
    const response = await download(`${baseUrl}/${path}`);
    if (!response.ok) throw new Error(`${path} answered ${response.status}.`);
    requireSame(path, Buffer.from(await response.arrayBuffer()), body);
    const staged = await download(`${baseUrl}/${folder}/${path}`);
    await staged.body?.cancel();
    if (staged.ok) throw new Error(`${folder}/${path} is public.`);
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

/** Compare the public repository with the tested files. Caches may need a few minutes. */
export async function verify(
  release: Release,
  files: readonly File[],
  {
    baseUrl = PUBLIC_URL,
    attempts = 20,
    delayMs = 15_000,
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
  const staged = join(temp, 'staged');
  const bucket = () =>
    new Bucket({
      name: setting('MAVEN_REPO_BUCKET'),
      token: setting('GCS_TOKEN'),
      ...(process.env['GCS_ENDPOINT'] && { endpoint: process.env['GCS_ENDPOINT'] }),
    });
  const tested = () => testedFiles(staged, release, setting('STAGED_DIGEST'));
  switch (command) {
    case 'signatures': {
      await fetchSignatures(bucket(), release, { candidate: join(temp, 'candidate'), signed });
      break;
    }
    case 'stage': {
      const digest = await stage(bucket(), release, { signed, staged }, print);
      await appendFile(setting('GITHUB_OUTPUT'), `digest=${digest}\n`);
      break;
    }
    case 'publish': {
      await publish(bucket(), release, await tested(), { log: print });
      break;
    }
    case 'verify': {
      await verify(release, await tested(), { log: print });
      break;
    }
    default: {
      throw new Error('Usage: maven-repository.ts signatures|stage|publish|verify');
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
