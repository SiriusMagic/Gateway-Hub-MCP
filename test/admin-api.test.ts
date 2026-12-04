// JSON admin API used by the Android app: owner-only, header-only token, no CORS, same rules as the panel.
import { test } from "node:test";
import assert from "node:assert/strict";
import { TOKEN, hub } from "./helpers.ts";

test("only the owner token, and only in the header", async () => {
  const h = hub();
  assert.equal((await h.api("GET", "/state", undefined, null)).status, 401);
  assert.equal((await h.api("GET", "/state", undefined, "nope")).status, 401);
  const { body } = await h.api("POST", "/agents", { name: "A", apps: ["utils_"], days: 1 });
  assert.equal((await h.api("GET", "/state", undefined, body.token)).status, 401);   // agent links never administer
  const viaQuery = await h.api("GET", `/state?token=${TOKEN}`, undefined, null);
  assert.equal(viaQuery.status, 401);
  const ok = await h.api("GET", "/state");
  assert.equal(ok.status, 200);
  assert.equal(ok.response.headers.get("access-control-allow-origin"), null);         // no browser access
  assert.equal(ok.response.headers.get("cache-control"), "no-store");
});

test("state lists modules, agents without hashes and metrics", async () => {
  const h = hub();
  await h.api("POST", "/agents", { name: "Claude", apps: ["utils_", "notes_"], readOnly: true, days: 30 });
  const { body } = await h.api("GET", "/state");
  assert.equal(body.version, "0.1.0");
  assert.equal(body.lockdown, false);
  assert.deepEqual(body.modules.map((m: any) => m.prefix), ["notes_", "utils_"]);
  assert.equal(body.stoneLinked, undefined);
  assert.equal(body.agents[0].name, "Claude");
  assert.equal(body.agents[0].readOnly, true);
  assert.equal(body.agents[0].tokenHash, undefined);
  assert.equal(body.metrics.week.calls, 0);
});

test("create returns the link once; it works on /mcp; pause, resume and revoke", async () => {
  const h = hub();
  const made = await h.api("POST", "/agents", { name: "ChatGPT", apps: ["utils_"], days: 0 });
  assert.match(made.body.url, /^https:\/\/hub\.example\/mcp\?token=gw_/);
  assert.equal(made.body.agent.expiresAt, 0);
  const id = made.body.agent.id;
  assert.equal((await h.rpc("ping", {}, made.body.token)).status, 200);
  assert.equal((await h.api("POST", `/agents/${id}/pause`, {})).status, 200);
  assert.equal((await h.rpc("ping", {}, made.body.token)).status, 401);
  assert.equal((await h.api("POST", `/agents/${id}/resume`, {})).status, 200);
  assert.equal((await h.rpc("ping", {}, made.body.token)).status, 200);
  assert.equal((await h.api("DELETE", `/agents/${id}`)).status, 200);
  assert.equal((await h.rpc("ping", {}, made.body.token)).status, 401);
  assert.equal((await h.api("DELETE", `/agents/${id}`)).status, 404);
});

test("validation: no name, no apps, unknown apps, bad JSON, unknown route", async () => {
  const h = hub();
  assert.equal((await h.api("POST", "/agents", { name: "", apps: ["utils_"] })).body.error.code, "INVALID_ARGUMENT");
  assert.equal((await h.api("POST", "/agents", { name: "X", apps: ["evil_"] })).body.error.code, "INVALID_ARGUMENT");
  assert.equal((await h.api("POST", "/agents", ["x"])).status, 400);
  assert.equal((await h.api("GET", "/nothing")).status, 404);
  assert.equal(h.store.agents.size, 0);
});

test("informes privados excluyen texto y agrupan fallos sin duplicar reintentos", async () => {
  const h = hub();
  const report = { id: crypto.randomUUID(), app: "music_", tool: "player_play_by_title", stage: "respuesta", code: "RESULT_UNCONFIRMED", version: "0.3.0", ms: 5000 };
  assert.equal((await h.api("POST", "/mcp-diagnostics", report, null)).status, 401);
  assert.equal((await h.api("POST", "/mcp-diagnostics", { ...report, transcription: "texto privado" })).status, 400);
  assert.equal((await h.api("POST", "/mcp-diagnostics", { ...report, code: "texto privado" })).status, 400);
  for (const id of [report.id, report.id, crypto.randomUUID()]) {
    assert.deepEqual((await h.api("POST", "/mcp-diagnostics", { ...report, id })).body, { id });
  }
  const group = (await h.api("GET", "/mcp-diagnostics")).body.failures;
  assert.deepEqual(group, [{ app: report.app, tool: report.tool, stage: report.stage, code: report.code, count: 2, last: 0 }]);
});

test("old relay routes are gone: Stone, app links, scan and the hub's probes answer 404", async () => {
  const h = hub();
  const id = crypto.randomUUID();
  for (const [method, path] of [["POST", "/stone"], ["DELETE", "/stone"], ["POST", "/apps/gallery_"], ["DELETE", "/apps/calc_"],
    ["GET", "/scan"], ["POST", "/mcp-diagnostics/stone"], ["POST", "/mcp-diagnostics/check/calc_"]]) {
    assert.equal((await h.api(method, path, method === "POST" ? { id, link: "https://x.example/d/abcdefghijkl12/mcp" } : undefined)).status, 404, path);
  }
});

test("connected now: who used the hub in the last 5 minutes (the owner token too), with calls in the last hour", async () => {
  const h = hub();
  const a = await h.api("POST", "/agents", { name: "Claude", apps: ["utils_"], days: 0 });
  await h.api("POST", "/agents", { name: "Dormido", apps: ["utils_"], days: 0 });
  let state = (await h.api("GET", "/state")).body;
  assert.equal(state.owner.online, false);
  assert.ok(state.agents.every((x: any) => x.online === false));
  await h.rpc("tools/call", { name: "utils_random", arguments: { min: 1, max: 2 } }, a.body.token);
  await h.rpc("ping");
  state = (await h.api("GET", "/state")).body;
  const claude = state.agents.find((x: any) => x.name === "Claude");
  assert.equal(claude.online, true);
  assert.equal(claude.callsHour, 1);
  assert.equal(state.agents.find((x: any) => x.name === "Dormido").online, false);
  assert.equal(state.owner.online, true);
  h.store.agents.get(claude.id)!.lastUsed = Date.now() - 6 * 60_000;
  assert.equal((await h.api("GET", "/state")).body.agents.find((x: any) => x.name === "Claude").online, false);
  assert.match((await h.admin({ token: TOKEN, action: "login" })).html, /Conectados ahora[\s\S]*Propietario/);
});

test("pause every link at once; each one can be resumed; bad lockdown bodies are refused", async () => {
  const h = hub();
  const made = await Promise.all(["A", "B", "C"].map((name) => h.api("POST", "/agents", { name, apps: ["utils_"], days: 0 })));
  await h.api("POST", `/agents/${made[2].body.agent.id}/pause`, {});
  assert.equal((await h.api("POST", "/agents/pause-all", {})).body.paused, 2);
  for (const m of made) assert.equal((await h.rpc("ping", {}, m.body.token)).status, 401);
  assert.equal((await h.rpc("ping")).status, 200);                        // the owner keeps working
  await h.api("POST", `/agents/${made[0].body.agent.id}/resume`, {});
  assert.equal((await h.rpc("ping", {}, made[0].body.token)).status, 200);
  assert.match((await h.admin({ token: TOKEN, action: "agent_pause_all" })).html, /Enlaces pausados: 1/);
  assert.equal((await h.api("POST", "/lockdown", { on: "yes" })).body.error.code, "INVALID_ARGUMENT");
  assert.equal((await h.api("POST", "/lockdown", { on: true }, null)).status, 401);
  assert.equal((await h.api("POST", "/agents/pause-all", {}, made[1].body.token)).status, 401);  // agent links never administer
});
