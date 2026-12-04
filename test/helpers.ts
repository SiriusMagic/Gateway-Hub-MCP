import type { McpFailureGroup, McpReport } from "../src/admin/mcp-diagnostics.ts";
import type { Agent, CallStat, HubAdminStore, HubStoreApi, MetricsSummary, Note } from "../src/modules/types.ts";
import { Limiter } from "../src/auth.ts";
import { serve } from "../src/serve.ts";

export const TOKEN = "hub_test_Q7vX2pL9mZ4rT8wK1nB6cY3hD5sF0gJe";

export class MemoryStore implements HubStoreApi, HubAdminStore {
  requests = new Limiter(120);
  failures = new Limiter(20);
  global = new Limiter(600);
  config = new Map<string, string>();
  notes = new Map<string, Note>();
  private seq = 0;
  async getConfig(k: string) { return this.config.get(k) ?? null; }
  async setConfig(k: string, v: string | null) { if (v === null) this.config.delete(k); else this.config.set(k, v); }
  async notesCreate(title: string, body: string) {
    const now = Date.now() + this.seq, id = `note${String(++this.seq).padStart(8, "0")}`;
    const n = { id, title, body, created: now, updated: now }; this.notes.set(id, n); return n;
  }
  async notesList(q: string, limit: number) {
    return [...this.notes.values()].filter((n) => !q || n.title.includes(q) || n.body.includes(q))
      .sort((a, b) => b.updated - a.updated).slice(0, limit);
  }
  async notesGet(id: string) { return this.notes.get(id) ?? null; }
  async notesUpdate(id: string, title: string | null, body: string | null) {
    const n = this.notes.get(id); if (!n) return null;
    const next = { ...n, title: title ?? n.title, body: body ?? n.body, updated: Date.now() + ++this.seq };
    this.notes.set(id, next); return next;
  }
  async notesDelete(id: string) { return this.notes.delete(id); }
  async notesCount() { return this.notes.size; }
  agents = new Map<string, Agent>();
  calls: { at: number; agent: string; tool: string; ok: boolean; ms: number }[] = [];
  async agentsCreate(a: Agent) { this.agents.set(a.id, { ...a }); }
  async agentsList() { return [...this.agents.values()].sort((a, b) => b.created - a.created); }
  async agentByHash(h: string) { return [...this.agents.values()].find((a) => a.tokenHash === h) ?? null; }
  async agentsSet(id: string, c: Partial<Agent>) { const a = this.agents.get(id); if (a) Object.assign(a, c); }
  async agentsDelete(id: string) { return this.agents.delete(id); }
  async metricsRecord(agent: string, tool: string, ok: boolean, ms: number) { this.calls.push({ at: Date.now(), agent, tool, ok, ms }); }
  reports = new Map<string, McpReport>();
  async mcpReport(report: McpReport) { if (!this.reports.has(report.id)) this.reports.set(report.id, report); }
  async mcpFailures(): Promise<McpFailureGroup[]> {
    const counts = new Map<string, McpFailureGroup>();
    for (const { app, tool, stage, code } of this.reports.values()) {
      const key = [app, tool, stage, code].join("/");
      const group = counts.get(key) ?? { app, tool, stage, code, count: 0, last: 0 };
      group.count++;
      counts.set(key, group);
    }
    return [...counts.values()];
  }
  async metricsSummary(since: number): Promise<MetricsSummary> {
    const rows = this.calls.filter((c) => c.at >= since);
    const group = (key: (c: typeof rows[0]) => string): CallStat[] => {
      const m = new Map<string, CallStat>();
      for (const c of rows) { const k = key(c), g = m.get(k) ?? { name: k, calls: 0, errors: 0, avgMs: 0 };
        g.avgMs = (g.avgMs * g.calls + c.ms) / (g.calls + 1); g.calls++; if (!c.ok) g.errors++; m.set(k, g); }
      return [...m.values()].sort((a, b) => b.calls - a.calls);
    };
    return { since, calls: rows.length, errors: rows.filter((c) => !c.ok).length, byAgent: group((c) => c.agent),
      byApp: group((c) => c.tool.slice(0, c.tool.indexOf("_") + 1)), byTool: group((c) => c.tool) };
  }
}

/** The hub never fetches anything: a fetch in a test is a failure. */
const noFetch = (async () => { throw new Error("the hub must not fetch"); }) as typeof fetch;

export function hub(store = new MemoryStore(), fetcher: typeof fetch = noFetch) {
  const env = { HUB_TOKEN: TOKEN };
  return {
    store,
    async rpc(method: string, params: unknown = {}, token: string | null = TOKEN, ip = "1.1.1.1") {
      const headers: Record<string, string> = { "Content-Type": "application/json", "CF-Connecting-IP": ip };
      if (token) headers.Authorization = `Bearer ${token}`;
      const response = await serve(new Request("https://hub.example/mcp", { method: "POST", headers,
        body: JSON.stringify({ jsonrpc: "2.0", id: 7, method, params }) }), env, store, fetcher);
      return { status: response.status, body: response.status === 202 ? null : await response.json() as any, response };
    },
    async api(method: string, path: string, body?: unknown, token: string | null = TOKEN, ip = "1.1.1.1") {
      const headers: Record<string, string> = { "CF-Connecting-IP": ip, "Content-Type": "application/json" };
      if (token) headers.Authorization = `Bearer ${token}`;
      const response = await serve(new Request(`https://hub.example/api/admin${path}`, { method, headers,
        body: body === undefined ? undefined : JSON.stringify(body) }), env, store, fetcher);
      return { status: response.status, body: await response.json() as any, response };
    },
    async admin(fields: Record<string, string | string[]>, ip = "1.1.1.1") {
      const body = new URLSearchParams();
      for (const [k, v] of Object.entries(fields)) for (const x of [v].flat()) body.append(k, x);
      const response = await serve(new Request("https://hub.example/admin", { method: "POST",
        headers: { "CF-Connecting-IP": ip }, body }), env, store, fetcher);
      return { status: response.status, html: await response.text() };
    },
  };
}
