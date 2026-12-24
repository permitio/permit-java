/** An input or a report that a script cannot use. The message says which. */
export class InputError extends Error {
  override name = 'InputError';
}

export type Env = Readonly<Record<string, string | undefined>>;

export function required(env: Env, name: string): string {
  const value = env[name];
  if (value === undefined || value === '') {
    throw new InputError(`${name} is not set.`);
  }
  return value;
}

export function matching(env: Env, name: string, pattern: RegExp): string {
  const value = required(env, name);
  if (!pattern.test(value)) {
    throw new InputError(`${name} is not in the expected form.`);
  }
  return value;
}

export interface Io {
  readonly env: Env;
  readonly fetch: (url: URL, init: RequestInit) => Promise<Response>;
  readonly sleep: (ms: number) => Promise<void>;
  readonly log: (line: string) => void;
}

/** A workflow command's data, with the characters that would end it escaped. */
export function annotation(
  kind: 'error' | 'warning' | 'notice',
  title: string,
  message: string,
): string {
  const data = message.replaceAll('%', '%25').replaceAll('\r', '%0D').replaceAll('\n', '%0A');
  return `::${kind} title=${title}::${data}`;
}

/** The I/O a script runs with in a workflow step. */
export function processIo(): Io {
  return {
    env: process.env,
    fetch: (url, init) => fetch(url, init),
    sleep: (ms) =>
      new Promise((resolve) => {
        setTimeout(resolve, ms);
      }),
    log: (line) => console.log(line),
  };
}
