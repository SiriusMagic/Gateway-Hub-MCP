// Sections of the admin panel. Every value shown goes through esc().
import type { Agent, CallStat, HubModule, MetricsSummary } from "../modules/types.ts";
import { agentStatus } from "../agents.ts";
import { ONLINE_MS } from "./service.ts";
import { esc, form, page } from "./layout.ts";

export interface ChatMessage { role: "user" | "hub"; text: string; ts: number }

export interface PanelData {
  token: string; origin: string; modules: HubModule[]; now: number;
  /** «Cerrar el hub» is on: /mcp answers no one. */
  lockdown: boolean;
  /** Last time an AI used the owner token on /mcp (0 = never). */
  ownerLastUsed: number;
  agents: Agent[]; day: MetricsSummary; week: MetricsSummary;
  notice?: { text: string; error?: boolean }; newLink?: { name: string; url: string; token: string };
  chat?: ChatMessage[];
}

export const loginPage = (message = "") => page(`<h1>Gateway Hub</h1><p class="muted">Un solo enlace MCP para varias apps.</p>
${message ? `<p class="bad">${esc(message)}</p>` : ""}
<div class="card"><form method="post" action="/admin" autocomplete="off"><input type="hidden" name="action" value="login">
<label for="t">Acceso (dirección + token) o solo el token del propietario</label><input id="t" name="token" type="password" required>
<button>Entrar</button></form></div>`);

const date = (ms: number) => ms ? new Date(ms).toISOString().slice(0, 16).replace("T", " ") + " UTC" : "nunca";

function appsCard(d: PanelData): string {
  const rows = d.modules.map((m) => `<li><b>${esc(m.title)}</b> <small>${esc(m.prefix)}*</small> <span class="good">listo</span></li>`).join("");
  return `<div class="card"><h2>Apps</h2><ul>${rows}</ul><small>Las apps del teléfono no pasan por el hub: solo responden a Arka en el
teléfono, por IPC firmado.</small></div>`;
}

const online = (d: PanelData, last: number) => last > 0 && d.now - last <= ONLINE_MS;

/** Who is connected now and the emergency switches: close the hub, pause every link. */
function connectedCard(d: PanelData): string {
  const live = d.agents.filter((a) => !a.paused && online(d, a.lastUsed)).map((a) => esc(a.name));
  if (online(d, d.ownerLastUsed)) live.unshift("Propietario (token del hub)");
  const state = d.lockdown ? '<p class="bad"><b>Hub cerrado:</b> ninguna IA puede usarlo.</p>' : '<p class="good">Hub abierto.</p>';
  const toggle = form(d.token, d.lockdown ? "lockdown_off" : "lockdown_on",
    `<button${d.lockdown ? "" : ' class="ghost"'}>${d.lockdown ? "Abrir el hub" : "Cerrar el hub (nadie entra)"}</button>`);
  const pause = form(d.token, "agent_pause_all", `<button class="ghost">Pausar todos los enlaces</button>`);
  return `<div class="card"><h2>Conectados ahora</h2>${state}<p>${live.length ? live.join(" · ") : '<span class="muted">Nadie en los últimos 5 minutos.</span>'}</p>
<div class="row">${toggle}${pause}</div><small>Si el token del propietario se filtró, cámbialo: npx wrangler secret put HUB_TOKEN.</small></div>`;
}

function agentRow(d: PanelData, a: Agent): string {
  const status = agentStatus(a);
  const label = (online(d, a.lastUsed) && !a.paused ? '<span class="good">conectado</span> ' : "") + { active: '<span class="good">activo</span>', paused: '<span class="bad">pausado</span>', expired: '<span class="bad">caducado</span>' }[status];
  const toggle = form(d.token, a.paused ? "agent_resume" : "agent_pause", `<input type="hidden" name="id" value="${esc(a.id)}"><button class="ghost">${a.paused ? "Reanudar" : "Pausar"}</button>`);
  const revoke = form(d.token, "agent_revoke", `<input type="hidden" name="id" value="${esc(a.id)}"><button class="ghost">Revocar</button>`);
  return `<div class="agent"><b>${esc(a.name)}</b> ${label}<br><small>${a.modules.includes("*") ? "todas las apps" : esc(a.modules.join(" "))} ·
${a.readOnly ? "solo lectura" : "lectura y escritura"} · caduca: ${a.expiresAt ? esc(date(a.expiresAt)) : "nunca"} · último uso: ${esc(date(a.lastUsed))}</small>
<div class="row">${toggle}${revoke}</div></div>`;
}

function agentsCard(d: PanelData): string {
  const created = d.newLink ? `<div class="card"><h2 class="good">Enlace de «${esc(d.newLink.name)}»</h2>
<small>Cópialo ahora: no se vuelve a mostrar. Pégalo en Claude o ChatGPT como conector personalizado.</small>
<div class="secret">${esc(d.newLink.url)}</div><small>O con cabecera: Authorization: Bearer</small><div class="secret">${esc(d.newLink.token)}</div></div>` : "";
  const apps = d.modules.map((m) => `<label class="inline"><input type="checkbox" name="apps" value="${esc(m.prefix)}" checked>${esc(m.title)}</label>`).join("");
  const create = form(d.token, "agent_create", `<label for="n">Nombre</label><input id="n" name="name" type="text" maxlength="40" placeholder="Claude, ChatGPT…" required>
<label>Apps</label>${apps}<label class="inline"><input type="checkbox" name="readonly" value="1">Solo lectura</label>
<label for="days">Caduca en días (0 = nunca)</label><input id="days" name="days" type="number" min="0" max="365" value="90"><button>Crear enlace</button>`, 'autocomplete="off"');
  const list = d.agents.length ? d.agents.map((a) => agentRow(d, a)).join("") : '<p class="muted">Aún no hay agentes.</p>';
  return `${created}<div class="card"><h2>Agentes (un enlace por IA)</h2>${list}</div><div class="card"><h2>Nuevo enlace</h2>${create}</div>`;
}

const table = (title: string, rows: CallStat[]) => rows.length ? `<h3>${esc(title)}</h3><table><tr><th>Nombre</th><th class="n">Llamadas</th><th class="n">Errores</th><th class="n">ms</th></tr>${
  rows.map((r) => `<tr><td>${esc(r.name)}</td><td class="n">${r.calls}</td><td class="n">${r.errors}</td><td class="n">${Math.round(r.avgMs)}</td></tr>`).join("")}</table>` : "";

function metricsCard(d: PanelData): string {
  const names = new Map(d.agents.map((a) => [a.id, a.name]));
  const byAgent = d.week.byAgent.map((r) => ({ ...r, name: r.name === "owner" ? "Propietario" : names.get(r.name) ?? `(revocado ${r.name})` }));
  return `<div class="card"><h2>Métricas</h2><p>24 h: <b>${d.day.calls}</b> llamadas, <b>${d.day.errors}</b> con error · 7 días: <b>${d.week.calls}</b> / <b>${d.week.errors}</b></p>
${table("Por agente (7 días)", byAgent)}${table("Por app (7 días)", d.week.byApp)}${table("Herramientas más usadas (7 días)", d.week.byTool.slice(0, 10))}</div>`;
}

const GOSBI_CONTRACTS: Record<string, { title: string; reads: string[]; commands: string[] }> = {
  stone: {
    title: "Stone (música)",
    reads: ["id", "title", "artist", "album", "folder", "duration_ms", "genre", "has_lyrics", "is_video"],
    commands: ["play (song_id | query)", "toggle / pause", "next", "previous"],
  },
};

function contractsCard(): string {
  const rows = Object.entries(GOSBI_CONTRACTS).map(([app, c]) => `
<div class="agent"><b>${esc(c.title)}</b> <small>Downloads/gosbi/${esc(app)}/</small><br>
<small><b>Lee:</b> ${c.reads.map(esc).join(", ")}</small><br>
<small><b>Acepta:</b> ${c.commands.map(esc).join(" · ")}</small></div>`).join("");
  return `<div class="card"><h2>Contratos (Gosbi)</h2>
<p class="muted">Las apps de la familia guardan su estado en <code>Downloads/gosbi/&lt;app&gt;/library.json</code>.
El hub puede leer ese archivo y escribir <code>command.json</code> para controlar la app sin abrirla.</p>
${rows}</div>`;
}

function chatCard(d: PanelData): string {
  const messages = (d.chat ?? []).map((m) => `<p class="${m.role === "hub" ? "good" : ""}"><b>${m.role === "hub" ? "Hub" : "Tú"}:</b> ${esc(m.text)}</p>`).join("");
  const send = form(d.token, "chat_send",
    `<label for="msg">Mensaje</label><input id="msg" name="msg" type="text" maxlength="500" required><button>Enviar</button>`, 'autocomplete="off"');
  const clear = form(d.token, "chat_clear", `<button class="ghost">Limpiar chat</button>`);
  return `<div class="card"><h2>Chat</h2>${messages || '<p class="muted">Aún no hay mensajes.</p>'}
<div class="row">${clear}</div>${send}</div>`;
}

export function panelPage(d: PanelData): string {
  const notice = d.notice ? `<p class="${d.notice.error ? "bad" : "good"}">${esc(d.notice.text)}</p>` : "";
  return page(`<h1>Gateway Hub</h1><p class="muted">${esc(d.origin)}/mcp</p>${notice}${connectedCard(d)}${agentsCard(d)}${appsCard(d)}${contractsCard()}${chatCard(d)}${metricsCard(d)}
${form(d.token, "login", `<button class="ghost">Actualizar</button>`)}`);
}
