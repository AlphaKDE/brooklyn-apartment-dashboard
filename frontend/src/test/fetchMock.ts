import { vi } from "vitest";

type Handler = (init?: RequestInit) => unknown;

/** Routes fetch calls by "METHOD /path" (query string ignored) and records every call. */
export function mockFetch(routes: Record<string, Handler | unknown>) {
  const calls: { method: string; path: string; body?: unknown }[] = [];
  const fn = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input);
    const path = url.split("?")[0];
    const method = (init?.method ?? "GET").toUpperCase();
    let body: unknown = init?.body;
    if (typeof body === "string") body = JSON.parse(body);
    calls.push({ method, path: url, body });
    const key = `${method} ${path}`;
    if (!(key in routes)) return new Response(JSON.stringify({ error: `no mock for ${key}` }), { status: 500 });
    const r = routes[key];
    const data = typeof r === "function" ? (r as Handler)(init) : r;
    if (data instanceof Response) return data;
    return new Response(JSON.stringify(data ?? {}), { status: 200, headers: { "Content-Type": "application/json" } });
  });
  vi.stubGlobal("fetch", fn);
  return calls;
}
