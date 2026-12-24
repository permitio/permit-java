import assert from 'node:assert/strict';
import { test } from 'node:test';
import { buildReleasePayload, main, RELEASE_JOBS, SECRET_NAME } from '#ci/release-slack.ts';
import { posted, recordingIo, RUNNER_ENV, WEBHOOK } from '#ci/slack-testing.ts';
import { InputError, validatePayload } from '#ci/slack.ts';

function release(tag = '1.2.3') {
  return {
    ...RUNNER_ENV,
    [SECRET_NAME]: WEBHOOK,
    GITHUB_EVENT_NAME: 'release',
    GITHUB_REF_NAME: tag,
    VALIDATE_RESULT: 'success',
    BUILD_RESULT: 'success',
    SIGN_RESULT: 'success',
    TEST_SIGNED_RESULT: 'success',
    CHECK_APPROVAL_RESULT: 'success',
    PUBLISH_RESULT: 'success',
    VERIFY_RESULT: 'success',
    GITHUB_PACKAGES_RESULT: 'success',
    REFERENCE_RESULT: tag.includes('-') ? 'skipped' : 'success',
    ARTIFACT_ID: 'permit-sdk-java',
    RELEASE_TAG: tag,
    RELEASE_NAME: 'Release notes',
    RELEASE_URL: `https://github.com/${RUNNER_ENV.GITHUB_REPOSITORY}/releases/tag/${tag}`,
    RELEASE_PRERELEASE: String(tag.includes('-')),
  };
}

for (const tag of ['1.2.3', '1.2.3-rc.1']) {
  test(`a verified ${tag} links to maven.permit.io and GitHub`, async () => {
    const env = release(tag);
    const { io, recorded } = recordingIo(env);
    assert.equal(await main(io), 0);
    assert.deepEqual(
      recorded.calls.map(({ url }) => url),
      [WEBHOOK],
    );
    const [payload] = posted(recorded);
    assert.ok(payload);
    assert.deepEqual(validatePayload(payload), payload);
    const text = JSON.stringify(payload.blocks);
    assert.ok(text.includes(env.RELEASE_URL));
    assert.ok(
      text.includes(
        `https://maven.permit.io/io/permit/permit-sdk-java/${tag}/permit-sdk-java-${tag}.pom`,
      ),
    );
    assert.equal(text.includes('Pre-release'), tag.includes('-'));
    assert.ok(!text.includes(':warning:'));
  });
}

for (const { name, variable } of RELEASE_JOBS) {
  for (const outcome of ['cancelled', 'failure', 'skipped']) {
    test(`${name} ${outcome} cannot announce success`, () => {
      const env = {
        ...release(),
        ...(variable === 'BUILD_RESULT' && { PUBLISH_RESULT: 'skipped', VERIFY_RESULT: 'skipped' }),
        [variable]: outcome,
      };
      const message = buildReleasePayload(env);
      assert.match(message.text, /Release failed/u);
      assert.ok(message.text.includes(name));
      assert.equal(
        JSON.stringify(message.blocks).includes('before retrying'),
        env.PUBLISH_RESULT !== 'skipped',
      );
      assert.deepEqual(validatePayload(message), message);
    });
  }
}

test('a failed copy to GitHub Packages is reported without failing the release', () => {
  const message = buildReleasePayload({ ...release(), GITHUB_PACKAGES_RESULT: 'failure' });
  assert.match(message.text, /is available on maven\.permit\.io/u);
  assert.match(JSON.stringify(message.blocks), /Copy to GitHub Packages failed/u);
});

test('a failed deployment of the reference is reported without failing the release', () => {
  for (const outcome of ['failure', 'skipped', 'cancelled']) {
    const message = buildReleasePayload({ ...release(), REFERENCE_RESULT: outcome });
    assert.match(message.text, /is available on maven\.permit\.io/u);
    assert.match(JSON.stringify(message.blocks), /:warning: Deployment of the API reference/u);
  }
});

test('a release that failed its first check has no artifact name', () => {
  const message = buildReleasePayload({
    ...release(),
    VALIDATE_RESULT: 'failure',
    ARTIFACT_ID: '',
    PUBLISH_RESULT: 'skipped',
  });
  assert.match(message.text, /Release failed for the Java SDK 1\.2\.3/u);
});

test('malformed tags and mismatched release metadata cannot generate a package link', () => {
  for (const env of [
    release('v1.0.0'),
    release('1.2'),
    release('1.02.3'),
    release('1.0.0-rc.03'),
    release('1.0.0-beta'),
    release('1.2.3|unsafe'),
    { ...release(), RELEASE_PRERELEASE: 'true' },
    { ...release('1.2.3-rc.1'), RELEASE_PRERELEASE: 'false' },
    { ...release(), RELEASE_URL: 'https://example.invalid' },
    { ...release(), VERIFY_RESULT: 'unknown' },
    { ...release(), BUILD_RESULT: '' },
    { ...release(), ARTIFACT_ID: '../other' },
  ]) {
    assert.throws(() => buildReleasePayload(env), InputError);
  }
});

test('failed release validation does not attempt to post', async () => {
  const { io, recorded } = recordingIo({ ...release(), RELEASE_TAG: '' });
  assert.equal(await main(io), 2);
  assert.equal(recorded.calls.length, 0);
});

test('a refused post fails the step and never logs the webhook', async () => {
  const { io, recorded } = recordingIo(release(), [
    new Response('invalid_payload', { status: 400 }),
  ]);
  assert.equal(await main(io), 1);
  assert.ok(!recorded.lines.join('').includes(WEBHOOK));
});
