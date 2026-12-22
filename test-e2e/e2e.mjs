// Client MCP ufficiale contro il server dentro l'app (vedi AppTest.server)
import fs from "fs"; import assert from "node:assert"; import net from "net";
import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { StreamableHTTPClientTransport } from "@modelcontextprotocol/sdk/client/streamableHttp.js";
const f = process.argv[2], sl = (n) => new Promise((r) => setTimeout(r, n));
while (!fs.existsSync(f) || !fs.readFileSync(f, "utf8")) await sl(200);
const b = "http://127.0.0.1:" + fs.readFileSync(f, "utf8"), url = b + "/mcp", cb = "http://localhost:9/cb";
try {
  const r = await fetch(url, { method: "POST" }); assert.equal(r.status, 401); assert.match(r.headers.get("www-authenticate"), /resource_metadata/);
  const reg = (u) => fetch(b + "/register", { method: "POST", body: JSON.stringify({ redirect_uris: [u] }) });
  assert.equal((await reg("https://evil.example/cb")).status, 400); assert.equal((await reg("https://claude.ai/api/mcp/auth_callback")).status, 201);
  let info, toks, ver, au;
  const provider = { redirectUrl: cb, clientMetadata: { client_name: "Claude", redirect_uris: [cb], token_endpoint_auth_method: "none" }, state: () => "s&1",
    clientInformation: () => info, saveClientInformation: (i) => (info = i), tokens: () => toks, saveTokens: (t) => (toks = t), saveCodeVerifier: (v) => (ver = v), codeVerifier: () => ver, redirectToAuthorization: (u) => (au = u) };
  const login = async () => { const t = new StreamableHTTPClientTransport(new URL(url), { authProvider: provider }); await assert.rejects(new Client({ name: "t", version: "1" }).connect(t));
    const h = await (await fetch(au)).text(); await sl(500); return [t, await (await fetch(b + "/wait?r=" + h.match(/wait\?r=([\w-]+)/)[1])).json()]; };
  assert.equal((await login())[1].state, "no");
  const [t, w] = await login(), u = new URL(w.url), code = u.searchParams.get("code"); assert.equal(u.searchParams.get("state"), "s&1"); await t.finishAuth(code);
  assert.equal((await fetch(b + "/token", { method: "POST", body: new URLSearchParams({ grant_type: "authorization_code", code, client_id: info.client_id, redirect_uri: cb, code_verifier: ver }) })).status, 400);
  const c = new Client({ name: "t", version: "1" }); await c.connect(new StreamableHTTPClientTransport(new URL(url), { authProvider: provider }));
  assert.equal((await c.listTools()).tools.length, 29);
  const d = await c.callTool({ name: "device_info", arguments: {} }); assert.ok(!d.isError); console.log(d.content[0].text.split("\n").slice(0, 2).join(" | "));
  assert.match((await c.callTool({ name: "swipe", arguments: {} })).content[0].text, /Missing: x1/);
  assert.match((await c.callTool({ name: "tap", arguments: { x: 1, y: 1 } })).content[0].text, /Accessibility/);
  assert.match((await c.callTool({ name: "run_steps", arguments: { steps: [{ tool: "wait", seconds: 0.2 }, { tool: "send_sms", number: "1", text: "x" }] } })).content[0].text, /Step 2: 'send_sms' cannot/);
  assert.match((await c.callTool({ name: "run_steps", arguments: { steps: [{ tool: "wait", seconds: 0.2 }, { tool: "tap", text: "x" }] } })).content[0].text, /Stopped at step 2 of 2/);
  assert.ok(!(await c.callTool({ name: "run_steps", arguments: { steps: [{ tool: "wait", seconds: 0.2 }, { tool: "wait", seconds: 0.2 }] } })).isError);
  await Promise.all([1, 2, 3, 4, 5].map(() => c.callTool({ name: "wait", arguments: { seconds: 0.2 } })));
  assert.equal((await fetch(b + "/token", { method: "POST", body: new URLSearchParams({ grant_type: "refresh_token", refresh_token: toks.refresh_token, client_id: info.client_id }) })).status, 200);
  // corpo a pezzi (chunked) con accenti, e richieste rotte
  const raw = (s) => new Promise((res) => { let o = ""; const k = net.connect(+new URL(b).port, "127.0.0.1", () => k.write(s)); k.on("data", (x) => (o += x)); k.on("close", () => res(o)); });
  const p1 = Buffer.from('{"jsonrpc":"2.0","id":"è",'), p2 = '"method":"ping"}';
  assert.match(await raw(Buffer.concat([Buffer.from(`POST /mcp HTTP/1.1\r\nHost: x\r\nAuthorization: Bearer ${toks.access_token}\r\nTransfer-Encoding: chunked\r\n\r\n${p1.length.toString(16)}\r\n`), p1, Buffer.from(`\r\n${p2.length.toString(16)}\r\n${p2}\r\n0\r\n\r\n`)])), /200 X[\s\S]*"id":"è"/);
  assert.match(await raw("POST /mcp HTTP/1.1\r\nContent-Length: 99999999\r\n\r\n"), /^HTTP\/1.1 413/); assert.match(await raw("ciao\r\n\r\n"), /^HTTP\/1.1 400/);
  fs.writeFileSync(f + ".done", "ok"); while (!fs.existsSync(f + ".revoked")) await sl(100);
  assert.equal((await fetch(url, { method: "POST", headers: { Authorization: "Bearer " + toks.access_token } })).status, 401); console.log("TUTTO OK");
} catch (e) { console.log(e); fs.writeFileSync(f + ".done", "errore"); }
process.exit(0);
