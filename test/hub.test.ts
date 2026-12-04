// End to end through serve(): auth, limits, MCP protocol, every module, closing the hub and /setup.
import { test } from "node:test";
import assert from "node:assert/strict";
import { TOKEN, MemoryStore, hub } from "./helpers.ts";

test("token required, compared exactly, and wrong tokens throttled", async () => {
  const h = hub();
  assert.equal((await h.rpc("ping", {}, null)).status, 401);
  assert.equal((await h.rpc("ping", {}, TOKEN + "x")).status, 401);
  assert.equal((await h.rpc("ping")).status, 200);
  for (let i = 0; i < 20; i++) await h.rpc("ping", {}, "nope", "6.6.6.6");
  assert.equal((await h.rpc("ping", {}, TOKEN, "6.6.6.6")).status, 429); // that caller is blocked a minute
  assert.equal((await h.rpc("ping", {}, TOKEN, "7.7.7.7")).status, 200); // others are not
});

test("rate limit per caller", async () => {
  const h = hub();
  let last = 0;
  for (let i = 0; i < 121; i++) last = (await h.rpc("ping", {}, TOKEN, "9.9.9.9")).status;
  assert.equal(last, 429);
});

test("initialize names every module; notifications get 202", async () => {
  const h = hub();
  const init = await h.rpc("initialize", { protocolVersion: "2025-06-18" });
  assert.equal(init.body.result.protocolVersion, "2025-06-18");
  for (const p of ["notes_", "utils_"]) assert.match(init.body.result.instructions, new RegExp(p));
  for (const p of ["music_", "calc_", "phone_", "sms_"]) assert.doesNotMatch(init.body.result.instructions, new RegExp(p));
  assert.ok(init.response.headers.get("mcp-session-id"));
  assert.equal(init.response.headers.get("x-content-type-options"), "nosniff");
});

test("utils through MCP, with server-side validation", async () => {
  const h = hub();
  const bad = await h.rpc("tools/call", { name: "utils_random", arguments: { min: "1", max: 6 } });
  assert.equal(bad.body.result.isError, true);
  assert.equal(bad.body.result.structuredContent.error.code, "INVALID_ARGUMENT");
  const extra = await h.rpc("tools/call", { name: "utils_random", arguments: { min: 1, max: 6, evil: 1 } });
  assert.equal(extra.body.result.structuredContent.error.code, "INVALID_ARGUMENT");
  const phone = await h.rpc("tools/call", { name: "calc_evaluate", arguments: { expression: "1+1" } });
  assert.equal(phone.body.result.structuredContent.error.code, "UNKNOWN_TOOL");      // the phone's apps never go through the hub
  const tz = await h.rpc("tools/call", { name: "utils_time", arguments: { timezone: "Not/AZone" } });
  assert.equal(tz.body.result.isError, true);
  const r = await h.rpc("tools/call", { name: "utils_random", arguments: { min: 1, max: 6 } });
  assert.ok(r.body.result.structuredContent.value >= 1 && r.body.result.structuredContent.value <= 6);
});

test("notes: create, search, update, delete", async () => {
  const h = hub();
  const made = await h.rpc("tools/call", { name: "notes_create", arguments: { title: "Compras", body: "leche y pan" } });
  const id = made.body.result.structuredContent.id;
  const found = await h.rpc("tools/call", { name: "notes_list", arguments: { query: "pan" } });
  assert.equal(found.body.result.structuredContent.notes[0].id, id);
  await h.rpc("tools/call", { name: "notes_update", arguments: { id, body: "leche" } });
  assert.equal((await h.rpc("tools/call", { name: "notes_get", arguments: { id } })).body.result.structuredContent.body, "leche");
  assert.equal((await h.rpc("tools/call", { name: "notes_delete", arguments: { id } })).body.result.isError, undefined);
  const gone = await h.rpc("tools/call", { name: "notes_get", arguments: { id } });
  assert.equal(gone.body.result.structuredContent.error.code, "NOT_FOUND");
  const long = await h.rpc("tools/call", { name: "notes_create", arguments: { title: "x".repeat(201) } });
  assert.equal(long.body.result.structuredContent.error.code, "INVALID_ARGUMENT");
});

test("the hub never reaches a phone: no relay module, no outgoing request", async () => {
  let fetched = 0;
  const h = hub(new MemoryStore(), (async () => { fetched++; return new Response("{}"); }) as typeof fetch);
  const names = (await h.rpc("tools/list")).body.result.tools.map((t: any) => t.name);
  assert.ok(names.length > 0 && names.every((n: string) => n.startsWith("notes_") || n.startsWith("utils_")));
  for (const name of ["music_player_state", "phone_calls_recent", "sms_list", "gallery_search"]) {
    assert.equal((await h.rpc("tools/call", { name, arguments: {} })).body.result.structuredContent.error.code, "UNKNOWN_TOOL");
  }
  assert.equal((await h.admin({ token: TOKEN, action: "link_stone", link: "https://x.example/d/abcdefghijkl12/mcp" })).status, 400);
  assert.equal(fetched, 0);
});

test("«Cerrar el hub» refuses every MCP call, the owner token included, until it is opened", async () => {
  const h = hub();
  const made = await h.api("POST", "/agents", { name: "Claude", apps: ["utils_"], days: 0 });
  assert.equal((await h.api("POST", "/lockdown", { on: true })).body.lockdown, true);
  for (const token of [TOKEN, made.body.token, "nope", null]) {
    const r = await h.rpc("ping", {}, token, "2.2.2.2");
    assert.equal(r.status, 503);
    assert.match(r.body.error.message, /closed/);
  }
  assert.equal(h.store.failures.blocked("2.2.2.2"), false);            // closed: no token is even checked
  assert.equal((await h.api("GET", "/state")).body.lockdown, true);     // the owner API still works
  assert.match((await h.admin({ token: TOKEN, action: "lockdown_off" })).html, /Hub abierto/);
  assert.equal((await h.rpc("ping")).status, 200);
  assert.equal((await h.rpc("ping", {}, made.body.token)).status, 200);
  assert.match((await h.admin({ token: TOKEN, action: "lockdown_on" })).html, /Hub cerrado/);
  assert.equal((await h.rpc("ping")).status, 503);
});

test("global limit: many addresses together cannot flood /mcp, but the owner API still answers", async () => {
  const h = hub();
  let last = 0;
  for (let i = 0; i < 601; i++) last = (await h.rpc("ping", {}, TOKEN, `10.0.${i >> 8}.${i & 255}`)).status;
  assert.equal(last, 503);
  assert.equal((await h.rpc("ping", {}, TOKEN, "10.9.9.9")).status, 503);
  assert.equal((await h.api("POST", "/lockdown", { on: true }, TOKEN, "10.9.9.9")).status, 200);
});

test("admin panel escapes what it shows", async () => {
  const h = hub();
  const page = await h.admin({ token: TOKEN, action: "agent_create", name: "<script>alert(1)</script>", apps: "utils_", days: "1" });
  assert.doesNotMatch(page.html, /<script>alert/);
});

test("a weak owner token closes the hub until it is replaced", async () => {
  const { weakOwnerToken } = await import("../src/auth.ts");
  assert.equal(weakOwnerToken("short-token-123"), "SHORT");
  assert.equal(weakOwnerToken("aaaaaaaaaabbbbbbbbbbccccccccccdddd"), "LOW_VARIETY");
  assert.equal(weakOwnerToken("abcdefghijklmnopqrstuvwxyz0123456789"), "SEQUENCE");
  assert.equal(weakOwnerToken("q7Vx2pL9mZ4rT8wK1nB6cY3hD5sF0gJe+/Qa"), null);
  assert.equal(weakOwnerToken(TOKEN), null);
  const { serve } = await import("../src/serve.ts");
  const h = hub();
  const weak = await serve(new Request("https://hub.example/mcp", { method: "POST", headers: { authorization: "Bearer password123" },
    body: JSON.stringify({ jsonrpc: "2.0", id: 1, method: "ping" }) }), { HUB_TOKEN: "password123" }, h.store);
  assert.equal(weak.status, 503);
  const text = await weak.text();
  assert.match(text, /too weak \(SHORT\)/);
  assert.doesNotMatch(text, /password123/);
  const admin = await serve(new Request("https://hub.example/admin"), { HUB_TOKEN: "password123" }, h.store);
  assert.equal(admin.status, 503);
});
