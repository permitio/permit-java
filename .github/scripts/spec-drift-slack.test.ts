import assert from 'node:assert/strict';
import { test } from 'node:test';
import { posted, recordingIo } from '#ci/slack-testing.ts';
import { DRIFT_ENV, driftReport } from '#ci/spec-drift-previews.ts';
import { main } from '#ci/spec-drift-slack.ts';

async function post(changes: Record<string, string>) {
  const { io, recorded } = recordingIo({ ...DRIFT_ENV, ...changes });
  const code = await main(io);
  return { code, messages: posted(recorded).map((message) => JSON.stringify(message)) };
}

const changed = driftReport({ 'control-plane': ['changed', '2 operations added'] });
const unknown = driftReport({
  'control-plane': ['changed', '2 operations added'],
  'pdp-cloud': ['unknown', 'HTTP 503'],
});

for (const [name, changes, expected] of [
  ['the same', {}, [/white_check_mark/u, /same as the pinned/u]],
  ['changed', { DRIFT_REPORT: changed }, [/memo/u, /control-plane.*2 operations added/u]],
  [
    'partly unknown',
    { DRIFT_RESULT: 'failure', DRIFT_REPORT: unknown },
    [/rotating_light/u, /2 operations added/u, /pdp-cloud.*not compared: HTTP 503/u],
  ],
  [
    'missing',
    { DRIFT_RESULT: 'failure', DRIFT_REPORT: '' },
    [/rotating_light/u, /comparison failed, so changes are unknown/u],
  ],
  ['missing after a success', { DRIFT_REPORT: '' }, [/rotating_light/u, /gave no report/u]],
  ['cancelled', { DRIFT_RESULT: 'cancelled', DRIFT_REPORT: '' }, [/rotating_light.*cancelled/u]],
  [
    'complete in a failed job',
    { DRIFT_RESULT: 'failure' },
    [/rotating_light/u, /The comparison then failed/u],
  ],
] as const) {
  test(`a report that is ${name} is posted`, async () => {
    const { code, messages } = await post(changes);
    assert.equal(code, 0);
    assert.equal(messages.length, 1);
    for (const pattern of expected) assert.match(messages[0] ?? '', pattern);
    assert.match(messages[0] ?? '', /actions\/runs\/42/u);
  });
}

test('text from a spec can neither ping nor link', async () => {
  const text = '<!channel> @here <https://evil.invalid|x> *bold*';
  const { messages } = await post({
    DRIFT_REPORT: driftReport({ 'pdp-cloud': ['unknown', text] }),
  });
  assert.doesNotMatch(messages[0] ?? '', /<!channel>|@here|<https:\/\/evil|\*bold\*/u);
});

test('an invalid report posts nothing and fails the step', async () => {
  for (const DRIFT_REPORT of [
    'not JSON',
    '[]',
    '{}',
    '[null]',
    '[{"spec":"pdp-cloud","state":"new","summary":""}]',
    '[{"spec":"pdp-cloud","state":"same"}]',
  ]) {
    assert.deepEqual(await post({ DRIFT_REPORT }), { code: 2, messages: [] }, DRIFT_REPORT);
  }
  assert.deepEqual(await post({ DRIFT_RESULT: '' }), { code: 2, messages: [] });
});
