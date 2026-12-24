import assert from 'node:assert/strict';
import { test } from 'node:test';
import { posted, recordingIo } from '#ci/slack-testing.ts';
import { SWEEP_ENV } from '#ci/sweep-previews.ts';
import { main } from '#ci/sweep-slack.ts';

async function post(changes: Record<string, string>) {
  const { io, recorded } = recordingIo({ ...SWEEP_ENV, ...changes });
  const code = await main(io);
  return { code, messages: posted(recorded).map((message) => JSON.stringify(message)) };
}

test('a clean scheduled sweep stays quiet and a manual one reports', async () => {
  assert.deepEqual(await post({ SWEEP_FOUND: '0' }), { code: 0, messages: [] });
  const manual = await post({ SWEEP_FOUND: '0', GITHUB_EVENT_NAME: 'workflow_dispatch' });
  assert.match(manual.messages[0] ?? '', /No scratch environment was left behind/u);
});

for (const [name, changes, expected] of [
  ['deleted', {}, /broom.*Found and deleted 2 old scratch environments/u],
  ['listed', { SWEEP_MODE: 'list' }, /broom.*Deletes are off/u],
  ['stuck', { SWEEP_RESULT: 'failure', SWEEP_FAILED: '1' }, /rotating_light.*1 could not/u],
  ['failed', { SWEEP_RESULT: 'failure', SWEEP_FOUND: '' }, /rotating_light.*sweep failed/u],
  ['silent', { SWEEP_FOUND: '' }, /rotating_light.*gave no counts/u],
  ['late failure', { SWEEP_RESULT: 'failure' }, /rotating_light.*then failed/u],
  ['cancelled', { SWEEP_RESULT: 'cancelled', SWEEP_FOUND: '' }, /rotating_light.*cancelled/u],
] as const) {
  test(`a sweep that is ${name} is posted`, async () => {
    const { code, messages } = await post(changes);
    assert.equal(code, 0);
    assert.equal(messages.length, 1);
    assert.match(messages[0] ?? '', expected);
    assert.match(messages[0] ?? '', /actions\/runs\/42/u);
  });
}

test('invalid inputs post nothing', async () => {
  for (const changes of [{ SWEEP_RESULT: '' }, { SWEEP_FOUND: 'many' }]) {
    assert.deepEqual(await post(changes as Record<string, string>), { code: 2, messages: [] });
  }
});
