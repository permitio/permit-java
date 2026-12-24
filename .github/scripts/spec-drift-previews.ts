import { runFailedStep } from '#ci/run-failed-step.ts';
import type { MessagePreview } from '#ci/slack-previews.ts';
import { RUNNER_ENV, WEBHOOK } from '#ci/slack-testing.ts';
import { main, SECRET_NAME } from '#ci/spec-drift-slack.ts';

const workflow = 'spec-drift.yml';
const job = 'notify';

/** A report in which each spec is the same, except those given with a state and a summary. */
export function driftReport(changes: Record<string, readonly [string, string]> = {}): string {
  return JSON.stringify(
    ['control-plane', 'pdp-cloud', 'pdp-container'].map((spec) => {
      const [state, summary] = changes[spec] ?? ['same', ''];
      return { spec, state, summary };
    }),
  );
}

export const DRIFT_ENV = {
  ...RUNNER_ENV,
  [SECRET_NAME]: WEBHOOK,
  GITHUB_EVENT_NAME: 'schedule',
  DRIFT_RESULT: 'success',
  DRIFT_REPORT: driftReport(),
};

const cases = [
  { name: 'same', when: 'No spec changed.', changes: {} },
  {
    name: 'changed',
    when: 'A published spec and the PDP image changed.',
    changes: {
      DRIFT_REPORT: driftReport({
        'control-plane': ['changed', '2 operations added, 1 schema changed'],
        'pdp-container': ['changed', 'pinned 1.0.0, and latest is 1.1.0'],
      }),
    },
  },
  {
    name: 'unknown',
    when: 'One spec could not be read.',
    changes: {
      DRIFT_RESULT: 'failure',
      DRIFT_REPORT: driftReport({
        'control-plane': ['changed', '1 operation removed'],
        'pdp-cloud': ['unknown', 'HTTP 503'],
      }),
    },
  },
  {
    name: 'no-report',
    when: 'The job failed before it compared a spec.',
    changes: { DRIFT_RESULT: 'failure', DRIFT_REPORT: '' },
  },
  {
    name: 'worst-case',
    when: 'Long texts include Slack markup.',
    changes: {
      GITHUB_REF_NAME: `<!channel> @here <https://evil.invalid|ping> *bold*${'&'.repeat(4000)}`,
      DRIFT_RESULT: 'failure',
      DRIFT_REPORT: driftReport({
        'control-plane': ['unknown', `<!channel> ${'&'.repeat(4000)}`],
        'pdp-cloud': ['unknown', `@here ${'<'.repeat(4000)}`],
        'pdp-container': ['unknown', `*bold* ${'>'.repeat(4000)}`],
      }),
    },
  },
].map(({ name, when, changes }) => ({ name, when, env: { ...DRIFT_ENV, ...changes }, run: main }));

export const DRIFT_PREVIEWS: MessagePreview[] = [
  {
    name: 'spec-drift',
    workflow,
    job,
    cases: [
      ...cases,
      {
        name: 'fallback',
        when: 'The notification script did not run.',
        env: DRIFT_ENV,
        run: runFailedStep(workflow, job),
      },
    ],
  },
];
