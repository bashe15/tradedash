import createClient, { type Middleware } from "openapi-fetch";
import type { components, paths } from "./schema";

/** RFC 9457 problem returned by the backend, or a network failure (status 0). */
export class ApiError extends Error {
  readonly status: number;
  readonly title: string;

  constructor(status: number, title: string, detail: string) {
    super(detail);
    this.name = "ApiError";
    this.status = status;
    this.title = title;
  }
}

type Problem = components["schemas"]["Problem"];

let client = createClient<paths>({ baseUrl: "" });

/**
 * Point the client at the backend. Web uses "" (same origin, nginx or Vite proxies /api);
 * React Native passes an absolute URL such as "http://192.168.1.10:8080".
 */
export function configureApi(options: { baseUrl: string; middleware?: Middleware[] }): void {
  client = createClient<paths>({ baseUrl: options.baseUrl });
  options.middleware?.forEach((m) => client.use(m));
}

export function api() {
  return client;
}

/** Unwraps an openapi-fetch result: returns data, or throws ApiError with the problem's detail. */
export async function unwrap<T>(
  promise: Promise<{ data?: T; error?: unknown; response: { status: number; statusText: string } }>,
): Promise<T> {
  let result: Awaited<typeof promise>;
  try {
    result = await promise;
  } catch (e) {
    throw new ApiError(0, "Network error", e instanceof Error ? e.message : "Could not reach the server");
  }
  const { data, error, response } = result;
  if (error !== undefined || !isOk(response.status)) {
    const problem = (typeof error === "object" && error !== null ? error : {}) as Partial<Problem>;
    throw new ApiError(
      response.status,
      problem.title ?? response.statusText,
      problem.detail ?? (typeof error === "string" && error ? error : `Request failed (${response.status})`),
    );
  }
  return data as T;
}

function isOk(status: number) {
  return status >= 200 && status < 300;
}
