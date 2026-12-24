// A local Permit API for the tests of scratch-env.ts. It finds an environment by its ID
// only, because the real one can answer a lookup by key with a deleted environment (PER-16343).
import { createServer } from 'node:http';
import type { AddressInfo } from 'node:net';
import { json } from 'node:stream/consumers';

export const PROJECT_KEY = 'permit_key_FAKE_project';
export const ENVIRONMENT_SECRET = 'permit_key_FAKE_environment';
export const PROJECT_ID = '00000000000040008000000000000001';

export interface StoredEnvironment {
  readonly id: string;
  readonly key: string;
  readonly created_at?: string;
}

export interface Answer {
  readonly status: number;
  readonly body?: unknown;
  readonly headers?: Record<string, string>;
}

export interface FakePermit {
  readonly url: string;
  readonly environments: Map<string, StoredEnvironment>;
  /** Every request as `METHOD /path`, in order. */
  readonly requests: string[];
  /** What the scope of the key is. */
  scope: Record<string, unknown>;
  /** Called before a request is handled. An answer replaces the handling. */
  before: (request: string) => Answer | null;
  /** Called after a request is handled. An answer replaces the reply; 0 cuts the connection. */
  after: (request: string) => Answer | null;
  add: (key: string, createdAt?: string) => StoredEnvironment;
  close: () => Promise<void>;
}

export async function startFakePermit(): Promise<FakePermit> {
  const environments = new Map<string, StoredEnvironment>();
  let next = 100;

  function add(key: string, createdAt?: string): StoredEnvironment {
    next += 1;
    const id = `00000000000040008000000000000${next}`;
    const environment = { id, key, ...(createdAt === undefined ? {} : { created_at: createdAt }) };
    environments.set(id, environment);
    return environment;
  }

  function handle(method: string, url: URL, body: unknown): Answer {
    if (url.pathname === '/v2/api-key/scope') return { status: 200, body: fake.scope };
    const secret = new RegExp(`^/v2/api-key/${PROJECT_ID}/([^/]+)$`, 'u').exec(url.pathname);
    if (secret) {
      const found = environments.has(secret[1] ?? '');
      return found ? { status: 200, body: { secret: ENVIRONMENT_SECRET } } : { status: 404 };
    }
    const [, id] =
      new RegExp(`^/v2/projects/${PROJECT_ID}/envs(?:/([^/]+))?$`, 'u').exec(url.pathname) ?? [];
    if (id === undefined) {
      if (method === 'POST') {
        const environment = add((body as { key: string }).key, new Date().toISOString());
        return { status: 200, body: { ...environment, project_id: PROJECT_ID } };
      }
      const page = Number(url.searchParams.get('page'));
      const size = Number(url.searchParams.get('per_page'));
      const all = [...environments.values()];
      return { status: 200, body: all.slice((page - 1) * size, page * size) };
    }
    const environment = environments.get(id);
    if (!environment) return { status: 404 };
    if (method === 'DELETE') {
      environments.delete(id);
      return { status: 204 };
    }
    return { status: 200, body: environment };
  }

  const server = createServer(async (request, response) => {
    const url = new URL(request.url ?? '/', 'http://localhost');
    const method = request.method ?? 'GET';
    const body = method === 'POST' ? await json(request) : null;
    const line = `${method} ${url.pathname}`;
    fake.requests.push(line);
    let answer = fake.before(line);
    if (request.headers.authorization !== `Bearer ${PROJECT_KEY}`) answer = { status: 401 };
    answer ??= handle(method, url, body);
    answer = fake.after(line) ?? answer;
    if (answer.status === 0) {
      request.socket.destroy();
      return;
    }
    const text = answer.body === undefined ? undefined : JSON.stringify(answer.body);
    response.writeHead(answer.status, answer.headers).end(text);
  });
  await new Promise<void>((resolve) => {
    server.listen(0, '127.0.0.1', resolve);
  });
  const { port } = server.address() as AddressInfo;
  const fake: FakePermit = {
    url: `http://127.0.0.1:${port}`,
    environments,
    requests: [],
    scope: { organization_id: 'org', project_id: PROJECT_ID, environment_id: null },
    before: () => null,
    after: () => null,
    add,
    close: async () => {
      server.closeAllConnections();
      await new Promise((resolve) => {
        server.close(resolve);
      });
    },
  };
  return fake;
}
