import { runFailedStep } from '#ci/run-failed-step.ts';
import type { MessagePreview } from '#ci/slack-previews.ts';
import { RUNNER_ENV, WEBHOOK } from '#ci/slack-testing.ts';
import { main, SECRET_NAME } from '#ci/sweep-slack.ts';

const workflow = 'scratch-env-sweep.yml';
const job = 'notify';

export const SWEEP_ENV = {
  ...RUNNER_ENV,
  [SECRET_NAME]: WEBHOOK,
  GITHUB_EVENT_NAME: 'schedule',
  SWEEP_RESULT: 'success',
  SWEEP_MODE: 'delete',
  SWEEP_FOUND: '2',
  SWEEP_DELETED: '2',
  SWEEP_FAILED: '0',
};

const NO_COUNTS = { SWEEP_MODE: '', SWEEP_FOUND: '', SWEEP_DELETED: '', SWEEP_FAILED: '' };

const cases = [
  { name: 'clean', when: 'A scheduled sweep found nothing.', changes: { SWEEP_FOUND: '0' } },
  {
    name: 'clean-manual',
    when: 'A sweep started by hand found nothing.',
    changes: { GITHUB_EVENT_NAME: 'workflow_dispatch', SWEEP_FOUND: '0', SWEEP_DELETED: '0' },
  },
  { name: 'deleted', when: 'The sweep deleted what it found.', changes: {} },
  {
    name: 'listed',
    when: 'Deletes are off.',
    changes: { SWEEP_MODE: 'list', SWEEP_DELETED: '0' },
  },
  {
    name: 'failed',
    when: 'One environment could not be deleted.',
    changes: { SWEEP_RESULT: 'failure', SWEEP_DELETED: '1', SWEEP_FAILED: '1' },
  },
  {
    name: 'incomplete',
    when: 'The sweep could not list the environments.',
    changes: { SWEEP_RESULT: 'failure', ...NO_COUNTS },
  },
  {
    name: 'worst-case',
    when: 'A long branch name includes Slack markup.',
    changes: {
      GITHUB_REF_NAME: `<!channel> @here <https://evil.invalid|ping> *bold*${'&'.repeat(4000)}`,
    },
  },
].map(({ name, when, changes }) => ({ name, when, env: { ...SWEEP_ENV, ...changes }, run: main }));

export const SWEEP_PREVIEWS: MessagePreview[] = [
  {
    name: 'scratch-env-sweep',
    workflow,
    job,
    cases: [
      ...cases,
      {
        name: 'fallback',
        when: 'The notification script did not run.',
        env: SWEEP_ENV,
        run: runFailedStep(workflow, job),
      },
    ],
  },
];
