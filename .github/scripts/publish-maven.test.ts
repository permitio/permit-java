// Run the steps that publish a release against a local copy of permitio/maven.
import assert from 'node:assert/strict';
import { execFileSync, spawn } from 'node:child_process';
import { mkdir, readFile, rm, writeFile } from 'node:fs/promises';
import { basename, join } from 'node:path';
import { text } from 'node:stream/consumers';
import { test, type TestContext } from 'node:test';

import { JAR, METADATA, RELEASE, setUp } from '#ci/maven-repository-testing.ts';

const TOKEN = 'fixture-token';
const PULL = 'https://github.com/permitio/maven/pull/7';
const IDENTITY = ['-c', 'user.name=Test', '-c', 'user.email=test@example.com'];

/** Create the repository and a `gh` that keeps its pull request in files. */
async function setUpGitHub(context: TestContext) {
  const { temp, build } = await setUp(context);
  await build(RELEASE);
  const remote = join(temp, 'remote.git');
  const tools = join(temp, 'tools');
  const calls = join(temp, 'calls');
  const states = join(temp, 'states');
  const output = join(temp, 'output');
  const git = (...args: string[]) =>
    execFileSync('git', ['-C', remote, ...args], {
      encoding: 'utf8',
      env: { ...process.env, GIT_INDEX_FILE: join(temp, 'index') },
    }).trim();
  execFileSync('git', ['init', '--quiet', '--bare', '-b', 'main', remote]);
  git('config', 'uploadpack.allowFilter', 'true');
  const empty = git('hash-object', '-w', '-t', 'tree', '/dev/null');
  const start = git(...IDENTITY, 'commit-tree', empty, '-m', 'Start');
  git('update-ref', 'refs/heads/main', start);
  await mkdir(tools);
  await writeFile(calls, '');
  // Each line is the answer to one look at the pull request. The last one repeats.
  const answer = (...lines: string[]) => writeFile(states, `${lines.join('\n')}\n`);
  await answer('OUTDATED', 'RUNNING', 'BLOCKED', 'SUPERSEDED');
  await writeFile(
    join(tools, 'gh'),
    `#!/usr/bin/env bash
set -euo pipefail
[[ $GH_TOKEN == ${TOKEN} ]]
echo "$*" >>"${calls}"
head=$(git -C "${remote}" rev-parse refs/heads/release/permit-sdk-java-2.3.0)
case "$1 $2" in
"pr list")
  [[ $* == *"--base main "* ]]
  own=
  if [[ -e "${temp}/pull" ]]; then own=',{"number":7,"isCrossRepository":false}'; fi
  jq -r "\${@: -1}" <<<'[{"number":6,"isCrossRepository":true}'"$own]"
  ;;
"pr create")
  touch "${temp}/pull"
  echo "${PULL}"
  ;;
"pr view")
  state=$(head -n 1 "${states}")
  if (($(wc -l <"${states}") > 1)); then sed -i.bak 1d "${states}"; fi
  failed='{"name":"CI","status":"COMPLETED","conclusion":"FAILURE","startedAt":"2026-01-01T00:00:00Z"}'
  passed='{"name":"CI","status":"COMPLETED","conclusion":"SUCCESS","startedAt":"2026-01-01T00:01:00Z"}'
  queued='{"name":"CI","status":"QUEUED","conclusion":"","startedAt":"0001-01-01T00:00:00Z"}'
  checks=$passed
  case $state in
  OUTDATED) head=older checks=$failed ;;
  FAILURE) checks=$failed state=BLOCKED ;;
  RUNNING) checks="$failed,$queued" state=BLOCKED ;;
  SUPERSEDED) checks="$passed,$failed" state=CLEAN ;;
  esac
  printf '{"headRefOid":"%s","mergeStateStatus":"%s","statusCheckRollup":[%s]}' \\
    "$head" "$state" "$checks"
  ;;
"pr merge")
  [[ $* == *"--squash --match-head-commit $head" ]]
  git -C "${remote}" update-ref refs/heads/main "$head"
  ;;
*) exit 1 ;;
esac
`,
    { mode: 0o700 },
  );
  const run = async (script: string, ...args: string[]) => {
    const command = script.endsWith('.ts') ? process.execPath : 'bash';
    const outputs = await readFile(output, 'utf8').catch(() => '');
    const child = spawn(command, [join(import.meta.dirname, script), ...args], {
      env: {
        PATH: `${tools}:${process.env['PATH']}`,
        HOME: temp,
        ARTIFACT_ID: RELEASE.artifact,
        RELEASE_VERSION: RELEASE.version,
        RUNNER_TEMP: temp,
        GITHUB_OUTPUT: output,
        GITHUB_REPOSITORY: 'permitio/permit-java',
        GITHUB_RUN_ID: '42',
        GITHUB_SERVER_URL: 'https://github.com',
        MAVEN_GIT_URL: `file://${remote}`,
        SIGNED_DIGEST: /digest=(\w+)\n$/u.exec(outputs)?.[1] ?? '',
        APP_SLUG: 'example-app',
        GH_TOKEN: TOKEN,
        ATTEMPTS: '5',
        DELAY: '0',
      },
    });
    const [stdout, stderr, status] = await Promise.all([
      text(child.stdout),
      text(child.stderr),
      new Promise((resolve) => {
        child.on('close', resolve);
      }),
    ]);
    assert.ok(!`${stdout}${stderr}`.includes(TOKEN));
    return { status, stdout, stderr };
  };
  const succeed = async (script: string, ...args: string[]) => {
    const result = await run(script, ...args);
    assert.equal(result.status, 0, `${script}: ${result.stdout}${result.stderr}`);
    return result.stdout;
  };
  /** Do what the publish job does before it asks for a token. */
  const add = async () => {
    await rm(join(temp, 'maven'), { recursive: true, force: true });
    await succeed('clone-maven.sh');
    await succeed('maven-repository.ts', 'add');
  };
  return {
    temp,
    remote,
    git,
    run,
    succeed,
    add,
    answer,
    published: () => git('ls-tree', '-r', '--name-only', 'main').split('\n'),
    calls: () => readFile(calls, 'utf8'),
  };
}

test('the jobs sign, add and merge a release, and a rerun changes nothing', async (context) => {
  const { temp, remote, git, succeed, add, published, calls } = await setUpGitHub(context);
  await succeed('clone-maven.sh');
  await succeed('maven-repository.ts', 'signatures');
  await succeed('maven-repository.ts', 'manifest');
  await add();
  assert.match(await succeed('publish-maven.sh'), /Merged Add io\.permit:permit-sdk-java:2\.3\.0/u);
  assert.equal(published().length, 35);
  assert.ok(published().every((path) => path.startsWith('public/io/permit/permit-sdk-java/')));
  const jar = execFileSync('git', ['-C', remote, 'show', `main:public/${JAR}`]);
  assert.deepEqual(jar, await readFile(join(temp, 'signed', JAR)));
  assert.match(git('log', '-1', '--format=%an %s', 'main'), /^example-app\[bot\] Add io\.permit/u);
  assert.match(await calls(), /^pr create .*--base main .*actions\/runs\/42$/mu);

  const merged = git('rev-parse', 'main');
  await add();
  assert.match(await succeed('publish-maven.sh'), /already has io\.permit/u);
  assert.equal(git('rev-parse', 'main'), merged);
  // A full rerun signs again, unless it finds the published signatures.
  await rm(join(temp, 'signed'), { recursive: true });
  await succeed('maven-repository.ts', 'signatures');
  const signature = join(temp, 'candidate', `${basename(JAR)}.asc`);
  const reused = await readFile(join(temp, 'signed', `${JAR}.asc`));
  assert.deepEqual(reused, await readFile(signature));
});

test('a release keeps the other versions, which its checkout does not have', async (context) => {
  const { git, succeed, add, published } = await setUpGitHub(context);
  const other = `public/${JAR.replaceAll('2.3.0', '2.2.9')}`;
  const blob = git('hash-object', '-w', '--', join(import.meta.dirname, 'publish-maven.sh'));
  git('update-index', '--add', '--cacheinfo', `100644,${blob},${other}`);
  const tree = git('write-tree');
  const commit = git(...IDENTITY, 'commit-tree', tree, '-m', 'Other');
  git('update-ref', 'refs/heads/main', commit);
  await succeed('maven-repository.ts', 'manifest');
  await add();
  await succeed('publish-maven.sh');
  assert.ok(published().includes(other));
  assert.ok(published().includes(`public/${METADATA}`));
});

test('a rerun uses the pull request of the first attempt', async (context) => {
  const { git, run, succeed, add, answer, calls } = await setUpGitHub(context);
  const start = git('rev-parse', 'main');
  await succeed('maven-repository.ts', 'manifest');
  for (const [state, message] of [
    ['FAILURE', /::error::A check of .*pull\/7 failed/u],
    ['DIRTY', /::error::Another version was published in the meantime/u],
    ['BEHIND', /::error::Another version was published in the meantime/u],
    ['BLOCKED', /::error::.*pull\/7 cannot be merged yet\. Resolve its open conversations/u],
  ] as const) {
    await answer(state);
    await add();
    const result = await run('publish-maven.sh');
    assert.equal(result.status, 1);
    assert.match(result.stdout, message);
    assert.equal(git('rev-parse', 'main'), start);
  }
  await answer('CLEAN');
  await add();
  await succeed('publish-maven.sh');
  assert.notEqual(git('rev-parse', 'main'), start);
  assert.equal((await calls()).match(/^pr create/gmu)?.length, 1);
});

test('files that were not tested are never added', async (context) => {
  const { temp, run, succeed } = await setUpGitHub(context);
  await succeed('maven-repository.ts', 'manifest');
  await succeed('clone-maven.sh');
  await writeFile(join(temp, 'signed', JAR), 'replaced');
  const result = await run('maven-repository.ts', 'add');
  assert.equal(result.status, 1);
  assert.match(result.stdout, /^::error::The files do not match the signed release/mu);
  assert.equal((await run('maven-repository.ts', 'unknown')).status, 1);
});
