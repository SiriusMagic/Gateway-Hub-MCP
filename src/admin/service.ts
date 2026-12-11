// What the owner can do, shared by the HTML panel (actions.ts) and the JSON API (api.ts) used by
// the Android app. Validation lives here, once.
import { type Agent, type HubAdminStore, type HubModule, type HubStoreApi, ToolError } from "../modules/types.ts";
import { MAX_AGENTS, agentStatus, newAgentToken, newId, sha256Hex } from "../agents.ts";

export type AdminStore = HubStoreApi & HubAdminStore;
export const DAY = 86_400_000;
/** A link used in the last 5 minutes counts as connected now (lastUsed is saved at most once a minute). */
export const ONLINE_MS = 5 * 60_000;
/** «Cerrar el hub»: while on, /mcp answers no one, not even the owner token. The owner API keeps working. */
export const LOCKDOWN = "hub.lockdown";
/** When the owner token was last used on /mcp (an AI connected with it). */
export const OWNER_LAST_USED = "owner.last_used";

export const isLocked = async (store: HubStoreApi) => (await store.getConfig(LOCKDOWN)) === "1";

export async function setLockdown(store: HubStoreApi, on: boolean) { await store.setConfig(LOCKDOWN, on ? "1" : null); }

/** An agent as the owner sees it: never its token hash. [online]: it called in the last 5 minutes. */
export const publicAgent = (a: Agent, now = Date.now(), callsHour = 0) => ({ id: a.id, name: a.name, modules: a.modules,
  readOnly: a.readOnly, paused: a.paused, status: agentStatus(a, now), expiresAt: a.expiresAt, created: a.created,
  lastUsed: a.lastUsed, online: !a.paused && a.lastUsed > 0 && now - a.lastUsed <= ONLINE_MS, callsHour });

export async function overview(store: AdminStore, modules: HubModule[], version: string) {
  const now = Date.now();
  const hour = new Map((await store.metricsSummary(now - 3_600_000)).byAgent.map((s) => [s.name, s.calls]));
  const ownerLast = Number(await store.getConfig(OWNER_LAST_USED) ?? 0);
  return {
    version,
    lockdown: await isLocked(store),
    modules: modules.map((m) => ({ prefix: m.prefix, title: m.title, summary: m.summary })),
    owner: { lastUsed: ownerLast, online: ownerLast > 0 && now - ownerLast <= ONLINE_MS, callsHour: hour.get("owner") ?? 0 },
    agents: (await store.agentsList()).map((a) => publicAgent(a, now, hour.get(a.id) ?? 0)),
    metrics: { day: await store.metricsSummary(now - DAY), week: await store.metricsSummary(now - 7 * DAY) },
  };
}

export interface NewAgent { name: string; apps: string[]; readOnly: boolean; days: number }

/** Creates an agent; its secret link is returned once and only its SHA-256 is stored. */
export async function createAgent(store: AdminStore, modules: HubModule[], origin: string, input: NewAgent) {
  const name = String(input.name ?? "").trim().slice(0, 40);
  if (!name) throw new ToolError("INVALID_ARGUMENT", "Ponle un nombre al agente.");
  if ((await store.agentsList()).length >= MAX_AGENTS) throw new ToolError("LIMIT", `Máximo ${MAX_AGENTS} agentes.`);
  const known = new Set(modules.map((m) => m.prefix));
  const apps = [...new Set((Array.isArray(input.apps) ? input.apps : []).map(String))].filter((p) => known.has(p));
  if (!apps.length) throw new ToolError("INVALID_ARGUMENT", "Elige al menos una app.");
  const days = Math.min(365, Math.max(0, Math.floor(Number(input.days) || 0)));
  const secret = newAgentToken(), now = Date.now();
  const agent: Agent = { id: newId(), name, tokenHash: await sha256Hex(secret), modules: apps.length === known.size ? ["*"] : apps,
    readOnly: input.readOnly === true, paused: false, expiresAt: days ? now + days * DAY : 0, created: now, lastUsed: 0 };
  await store.agentsCreate(agent);
  return { agent: publicAgent(agent, now), token: secret, url: `${origin}/mcp?token=${secret}` };
}

export async function setPaused(store: AdminStore, id: string, paused: boolean): Promise<boolean> {
  if (!(await store.agentsList()).some((a) => a.id === id)) return false;
  await store.agentsSet(id, { paused });
  return true;
}

/** «Pausar todos»: every agent link stops at once (each can be resumed later). How many were paused now. */
export async function pauseAll(store: AdminStore): Promise<number> {
  const active = (await store.agentsList()).filter((a) => !a.paused);
  for (const a of active) await store.agentsSet(a.id, { paused: true });
  return active.length;
}

const CHAT_KEY = "hub.chat";
const MAX_CHAT = 50;

export interface ChatMsg { role: "user" | "hub"; text: string; ts: number }

export async function chatHistory(store: HubStoreApi): Promise<ChatMsg[]> {
  const raw = await store.getConfig(CHAT_KEY);
  if (!raw) return [];
  return JSON.parse(raw) as ChatMsg[];
}

export async function chatSend(store: HubStoreApi, text: string): Promise<ChatMsg[]> {
  const msg = text.trim().slice(0, 500);
  if (!msg) return chatHistory(store);
  const history = await chatHistory(store);
  history.push({ role: "user", text: msg, ts: Date.now() });
  history.push({ role: "hub", text: "Recibido.", ts: Date.now() });
  const trimmed = history.slice(-MAX_CHAT);
  await store.setConfig(CHAT_KEY, JSON.stringify(trimmed));
  return trimmed;
}

export async function chatClear(store: HubStoreApi): Promise<void> {
  await store.setConfig(CHAT_KEY, null);
}
