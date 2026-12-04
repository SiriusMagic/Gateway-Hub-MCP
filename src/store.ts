// The hub's single Durable Object: storage (SQLite, parameterized queries only), global limits,
// and the request handling for /mcp and /admin.
import { DurableObject } from "cloudflare:workers";
import type { Agent, CallStat, HubAdminStore, HubEnv, HubStoreApi, MetricsSummary, Note } from "./modules/types.ts";
import { GLOBAL_PER_MINUTE, serve } from "./serve.ts";
import type { McpFailureGroup, McpReport } from "./admin/mcp-diagnostics.ts";
import { Limiter } from "./auth.ts";

type Row = Record<string, string | number>;
const toNote = (r: Row): Note => ({ id: String(r.id), title: String(r.title), body: String(r.body),
  created: Number(r.created), updated: Number(r.updated) });
const toAgent = (r: Row): Agent => ({ id: String(r.id), name: String(r.name), tokenHash: String(r.token_hash),
  modules: JSON.parse(String(r.modules)), readOnly: r.read_only === 1, paused: r.paused === 1,
  expiresAt: Number(r.expires_at), created: Number(r.created), lastUsed: Number(r.last_used) });
const like = (q: string) => "%" + q.replace(/[\\%_]/g, (c) => "\\" + c) + "%";

export class HubStore extends DurableObject<HubEnv> implements HubStoreApi, HubAdminStore {
  requests = new Limiter(120);   // per caller and minute
  failures = new Limiter(20);    // wrong tokens per caller and minute
  global = new Limiter(GLOBAL_PER_MINUTE);  // every caller together, on /mcp and /admin
  private sql: SqlStorage;

  constructor(ctx: DurableObjectState, env: HubEnv) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.sql.exec(`CREATE TABLE IF NOT EXISTS notes(id TEXT PRIMARY KEY, title TEXT NOT NULL, body TEXT NOT NULL,
      created INTEGER NOT NULL, updated INTEGER NOT NULL)`);
    this.sql.exec("CREATE TABLE IF NOT EXISTS config(key TEXT PRIMARY KEY, value TEXT NOT NULL)");
    this.sql.exec(`CREATE TABLE IF NOT EXISTS agents(id TEXT PRIMARY KEY, name TEXT NOT NULL, token_hash TEXT NOT NULL UNIQUE,
      modules TEXT NOT NULL, read_only INTEGER NOT NULL, paused INTEGER NOT NULL, expires_at INTEGER NOT NULL,
      created INTEGER NOT NULL, last_used INTEGER NOT NULL)`);
    this.sql.exec(`CREATE TABLE IF NOT EXISTS calls(at INTEGER NOT NULL, agent TEXT NOT NULL, tool TEXT NOT NULL,
      ok INTEGER NOT NULL, ms INTEGER NOT NULL)`);
    this.sql.exec("CREATE INDEX IF NOT EXISTS calls_at ON calls(at)");
    this.sql.exec(`CREATE TABLE IF NOT EXISTS mcp_failures(id TEXT PRIMARY KEY, app TEXT NOT NULL, tool TEXT NOT NULL,
      stage TEXT NOT NULL, code TEXT NOT NULL, version TEXT NOT NULL, ms INTEGER NOT NULL, at INTEGER NOT NULL)`);
    this.sql.exec("CREATE INDEX IF NOT EXISTS mcp_failures_at ON mcp_failures(at)");
  }

  fetch(request: Request): Promise<Response> { return serve(request, this.env, this); }

  async getConfig(key: string) {
    const rows = this.sql.exec("SELECT value FROM config WHERE key = ?", key).toArray() as Row[];
    return rows.length ? String(rows[0].value) : null;
  }
  async setConfig(key: string, value: string | null) {
    if (value === null) this.sql.exec("DELETE FROM config WHERE key = ?", key);
    else this.sql.exec("INSERT INTO config(key, value) VALUES(?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value", key, value);
  }
  async notesCreate(title: string, body: string) {
    const now = Date.now(), id = crypto.randomUUID().replace(/-/g, "").slice(0, 16);
    this.sql.exec("INSERT INTO notes(id, title, body, created, updated) VALUES(?, ?, ?, ?, ?)", id, title, body, now, now);
    return { id, title, body, created: now, updated: now };
  }
  async notesList(query: string, limit: number) {
    const rows = query
      ? this.sql.exec("SELECT * FROM notes WHERE title LIKE ? ESCAPE '\\' OR body LIKE ? ESCAPE '\\' ORDER BY updated DESC LIMIT ?",
          like(query), like(query), limit)
      : this.sql.exec("SELECT * FROM notes ORDER BY updated DESC LIMIT ?", limit);
    return (rows.toArray() as Row[]).map(toNote);
  }
  async notesGet(id: string) {
    const rows = this.sql.exec("SELECT * FROM notes WHERE id = ?", id).toArray() as Row[];
    return rows.length ? toNote(rows[0]) : null;
  }
  async notesUpdate(id: string, title: string | null, body: string | null) {
    const current = await this.notesGet(id);
    if (!current) return null;
    const next = { ...current, title: title ?? current.title, body: body ?? current.body, updated: Date.now() };
    this.sql.exec("UPDATE notes SET title = ?, body = ?, updated = ? WHERE id = ?", next.title, next.body, next.updated, id);
    return next;
  }
  async notesDelete(id: string) {
    return this.sql.exec("DELETE FROM notes WHERE id = ?", id).rowsWritten > 0;
  }
  async notesCount() {
    return Number((this.sql.exec("SELECT COUNT(*) AS n FROM notes").one() as Row).n);
  }

  // ---- agents (only the SHA-256 of each token is stored) ----
  async agentsCreate(a: Agent) {
    this.sql.exec("INSERT INTO agents VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?)", a.id, a.name, a.tokenHash, JSON.stringify(a.modules),
      a.readOnly ? 1 : 0, a.paused ? 1 : 0, a.expiresAt, a.created, a.lastUsed);
  }
  async agentsList() {
    return (this.sql.exec("SELECT * FROM agents ORDER BY created DESC").toArray() as Row[]).map(toAgent);
  }
  async agentByHash(hash: string) {
    const rows = this.sql.exec("SELECT * FROM agents WHERE token_hash = ?", hash).toArray() as Row[];
    return rows.length ? toAgent(rows[0]) : null;
  }
  async agentsSet(id: string, changes: { paused?: boolean; lastUsed?: number }) {
    if (changes.paused !== undefined) this.sql.exec("UPDATE agents SET paused = ? WHERE id = ?", changes.paused ? 1 : 0, id);
    if (changes.lastUsed !== undefined) this.sql.exec("UPDATE agents SET last_used = ? WHERE id = ?", changes.lastUsed, id);
  }
  async agentsDelete(id: string) {
    return this.sql.exec("DELETE FROM agents WHERE id = ?", id).rowsWritten > 0;
  }

  async mcpReport(report: McpReport) {
    const now = Date.now();
    this.sql.exec("INSERT OR IGNORE INTO mcp_failures VALUES (?, ?, ?, ?, ?, ?, ?, ?)", report.id, report.app, report.tool,
      report.stage, report.code, report.version, report.ms, now);
    this.sql.exec("DELETE FROM mcp_failures WHERE at < ?", now - 30 * 86_400_000);
  }

  async mcpFailures(): Promise<McpFailureGroup[]> {
    const rows = this.sql.exec(`SELECT app, tool, stage, code, COUNT(*) AS count, MAX(at) AS last FROM mcp_failures
      WHERE at >= ? GROUP BY app, tool, stage, code ORDER BY count DESC, last DESC LIMIT 50`, Date.now() - 30 * 86_400_000).toArray();
    return rows.map((r) => ({ app: String(r.app), tool: String(r.tool), stage: String(r.stage), code: String(r.code),
      count: Number(r.count), last: Number(r.last) }));
  }

  // ---- metrics: one row per tool call, kept 30 days ----
  private recorded = 0;
  async metricsRecord(agent: string, tool: string, ok: boolean, ms: number) {
    const now = Date.now();
    this.sql.exec("INSERT INTO calls VALUES(?, ?, ?, ?, ?)", now, agent, tool, ok ? 1 : 0, Math.max(0, Math.round(ms)));
    if (++this.recorded % 200 === 1) this.sql.exec("DELETE FROM calls WHERE at < ?", now - 30 * 86_400_000);
  }
  async metricsSummary(since: number): Promise<MetricsSummary> {
    const total = this.sql.exec("SELECT COUNT(*) AS calls, COALESCE(SUM(1 - ok), 0) AS errors FROM calls WHERE at >= ?", since).one() as Row;
    const group = (expr: string): CallStat[] => (this.sql.exec(`SELECT ${expr} AS name, COUNT(*) AS calls, SUM(1 - ok) AS errors,
      AVG(ms) AS avg FROM calls WHERE at >= ? GROUP BY name ORDER BY calls DESC LIMIT 50`, since).toArray() as Row[])
      .map((r) => ({ name: String(r.name), calls: Number(r.calls), errors: Number(r.errors), avgMs: Number(r.avg) }));
    return { since, calls: Number(total.calls), errors: Number(total.errors), byAgent: group("agent"),
      // The app is the tool's prefix, up to and including the first "_".
      byApp: group("substr(tool, 1, instr(tool, '_'))"), byTool: group("tool") };
  }
}
