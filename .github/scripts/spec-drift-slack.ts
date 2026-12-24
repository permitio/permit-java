// Tells Slack how the published API specs differ from the ones this repository pins.
import {
  type Block,
  contextBlock,
  ended,
  type Env,
  escapeMrkdwn,
  header,
  InputError,
  type Io,
  type JobResult,
  jobResult,
  processIo,
  runContext,
  type RunContext,
  runStep,
  section,
  type SlackPayload,
} from '#ci/slack.ts';

export const SECRET_NAME = 'PERMITIO_SECURITY_ALERTS_SLACK_WEBHOOK_URL';

const STATES = ['same', 'changed', 'unknown'] as const;
type State = (typeof STATES)[number];

interface SpecResult {
  readonly spec: string;
  readonly state: State;
  readonly summary: string;
}

interface Drift {
  readonly context: RunContext;
  readonly result: JobResult;
  /** Null when the job gave none, so nothing is known about the specs. */
  readonly report: readonly SpecResult[] | null;
}

function specResult(value: unknown): SpecResult {
  if (typeof value === 'object' && value !== null) {
    const { spec, state, summary } = value as Record<string, unknown>;
    const known = STATES.find((name) => name === state);
    if (typeof spec === 'string' && known !== undefined && typeof summary === 'string') {
      return { spec, state: known, summary };
    }
  }
  throw new InputError('DRIFT_REPORT has a result that is not in the expected form.');
}

function readReport(env: Env): SpecResult[] | null {
  const text = env['DRIFT_REPORT'] ?? '';
  if (text === '') return null;
  let report: unknown;
  try {
    report = JSON.parse(text);
  } catch {
    throw new InputError('DRIFT_REPORT is not JSON.');
  }
  if (!Array.isArray(report) || report.length === 0) {
    throw new InputError('DRIFT_REPORT is not a list of results.');
  }
  return report.map((value) => specResult(value));
}

function line({ spec, state, summary }: SpecResult): string {
  const detail = escapeMrkdwn(summary, 150);
  const found = {
    same: 'same as pinned',
    changed: `changed: ${detail}`,
    unknown: `not compared: ${detail}`,
  };
  return `• *${escapeMrkdwn(spec)}*: ${found[state]}`;
}

function describe({ result, report }: Drift): { icon: string; text: string } {
  const alert = ':rotating_light:';
  if (report === null) {
    const outcome = result === 'success' ? 'gave no report' : ended(result);
    return { icon: alert, text: `The comparison ${outcome}, so changes are unknown.` };
  }
  const lines = report.map((entry) => line(entry)).join('\n');
  if (report.some(({ state }) => state === 'unknown')) {
    return { icon: alert, text: `Not every spec could be compared.\n${lines}` };
  }
  if (result !== 'success') {
    return { icon: alert, text: `${lines}\nThe comparison then failed.` };
  }
  if (report.every(({ state }) => state === 'same')) {
    return { icon: ':white_check_mark:', text: 'The published specs are the same as the pinned.' };
  }
  const next = 'The job summary names each change. `api-specs/README.md` tells how to refresh.';
  return { icon: ':memo:', text: `${lines}\n${next}` };
}

export function buildDriftMessage(drift: Drift): SlackPayload {
  const { icon, text: detail } = describe(drift);
  const { context } = drift;
  const title = `${icon} Permit API specs`;
  const text = `${title} · ${escapeMrkdwn(context.repo)} (${escapeMrkdwn(context.branch)})`;
  const quiet = icon === ':white_check_mark:';
  const blocks: Block[] = [
    quiet ? section(text) : header(`${title} · ${context.repo}`),
    section(detail),
    contextBlock(context),
  ];
  return { text, blocks, unfurl_links: false, unfurl_media: false };
}

/** Posts after every comparison, so that silence means that the job did not run. */
export async function main(io: Io): Promise<number> {
  return runStep(io, async () => {
    const { env } = io;
    const drift: Drift = {
      context: runContext(env),
      result: jobResult(env, 'DRIFT_RESULT'),
      report: readReport(env),
    };
    return {
      payload: buildDriftMessage(drift),
      what: 'the comparison of the specs',
      secretName: SECRET_NAME,
      notConfigured: `Set ${SECRET_NAME} to hear about changes of the published API specs.`,
    };
  });
}

if (import.meta.main) process.exitCode = await main(processIo());
