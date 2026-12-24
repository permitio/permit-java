// Read, order and write the maven-metadata.xml that lists the versions of one artifact.
const GROUP = 'io.permit';
const VERSION = /^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(?:-rc\.([1-9]\d*))?$/u;

function parts(version: string): bigint[] {
  const match = VERSION.exec(version);
  if (!match) throw new Error(`${version} is not a version such as 1.2.3 or 1.2.3-rc.1.`);
  // A final release follows all its release candidates, which are numbered from 1.
  const [, major = '', minor = '', patch = '', candidate] = match;
  const numbers = [major, minor, patch].map(BigInt);
  return candidate === undefined ? [...numbers, 1n, 0n] : [...numbers, 0n, BigInt(candidate)];
}

/** Refuse anything but a release or a release candidate, such as the version of a rehearsal. */
export function requirePublishable(version: string): void {
  parts(version);
}

function isRelease(version: string): boolean {
  return parts(version)[3] === 1n;
}

/** Order versions by number, with release candidates before their final release. */
export function compareVersions(a: string, b: string): number {
  const right = parts(b);
  for (const [index, left] of parts(a).entries()) {
    const other = right[index] ?? 0n;
    if (left !== other) return left < other ? -1 : 1;
  }
  return 0;
}

export interface Metadata {
  readonly versions: readonly string[];
  readonly lastUpdated: string;
}

/** Parse only what this script writes. Anything else stops the release instead of being lost. */
export function parseMetadata(xml: string, artifact: string): Metadata {
  const value = (name: string) => new RegExp(`<${name}>([^<]*)</${name}>`, 'u').exec(xml)?.[1];
  const versions = [...xml.matchAll(/<version>([^<]*)<\/version>/gu)].map(
    (match) => match[1] ?? '',
  );
  const lastUpdated = value('lastUpdated');
  if (value('groupId') !== GROUP || value('artifactId') !== artifact) {
    throw new Error(`The published metadata does not describe ${GROUP}:${artifact}.`);
  }
  if (versions.length === 0 || lastUpdated === undefined || !/^\d{14}$/u.test(lastUpdated)) {
    throw new Error('The published metadata has no versions or no valid lastUpdated.');
  }
  for (const version of versions) requirePublishable(version);
  return { versions, lastUpdated };
}

export function renderMetadata(artifact: string, { versions, lastUpdated }: Metadata): string {
  const ordered = [...new Set(versions)].toSorted(compareVersions);
  const latest = ordered.at(-1);
  if (latest === undefined) throw new Error('Metadata needs at least one version.');
  const release = ordered.findLast((version) => isRelease(version));
  return [
    '<?xml version="1.0" encoding="UTF-8"?>',
    '<metadata>',
    `  <groupId>${GROUP}</groupId>`,
    `  <artifactId>${artifact}</artifactId>`,
    '  <versioning>',
    `    <latest>${latest}</latest>`,
    ...(release === undefined ? [] : [`    <release>${release}</release>`]),
    '    <versions>',
    ...ordered.map((version) => `      <version>${version}</version>`),
    '    </versions>',
    `    <lastUpdated>${lastUpdated}</lastUpdated>`,
    '  </versioning>',
    '</metadata>',
    '',
  ].join('\n');
}

/** Add a version. Return the current text unchanged when it is already correct. */
export function mergeMetadata(
  current: string | undefined,
  artifact: string,
  version: string,
  now: Date,
): string {
  const existing = current === undefined ? undefined : parseMetadata(current, artifact);
  const versions = [...(existing?.versions ?? []), version];
  if (current !== undefined && existing) {
    const unchanged = renderMetadata(artifact, { versions, lastUpdated: existing.lastUpdated });
    if (unchanged === current) return current;
  }
  const lastUpdated = now.toISOString().replaceAll(/\D/gu, '').slice(0, 14);
  return renderMetadata(artifact, { versions, lastUpdated });
}
