// Tells Slack about scratch environments that live tests left behind. Only counts reach Slack.
import {
  type Block,
  contextBlock,
  ended,
  escapeMrkdwn,
  header,
  type Io,
  type JobResult,
  jobResult,
  optionalCount,
  plural,
  processIo,
  runContext,
  type RunContext,
  runStep,
  section,
  type SlackPayload,
} from '#ci/slack.ts';

export const SECRET_NAME = 'PERMITIO_RND_SLACK_WEBHOOK_URL';

interface Sweep {
  readonly context: RunContext;
  readonly result: JobResult;
  readonly mode: string;
  readonly found: number | null;
  readonly deleted: number | null;
  readonly failed: number | null;
}

/** Without counts the sweep did not complete, whatever the job's result says. */
function describe({ result, mode, found, deleted, failed }: Sweep) {
  if (found === null || deleted === null || failed === null) {
    const outcome = result === 'success' ? 'gave no counts' : ended(result);
    return { alert: true, text: `The sweep ${outcome}, so leftovers are unknown.` };
  }
  const count = plural(found, 'old scratch environment', 'old scratch environments');
  if (failed > 0) {
    return { alert: true, text: `Found ${count}. ${failed} could not be deleted.` };
  }
  if (result !== 'success') return { alert: true, text: `Found ${count}. The sweep then failed.` };
  if (found === 0) return { alert: false, text: 'No scratch environment was left behind.' };
  if (mode === 'delete') return { alert: false, text: `Found and deleted ${count}.` };
  return { alert: false, text: `Found ${count}. Deletes are off, so they are still there.` };
}

export function buildSweepMessage(sweep: Sweep): SlackPayload {
  const { alert, text: detail } = describe(sweep);
  const { context } = sweep;
  const title = `${alert ? ':rotating_light:' : ':broom:'} Scratch environments`;
  const text = `${title} · ${escapeMrkdwn(context.repo)} (${escapeMrkdwn(context.branch)})`;
  const blocks: Block[] = [
    alert ? header(`${title} · ${context.repo}`) : section(text),
    section(`${detail} The job summary lists them.`),
    contextBlock(context),
  ];
  return { text, blocks, unfurl_links: false, unfurl_media: false };
}

/** Posts after a scheduled sweep that found something or failed, and after each manual one. */
export async function main(io: Io): Promise<number> {
  return runStep(io, async () => {
    const { env } = io;
    const sweep: Sweep = {
      context: runContext(env),
      result: jobResult(env, 'SWEEP_RESULT'),
      mode: env['SWEEP_MODE'] ?? '',
      found: optionalCount(env, 'SWEEP_FOUND'),
      deleted: optionalCount(env, 'SWEEP_DELETED'),
      failed: optionalCount(env, 'SWEEP_FAILED'),
    };
    if (
      env['GITHUB_EVENT_NAME'] === 'schedule' &&
      sweep.result === 'success' &&
      sweep.found === 0
    ) {
      return { nothing: 'No scratch environment was left behind.' };
    }
    return {
      payload: buildSweepMessage(sweep),
      what: 'the result of the sweep',
      secretName: SECRET_NAME,
      notConfigured: `Set ${SECRET_NAME} to hear about leftover scratch environments.`,
    };
  });
}

if (import.meta.main) process.exitCode = await main(processIo());
