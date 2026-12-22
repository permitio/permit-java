import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  compareVersions,
  mergeMetadata,
  parseMetadata,
  requirePublishable,
} from '#ci/maven-metadata.ts';

const ARTIFACT = 'permit-java';
const NOW = new Date('2026-12-22T10:11:12.345Z');

function merged(...versions: string[]): string {
  let xml: string | undefined;
  for (const version of versions) xml = mergeMetadata(xml, ARTIFACT, version, NOW);
  assert.ok(xml);
  return xml;
}

test('versions sort by number and a release follows its candidates', () => {
  const ordered = ['2.3.0', '2.10.0', '3.0.0-rc.1', '3.0.0-rc.2', '3.0.0-rc.10', '3.0.0', '3.0.1'];
  assert.deepEqual(ordered.toReversed().toSorted(compareVersions), ordered);
});

test('the first version creates complete metadata', () => {
  assert.equal(
    merged('3.0.0'),
    `<?xml version="1.0" encoding="UTF-8"?>
<metadata>
  <groupId>io.permit</groupId>
  <artifactId>permit-java</artifactId>
  <versioning>
    <latest>3.0.0</latest>
    <release>3.0.0</release>
    <versions>
      <version>3.0.0</version>
    </versions>
    <lastUpdated>20261222101112</lastUpdated>
  </versioning>
</metadata>
`,
  );
});

test('a prerelease never becomes the release', () => {
  assert.doesNotMatch(merged('3.0.0-rc.1'), /<release>/u);
  const next = merged('3.0.0', '3.1.0-rc.1');
  assert.match(next, /<latest>3\.1\.0-rc\.1<\/latest>/u);
  assert.match(next, /<release>3\.0\.0<\/release>/u);
});

test('a maintenance release keeps newer versions and does not become the release', () => {
  const xml = merged('3.2.0', '3.10.0', '3.2.1');
  assert.deepEqual(parseMetadata(xml, ARTIFACT).versions, ['3.2.0', '3.2.1', '3.10.0']);
  assert.match(xml, /<release>3\.10\.0<\/release>/u);
});

test('merging a listed version changes nothing, unless the metadata was wrong', () => {
  const xml = merged('3.0.0', '3.0.1');
  const later = new Date('2027-01-01T00:00:00Z');
  assert.equal(mergeMetadata(xml, ARTIFACT, '3.0.0', later), xml);
  const wrong = xml.replace('<release>3.0.1<', '<release>3.0.0<');
  assert.equal(
    mergeMetadata(wrong, ARTIFACT, '3.0.0', later),
    xml.replace('20261222101112', '20270101000000'),
  );
});

test('unreadable metadata stops the release instead of being replaced', () => {
  const xml = merged('3.0.0');
  for (const broken of [
    '',
    '<html>error</html>',
    xml.replace('permit-java', 'permit-sdk-java'),
    xml.replace('<version>3.0.0</version>', ''),
    xml.replace('<version>3.0.0</version>', '<version>983f46e</version>'),
    xml.replace('20261222101112', 'yesterday'),
  ]) {
    assert.throws(() => mergeMetadata(broken, ARTIFACT, '3.0.1', NOW));
  }
});

test('only releases and release candidates can be published', () => {
  for (const version of ['2.3.0', '3.0.0-rc.1']) requirePublishable(version);
  for (const version of [
    'v2.3.0',
    '2.3',
    '02.3.0',
    '3.0.0-rc.0',
    '3.0.0-rc',
    '3.0.0-beta.1',
    '2.3.0-local',
    '2.3.0-rehearsal.42',
  ]) {
    assert.throws(() => requirePublishable(version), /is not a version/u);
  }
});
