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
const PACKAGE = 'io.permit:permit-sdk-java';
const REGISTRY_URL = 'https://central.sonatype.com/artifact/io.permit/permit-sdk-java';

export const RELEASE_JOBS = [
  { name: 'Build and test', variable: 'BUILD_RESULT' },
  { name: 'Publish to Maven Central and GitHub Packages', variable: 'PUBLISH_RESULT' },
  { name: 'Verify publications', variable: 'VERIFY_RESULT' },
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
      ? `\nCheck <${REGISTRY_URL}|Maven Central> and GitHub Packages before retrying.`
      : '';
    return {
      text: `:x: Release failed for ${PACKAGE} ${escapeMrkdwn(tag)}. ${reason}.`,
      blocks: [
        header(`:x: Release failed for ${PACKAGE} ${tag}`),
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
  const suffix = new RegExp(`^-[a-z][a-z0-9-]*(?:\\.${number})?$`, 'u');
  const label = tag.replace(version, '');
  if (!version.test(tag) || (prerelease ? !suffix.test(label) : label !== '')) {
    throw new InputError('The published tag must agree with the prerelease flag.');
  }
  const kind = prerelease ? 'Pre-release' : 'Latest release';
  const artifact = `<${REGISTRY_URL}/${tag}|${PACKAGE} ${tag}>`;
  return {
    text: `:rocket: ${PACKAGE} ${tag} is available on Maven Central and GitHub Packages.`,
    blocks: [section(`:rocket: *${kind}*\n${artifact} · ${link}`), contextBlock(context)],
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
