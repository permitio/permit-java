// The few Cloud Storage JSON API calls the release needs, each guarded by a generation.
import { setTimeout as delay } from 'node:timers/promises';

const ATTEMPTS = 5;

export interface StoredObject {
  readonly body: Buffer;
  readonly generation: string;
}

export interface Headers {
  readonly cacheControl: string;
  readonly contentType: string;
}

/** 'conflict' means the generation did not match. 'denied' can also mean the object exists. */
export type WriteResult = 'written' | 'conflict' | 'denied';

export interface BucketOptions {
  readonly name: string;
  readonly token: string;
  readonly endpoint?: string;
  readonly retryDelayMs?: number;
}

function writeResult(response: Response, action: string): WriteResult {
  if (response.ok) return 'written';
  if (response.status === 412) return 'conflict';
  if (response.status === 403) return 'denied';
  throw new Error(`Cloud Storage answered ${response.status} to ${action}.`);
}

export class Bucket {
  readonly #name: string;
  readonly #token: string;
  readonly #endpoint: string;
  readonly #retryDelayMs: number;

  constructor(options: BucketOptions) {
    this.#name = options.name;
    this.#token = options.token;
    this.#endpoint = options.endpoint ?? 'https://storage.googleapis.com';
    this.#retryDelayMs = options.retryDelayMs ?? 1000;
  }

  #object(name: string): string {
    return `b/${encodeURIComponent(this.#name)}/o/${encodeURIComponent(name)}`;
  }

  /** Retry lost and temporary failures. A repeated write is safe because of its generation. */
  async #send(url: URL, init: RequestInit, action: string): Promise<Response> {
    for (let attempt = 1; ; attempt += 1) {
      let failure: string;
      try {
        const response = await fetch(url, {
          ...init,
          headers: { ...init.headers, authorization: `Bearer ${this.#token}` },
          redirect: 'error',
          signal: AbortSignal.timeout(120_000),
        });
        // Read the body here so a connection lost halfway is retried too.
        const body = await response.arrayBuffer();
        if (response.status !== 408 && response.status !== 429 && response.status < 500) {
          const { status, headers } = response;
          return new Response(status === 204 ? null : body, { status, headers });
        }
        failure = `status ${response.status}`;
      } catch (error) {
        failure = error instanceof Error ? error.message : String(error);
      }
      if (attempt === ATTEMPTS) {
        throw new Error(`Cloud Storage failed ${ATTEMPTS} times to ${action}: ${failure}.`);
      }
      await delay(this.#retryDelayMs * 2 ** (attempt - 1));
    }
  }

  async read(name: string): Promise<StoredObject | undefined> {
    const url = new URL(`${this.#endpoint}/storage/v1/${this.#object(name)}?alt=media`);
    const response = await this.#send(url, {}, `read ${name}`);
    if (response.status === 404) return undefined;
    const generation = response.headers.get('x-goog-generation');
    if (!response.ok || generation === null) {
      throw new Error(
        `Cloud Storage answered ${response.status} to read ${name}. The upload account needs ` +
          'storage.objects.get and storage.objects.list on the bucket.',
      );
    }
    return { body: Buffer.from(await response.arrayBuffer()), generation };
  }

  /** Write only if the object still has this generation. Generation '0' means it is absent. */
  async write(
    name: string,
    body: Buffer,
    headers: Headers,
    generation: string,
  ): Promise<WriteResult> {
    const url = new URL(
      `${this.#endpoint}/upload/storage/v1/b/${encodeURIComponent(this.#name)}/o`,
    );
    url.searchParams.set('uploadType', 'multipart');
    url.searchParams.set('ifGenerationMatch', generation);
    const boundary = crypto.randomUUID();
    const content = Buffer.concat([
      Buffer.from(
        `--${boundary}\r\ncontent-type: application/json; charset=UTF-8\r\n\r\n` +
          `${JSON.stringify({ name, ...headers })}\r\n` +
          `--${boundary}\r\ncontent-type: ${headers.contentType}\r\n\r\n`,
      ),
      body,
      Buffer.from(`\r\n--${boundary}--\r\n`),
    ]);
    const action = `write ${name}`;
    const init = {
      method: 'POST',
      headers: { 'content-type': `multipart/related; boundary=${boundary}` },
      body: content,
    };
    return writeResult(await this.#send(url, init, action), action);
  }

  /** Copy one exact generation to a name that must not exist yet. */
  async copy(
    source: string,
    generation: string,
    target: string,
    headers: Headers,
  ): Promise<WriteResult> {
    const url = new URL(
      `${this.#endpoint}/storage/v1/${this.#object(source)}/rewriteTo/${this.#object(target)}`,
    );
    url.searchParams.set('ifGenerationMatch', '0');
    url.searchParams.set('ifSourceGenerationMatch', generation);
    const action = `copy ${source} to ${target}`;
    const init = {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify(headers),
    };
    const response = await this.#send(url, init, action);
    const result = writeResult(response, action);
    // A copy inside one bucket and storage class always completes in one request.
    if (result === 'written' && !((await response.json()) as { done?: boolean }).done) {
      throw new Error(`Cloud Storage did not finish the request to ${action}.`);
    }
    return result;
  }
}
