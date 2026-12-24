// The notify job of publish.yaml runs this after every release attempt.
import {
  contextBlock,
  ended,
  type Env,
  escapeMrkdwn,
  header,
  InputError,
  type Io,
  jobResult,
  matching,
  type Message,
  processIo,
  required,
  runContext,
  runStep,
  section,
  type SlackPayload,
} from '#ci/slack.ts';

export const SECRET_NAME = 'PERMITIO_RND_SLACK_WEBHOOK_URL';
const REPOSITORY_URL = 'https://maven.permit.io';

export const RELEASE_JOBS = [
  { name: 'Check the release', variable: 'VALIDATE_RESULT' },
  { name: 'Build and test', variable: 'BUILD_RESULT' },
  { name: 'Sign the files', variable: 'SIGN_RESULT' },
  { name: 'Test the signed files', variable: 'TEST_SIGNED_RESULT' },
  { name: 'Check the second approval', variable: 'CHECK_APPROVAL_RESULT' },
  { name: 'Publish to maven.permit.io', variable: 'PUBLISH_RESULT' },
  { name: 'Verify the published release', variable: 'VERIFY_RESULT' },
] as const;

/** Build the release announcement or list the gates that prevented completion. */
export function buildReleasePayload(env: Env): SlackPayload {
  const context = runContext(env);
  const tag = required(env, 'RELEASE_TAG');
  const url = required(env, 'RELEASE_URL');
  const releaseUrl = `${context.repoUrl}/releases/tag/${encodeURIComponent(tag)}`;
  if (url !== releaseUrl) {
    throw new InputError('RELEASE_URL must link to a release in this repository.');
  }
  const title = escapeMrkdwn(env['RELEASE_NAME'] || tag, 150) || 'View release';
  const link = `<${url}|${title}>`;
  // The first job names the artifact. If that job failed, the name is unknown.
  const artifact = env['ARTIFACT_ID'] || 'permit-java';
  if (!/^permit(?:-sdk)?-java$/u.test(artifact)) {
    throw new InputError('ARTIFACT_ID must be an artifact of this repository.');
  }
  const sdk = env['ARTIFACT_ID'] ? `io.permit:${artifact}` : 'the Java SDK';
  const folder = `${REPOSITORY_URL}/io/permit/${artifact}`;
  const copied = jobResult(env, 'GITHUB_PACKAGES_RESULT');
  const reference = jobResult(env, 'REFERENCE_RESULT');
  const jobs = RELEASE_JOBS.map(({ name, variable }) => ({
    name,
    result: jobResult(env, variable),
  }));
  const failed = jobs.filter(({ result }) => result !== 'success');
  if (failed.length > 0) {
    const reason = failed.map(({ name, result }) => `${name} ${ended(result)}`).join('. ');
    const lines = jobs.map(
      ({ name, result }) =>
        `${result === 'success' ? ':white_check_mark:' : ':x:'} ${name} ${ended(result)}`,
    );
    const checkRegistry = env['PUBLISH_RESULT'] !== 'skipped';
    const advice = checkRegistry
      ? `\nCheck the <${folder}/maven-metadata.xml|published versions> before retrying.`
      : '';
    return {
      text: `:x: Release failed for ${sdk} ${escapeMrkdwn(tag)}. ${reason}.`,
      blocks: [
        header(`:x: Release failed for ${sdk} ${tag}`),
        section(`${link}\n${lines.join('\n')}${advice}`),
        contextBlock(context),
      ],
      unfurl_links: false,
      unfurl_media: false,
    };
  }

  const prerelease = matching(env, 'RELEASE_PRERELEASE', /^(?:true|false)$/u) === 'true';
  const number = '(?:0|[1-9][0-9]*)';
  const version = new RegExp(`^${number}\\.${number}\\.${number}`, 'u');
  const suffix = /^-rc\.[1-9][0-9]*$/u;
  const label = tag.replace(version, '');
  if (!version.test(tag) || (prerelease ? !suffix.test(label) : label !== '')) {
    throw new InputError('The published tag must agree with the prerelease flag.');
  }
  const kind = prerelease ? 'Pre-release' : 'Release';
  const pom = `<${folder}/${tag}/${artifact}-${tag}.pom|${sdk} ${tag}>`;
  const notes = [
    ...(copied === 'success' ? [] : [`Copy to GitHub Packages ${ended(copied)}`]),
    // A release candidate does not change the site.
    ...(prerelease || reference === 'success'
      ? []
      : [`Deployment of the API reference ${ended(reference)}`]),
  ];
  const note = notes.map((text) => `\n:warning: ${text}.`).join('');
  return {
    text: `:rocket: ${sdk} ${tag} is available on maven.permit.io.`,
    blocks: [section(`:rocket: *${kind}*\n${pom} · ${link}${note}`), contextBlock(context)],
    unfurl_links: false,
    unfurl_media: false,
  };
}

/** Post only via the configured release webhook. See runStep for exit codes. */
export async function main(io: Io): Promise<number> {
  return runStep(io, async (): Promise<Message> => ({
    payload: buildReleasePayload(io.env),
    secretName: SECRET_NAME,
    what: 'the release outcome',
    notConfigured: `Set ${SECRET_NAME} to post release outcomes.`,
  }));
}

if (import.meta.main) {
  process.exitCode = await main(processIo());
}
