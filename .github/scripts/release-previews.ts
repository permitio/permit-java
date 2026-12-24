import { main, SECRET_NAME } from '#ci/release-slack.ts';
import { runFailedStep } from '#ci/run-failed-step.ts';
import type { MessagePreview } from '#ci/slack-previews.ts';
import { RUNNER_ENV, WEBHOOK } from '#ci/slack-testing.ts';

const workflow = 'publish.yaml';
const job = 'notify';
const stopped = {
  CHECK_APPROVAL_RESULT: 'skipped',
  PUBLISH_RESULT: 'skipped',
  VERIFY_RESULT: 'skipped',
  GITHUB_PACKAGES_RESULT: 'skipped',
  REFERENCE_RESULT: 'skipped',
};
const notSigned = { ...stopped, SIGN_RESULT: 'skipped', TEST_SIGNED_RESULT: 'skipped' };
const release = {
  ...RUNNER_ENV,
  [SECRET_NAME]: WEBHOOK,
  GITHUB_EVENT_NAME: 'release',
  GITHUB_REF_NAME: '1.2.3',
  VALIDATE_RESULT: 'success',
  BUILD_RESULT: 'success',
  SIGN_RESULT: 'success',
  TEST_SIGNED_RESULT: 'success',
  CHECK_APPROVAL_RESULT: 'success',
  PUBLISH_RESULT: 'success',
  VERIFY_RESULT: 'success',
  GITHUB_PACKAGES_RESULT: 'success',
  REFERENCE_RESULT: 'success',
  ARTIFACT_ID: 'permit-sdk-java',
  RELEASE_TAG: '1.2.3',
  RELEASE_NAME: 'Example release',
  RELEASE_URL: `https://github.com/${RUNNER_ENV.GITHUB_REPOSITORY}/releases/tag/1.2.3`,
  RELEASE_PRERELEASE: 'false',
};
const planted = '<!channel> @here <https://evil.invalid|ping> *bold*';

export const RELEASE_PREVIEWS: MessagePreview[] = [
  {
    name: 'release',
    workflow,
    job,
    cases: [
      {
        name: 'stable',
        when: 'The package is available on maven.permit.io.',
        env: release,
        run: main,
      },
      {
        name: 'pre-release',
        when: 'The release candidate is on maven.permit.io.',
        env: {
          ...release,
          RELEASE_TAG: '1.2.3-rc.1',
          GITHUB_REF_NAME: '1.2.3-rc.1',
          RELEASE_PRERELEASE: 'true',
          RELEASE_URL: `${release.RELEASE_URL}-rc.1`,
        },
        run: main,
      },
      {
        name: 'github-packages-failed',
        when: 'The release is available but its copy to GitHub Packages failed.',
        env: { ...release, GITHUB_PACKAGES_RESULT: 'failure' },
        run: main,
      },
      {
        name: 'reference-failed',
        when: 'The release is available but its API reference was not deployed.',
        env: { ...release, REFERENCE_RESULT: 'failure' },
        run: main,
      },
      {
        name: 'signed-files-failed',
        when: 'The signed files did not work in a consumer project.',
        env: { ...release, TEST_SIGNED_RESULT: 'failure', ...stopped },
        run: main,
      },
      {
        name: 'verify-failed',
        when: 'The release was published but verification failed.',
        env: { ...release, VERIFY_RESULT: 'failure' },
        run: main,
      },
      {
        name: 'build-failed',
        when: 'The build failed its checks.',
        env: {
          ...release,
          BUILD_RESULT: 'failure',
          ...notSigned,
        },
        run: main,
      },
      {
        name: 'publish-failed',
        when: 'Publishing failed.',
        env: { ...release, PUBLISH_RESULT: 'failure', VERIFY_RESULT: 'skipped' },
        run: main,
      },
      {
        name: 'cancelled',
        when: 'GitHub cancelled the release.',
        env: {
          ...release,
          BUILD_RESULT: 'cancelled',
          ...notSigned,
        },
        run: main,
      },
      {
        name: 'worst-case',
        when: 'The release name is long and contains Slack markup.',
        env: { ...release, RELEASE_NAME: planted + '&'.repeat(4000) },
        run: main,
      },
      {
        name: 'fallback',
        when: 'The notification script did not run.',
        env: { ...release, PUBLISH_RESULT: 'failure', VERIFY_RESULT: 'skipped' },
        run: runFailedStep(workflow, job),
      },
    ],
  },
];
