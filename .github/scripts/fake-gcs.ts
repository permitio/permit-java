// A local Cloud Storage and public repository for tests. It enforces the production access
// rules: create under two prefixes, replace only the metadata, serve only one prefix.
import { createServer } from 'node:http';
import type { AddressInfo } from 'node:net';
import { buffer } from 'node:stream/consumers';

export const TOKEN = 'fixture-token';

export interface Stored {
  body: Buffer;
  generation: number;
  cacheControl: string;
}

export interface FakeGcs {
  readonly endpoint: string;
  readonly objects: Map<string, Stored>;
  /** Successful writes, in order. */
  readonly written: string[];
  /** Called before each write is checked. Return a status to refuse it, or 0. */
  beforeWrite: (name: string) => number;
  /** Called after each write is stored. Return a status to lose the answer, or 0. */
  afterWrite: (name: string) => number;
  put: (name: string, body: string | Buffer, cacheControl?: string) => void;
  close: () => Promise<void>;
}

interface Answer {
  readonly status: number;
  readonly body?: Buffer | string;
  readonly headers?: Record<string, string>;
}

function partContent(part: string): string {
  return part.slice(part.indexOf('\r\n\r\n') + 4, -2);
}

function parseUpload(type: string, body: Buffer) {
  const boundary = /boundary=(.+)$/u.exec(type)?.[1] ?? '';
  const text = body.toString('latin1');
  const [, metadata = '', media = ''] = text.split(`--${boundary}`);
  return {
    metadata: JSON.parse(partContent(metadata)) as { name: string; cacheControl: string },
    media: Buffer.from(partContent(media), 'latin1'),
  };
}

export async function startFakeGcs(bucket: string): Promise<FakeGcs> {
  const objects = new Map<string, Stored>();
  const written: string[] = [];
  let generation = 1000;

  function put(name: string, body: string | Buffer, cacheControl = ''): void {
    generation += 1;
    objects.set(name, { body: Buffer.from(body), generation, cacheControl });
  }

  function write(name: string, body: Buffer, cacheControl: string, expected: string): Answer {
    const refused = fake.beforeWrite(name);
    if (refused !== 0) return { status: refused };
    const existing = objects.get(name);
    const metadata = /\/maven-metadata\.xml(?:\.(?:asc|md5|sha1|sha256|sha512))?$/u;
    if (!/^(?:io\/permit|staging)\//u.test(name)) return { status: 403 };
    if (existing && !metadata.test(name)) return { status: 403 };
    if (String(existing?.generation ?? 0) !== expected) return { status: 412 };
    put(name, body, cacheControl);
    written.push(name);
    return { status: fake.afterWrite(name) || 200, body: JSON.stringify({ done: true }) };
  }

  function answer(method: string, url: URL, type: string, body: Buffer): Answer {
    const [, api, source = '', target] =
      /^(\/upload)?\/storage\/v1\/b\/[^/]+\/o(?:\/([^/]+))?(?:\/rewriteTo\/b\/[^/]+\/o\/([^/]+))?$/u.exec(
        url.pathname,
      ) ?? [];
    const expected = url.searchParams.get('ifGenerationMatch') ?? 'missing precondition';
    if (method === 'POST' && api) {
      const { metadata, media } = parseUpload(type, body);
      return write(metadata.name, media, metadata.cacheControl, expected);
    }
    const stored = objects.get(decodeURIComponent(source));
    if (!stored) return { status: 404 };
    if (method === 'POST' && target) {
      if (url.searchParams.get('ifSourceGenerationMatch') !== String(stored.generation)) {
        return { status: 412 };
      }
      const { cacheControl } = JSON.parse(body.toString()) as { cacheControl: string };
      return write(decodeURIComponent(target), stored.body, cacheControl, expected);
    }
    return {
      status: 200,
      body: stored.body,
      headers: { 'x-goog-generation': String(stored.generation) },
    };
  }

  function servePublic(path: string): Answer {
    const stored = path.startsWith('io/permit/') ? objects.get(path) : undefined;
    if (!stored) return { status: 404 };
    return { status: 200, body: stored.body };
  }

  const server = createServer(async (request, response) => {
    const url = new URL(request.url ?? '/', 'http://localhost');
    const body = await buffer(request);
    let result: Answer;
    if (!/^(?:\/upload)?\/storage\/v1\//u.test(url.pathname)) {
      result = servePublic(url.pathname.slice(1));
    } else if (request.headers.authorization !== `Bearer ${TOKEN}`) {
      result = { status: 401 };
    } else if (url.pathname.includes(`/b/${bucket}/`)) {
      const type = request.headers['content-type'] ?? '';
      result = answer(request.method ?? 'GET', url, type, body);
    } else {
      result = { status: 404 };
    }
    response.writeHead(result.status, result.headers).end(result.body);
  });
  await new Promise<void>((resolve) => {
    server.listen(0, '127.0.0.1', resolve);
  });
  const { port } = server.address() as AddressInfo;
  const fake: FakeGcs = {
    endpoint: `http://127.0.0.1:${port}`,
    objects,
    written,
    beforeWrite: () => 0,
    afterWrite: () => 0,
    put,
    close: async () => {
      server.closeAllConnections();
      await new Promise((resolve) => {
        server.close(resolve);
      });
    },
  };
  return fake;
}
