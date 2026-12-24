// Creates and deletes the scratch environments of the live tests, and finds those left behind.
//
//   scratch-env.ts create <leg>  creates javasdk-ci-<run>-<attempt>-<leg> and exports its API key
//   scratch-env.ts delete        deletes it, and each environment that a scenario named after it
//   scratch-env.ts sweep         lists those older than 6 hours; deletes them if
//                                SCRATCH_ENV_SWEEP is "delete"
//
// PERMIT_LIVE_PROJECT_KEY is a project-level API key. The API can find a deleted environment by its
// key for up to an hour (PER-16343). So no key is used twice, and every request names the ID.
//
// Exit codes: 0 done, 1 the API refused or an environment stayed, 2 an input is invalid.
import { appendFile } from 'node:fs/promises';
import { annotation, InputError, type Io, matching, processIo, required } from '#ci/slack.ts';

const PREFIX = 'javasdk-ci';
const LEG = /^[a-z]{1,16}$/u;
const OWN_KEY = new RegExp(`^${PREFIX}-\\d+-\\d+-[a-z]+(?:-[a-z0-9-]+)?$`, 'u');
// The API writes its IDs without dashes, and takes both forms.
const UUID = /^[0-9a-f]{8}(?:-?[0-9a-f]{4}){3}-?[0-9a-f]{12}$/u;
const API_KEY = /^[\w.-]+$/u;
const PAGE_SIZE = 100;
const SWEEP_AGE_MS = 6 * 60 * 60 * 1000;
const REQUEST_TIMEOUT_MS = 30_000;
const REQUEST_ATTEMPTS = 4;
const MAX_RETRY_AFTER_MS = 60_000;
const DELETE_LIMIT_MS = 150_000;
const DELETE_MAX_DELAY_MS = 30_000;
const TRANSIENT = new Set([408, 429, 500, 502, 503, 504]);

interface ToolIo extends Io {
  readonly now: () => number;
}

interface Environment {
  readonly id: string;
  readonly key: string;
  readonly createdAt: number;
}

interface Reply {
  readonly status: number;
  readonly data: unknown;
}

/** The API did not do what was asked. The message never holds a reply, which can hold a key. */
class ApiError extends Error {
  override name = 'ApiError';
  readonly status: number;
  constructor(message: string, status = 0) {
    super(message);
    this.status = status;
  }
}

type Api = (method: 'GET' | 'POST' | 'DELETE', path: string, body?: unknown) => Promise<Reply>;

function field(data: unknown, name: string): unknown {
  return typeof data === 'object' && data !== null ? Reflect.get(data, name) : undefined;
}

function apiUrl(io: ToolIo): string {
  const url = matching(io.env, 'PERMIT_LIVE_API_URL', /^https?:\/\/[\w.:-]+$/u);
  if (!url.startsWith('https:') && !/^http:\/\/(?:127\.0\.0\.1|localhost)(?::|$)/u.test(url)) {
    throw new InputError('PERMIT_LIVE_API_URL must be https, or http on this machine.');
  }
  return url;
}

/** Sends a request. Only a request that can be repeated safely is tried again. */
function connect(io: ToolIo): Api {
  const base = apiUrl(io);
  const authorization = `Bearer ${required(io.env, 'PERMIT_LIVE_PROJECT_KEY')}`;
  return async (method, path, body) => {
    const attempts = method === 'POST' ? 1 : REQUEST_ATTEMPTS;
    for (let attempt = 1; ; attempt += 1) {
      let status = 0;
      let delay = 1000 * 2 ** attempt;
      try {
        const response = await io.fetch(new URL(`${base}${path}`), {
          method,
          redirect: 'error',
          signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS),
          headers: { authorization, 'content-type': 'application/json' },
          ...(body === undefined ? {} : { body: JSON.stringify(body) }),
        });
        ({ status } = response);
        if (!TRANSIENT.has(status)) {
          const text = await response.text();
          return { status, data: response.ok && text !== '' ? JSON.parse(text) : null };
        }
        const after = Number(response.headers.get('retry-after') ?? 0) * 1000;
        if (after > 0) delay = Math.min(after, MAX_RETRY_AFTER_MS);
      } catch {
        status = 0;
      }
      if (attempt === attempts) {
        const outcome = status === 0 ? 'got no usable reply' : `answered ${status}`;
        throw new ApiError(`${method} ${path} ${outcome}.`, status);
      }
      await io.sleep(delay);
    }
  };
}

function expectOk(reply: Reply, what: string): unknown {
  if (reply.status >= 200 && reply.status < 300) return reply.data;
  const hint =
    reply.status === 401 || reply.status === 403
      ? ' PERMIT_LIVE_PROJECT_KEY must be a project-level API key of the CI project.'
      : '';
  throw new ApiError(`${what} answered ${reply.status}.${hint}`, reply.status);
}

async function findProject(api: Api): Promise<string> {
  const scope = expectOk(await api('GET', '/v2/api-key/scope'), 'The scope of the API key');
  const project = field(scope, 'project_id');
  if (typeof project !== 'string' || !UUID.test(project) || field(scope, 'environment_id')) {
    throw new ApiError('PERMIT_LIVE_PROJECT_KEY is not a project-level API key.');
  }
  return project;
}

function parseEnvironment(data: unknown): Environment {
  const [id, key] = [field(data, 'id'), field(data, 'key')];
  if (typeof id !== 'string' || !UUID.test(id) || typeof key !== 'string') {
    throw new ApiError('The API returned an environment without an ID or a key.');
  }
  return { id, key, createdAt: Date.parse(String(field(data, 'created_at'))) };
}

async function listEnvironments(api: Api, project: string): Promise<Environment[]> {
  const found: Environment[] = [];
  for (let page = 1; ; page += 1) {
    const path = `/v2/projects/${project}/envs?page=${page}&per_page=${PAGE_SIZE}`;
    const data = expectOk(await api('GET', path), 'The list of environments');
    if (!Array.isArray(data)) throw new ApiError('The list of environments is not a list.');
    found.push(...data.map((item) => parseEnvironment(item)));
    if (data.length < PAGE_SIZE) return found;
  }
}

async function create(io: ToolIo, leg: string): Promise<void> {
  if (!LEG.test(leg)) throw new InputError('The leg must be 1 to 16 lowercase letters.');
  const run = matching(io.env, 'GITHUB_RUN_ID', /^\d+$/u);
  const attempt = matching(io.env, 'GITHUB_RUN_ATTEMPT', /^\d+$/u);
  const exports = required(io.env, 'GITHUB_ENV');
  const key = `${PREFIX}-${run}-${attempt}-${leg}`;
  const api = connect(io);
  const project = await findProject(api);
  // Export the key before the request, so that the delete step finds the environment even if the
  // reply is lost.
  await appendFile(exports, `PERMIT_LIVE_ENV_KEY=${key}\n`);
  const description = 'Live tests of the Java SDK. Deleted when the CI job ends.';
  const body = { key, name: key, description };
  const created = await api('POST', `/v2/projects/${project}/envs`, body);
  const environment = parseEnvironment(expectOk(created, 'The create of the environment'));
  if (environment.key !== key) throw new ApiError('The API created an environment of another key.');
  const path = `/v2/api-key/${project}/${environment.id}`;
  const secret = field(expectOk(await api('GET', path), 'The API key'), 'secret');
  if (typeof secret !== 'string' || !API_KEY.test(secret)) {
    throw new ApiError('The API returned no usable API key for the environment.');
  }
  io.log(`::add-mask::${secret}`);
  await appendFile(
    exports,
    `PERMIT_LIVE_ENV_ID=${environment.id}\nPERMIT_LIVE_PROJECT_ID=${project}\n` +
      `PERMIT_LIVE_ENV_API_KEY=${secret}\n`,
  );
  io.log(`Created the environment ${key}.`);
}

/**
 * One pass of a delete: whether the environment, and those named after it, were gone before the
 * pass. Adds the ID of each one that the list shows to `ids`.
 */
async function deletePass(api: Api, project: string, key: string, ids: Set<string>) {
  const isOwn = (environment: Environment) =>
    environment.key === key || environment.key.startsWith(`${key}-`);
  for (const environment of await listEnvironments(api, project)) {
    if (isOwn(environment)) ids.add(environment.id);
  }
  let gone = true;
  for (const id of ids) {
    const path = `/v2/projects/${project}/envs/${id}`;
    const reply = await api('GET', path);
    if (reply.status !== 404) {
      gone = false;
      if (!isOwn(parseEnvironment(expectOk(reply, 'The environment')))) {
        throw new InputError(`The environment ${id} is not ${key}.`);
      }
      const deleted = await api('DELETE', path);
      if (deleted.status !== 404) expectOk(deleted, 'The delete of the environment');
    }
  }
  return gone;
}

/** Deletes until two passes in a row find nothing, as other runs can move the pages of a list. */
async function remove(io: ToolIo, api: Api, project: string, key: string, id?: string) {
  const ids = new Set(id === undefined ? [] : [id]);
  const deadline = io.now() + DELETE_LIMIT_MS;
  let clean = 0;
  let problem = 'It was still there after the delete.';
  for (let delay = 2000; ; delay = Math.min(delay * 2, DELETE_MAX_DELAY_MS)) {
    try {
      clean = (await deletePass(api, project, key, ids)) ? clean + 1 : 0;
      if (clean === 2) return;
    } catch (error) {
      if (!(error instanceof ApiError) || error.status === 401 || error.status === 403) throw error;
      clean = 0;
      problem = error.message;
    }
    if (io.now() >= deadline) throw new ApiError(`The environment ${key} stayed. ${problem}`);
    await io.sleep(delay);
  }
}

async function deleteScratch(io: ToolIo): Promise<void> {
  const { env } = io;
  if (!env['PERMIT_LIVE_ENV_KEY']) {
    io.log('No environment was created, so there is none to delete.');
    return;
  }
  const key = matching(env, 'PERMIT_LIVE_ENV_KEY', OWN_KEY);
  const id = env['PERMIT_LIVE_ENV_ID'] ? matching(env, 'PERMIT_LIVE_ENV_ID', UUID) : undefined;
  const api = connect(io);
  try {
    await remove(io, api, await findProject(api), key, id);
  } catch (error) {
    if (error instanceof Error) {
      io.log(annotation('warning', 'Scratch environment not deleted', `${key}: ${error.message}`));
      const line = `The scratch environment \`${key}\` was not deleted. See CONTRIBUTING.md.\n`;
      await appendFile(required(env, 'GITHUB_STEP_SUMMARY'), line);
    }
    throw error;
  }
  io.log(`Deleted the environment ${key}.`);
}

async function sweep(io: ToolIo): Promise<void> {
  const [output, summary] = [
    required(io.env, 'GITHUB_OUTPUT'),
    required(io.env, 'GITHUB_STEP_SUMMARY'),
  ];
  const mode = io.env['SCRATCH_ENV_SWEEP'] === 'delete' ? 'delete' : 'list';
  const api = connect(io);
  const project = await findProject(api);
  const found = (await listEnvironments(api, project)).filter(
    ({ key, createdAt }) => OWN_KEY.test(key) && createdAt < io.now() - SWEEP_AGE_MS,
  );
  const failures: string[] = [];
  const rows = ['| Environment | Result |', '| --- | --- |'];
  for (const { id, key } of found) {
    let result = 'Left. Deletes are off.';
    if (mode === 'delete') {
      try {
        await remove(io, api, project, key, id);
        result = 'Deleted';
      } catch (error) {
        if (!(error instanceof ApiError)) throw error;
        failures.push(key);
        result = error.message;
      }
    }
    rows.push(`| \`${key}\` | ${result} |`);
  }
  const deleted = mode === 'delete' ? found.length - failures.length : 0;
  await appendFile(
    output,
    `mode=${mode}\nfound=${found.length}\ndeleted=${deleted}\nfailed=${failures.length}\n`,
  );
  await appendFile(
    summary,
    found.length === 0 ? 'No scratch environment was left behind.\n' : `${rows.join('\n')}\n`,
  );
  io.log(`Found ${found.length} old scratch environments and deleted ${deleted}.`);
  if (failures.length > 0) throw new ApiError(`${failures.length} environments stayed.`);
}

export async function main(args: readonly string[], io: ToolIo): Promise<number> {
  const [command, leg] = args;
  try {
    if (command === 'create' && leg !== undefined && args.length === 2) await create(io, leg);
    else if (command === 'delete' && args.length === 1) await deleteScratch(io);
    else if (command === 'sweep' && args.length === 1) await sweep(io);
    else throw new InputError('Usage: scratch-env.ts create <leg> | delete | sweep');
    return 0;
  } catch (error) {
    if (!(error instanceof InputError) && !(error instanceof ApiError)) throw error;
    io.log(annotation('error', 'Scratch environment', error.message));
    return error instanceof InputError ? 2 : 1;
  }
}

if (import.meta.main) {
  process.exitCode = await main(process.argv.slice(2), { ...processIo(), now: Date.now });
}
