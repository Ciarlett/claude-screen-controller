// SPDX-FileCopyrightText: 2026 Ciarlett
// SPDX-License-Identifier: AGPL-3.0-only

package it.vale.screencontroller

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.io.BufferedInputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

class Req(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val body: String)
class Resp(val status: Int, val body: String = "", val type: String = "application/json", val headers: Map<String, String> = emptyMap())

/** The bridge itself: MCP server and login, listening only inside the phone. The tunnel brings Claude here. */
class McpServer(private val c: Context) {
    private val tools: JSONObject by lazy { JSONObject(c.assets.open("tools.json").bufferedReader().readText()) }
    private val pool = ThreadPoolExecutor(0, 24, 30, TimeUnit.SECONDS, SynchronousQueue())
    private var socket: ServerSocket? = null
    val port get() = socket?.localPort ?: 0

    @Synchronized fun start(): Int {
        socket?.let { return it.localPort }
        val s = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1")); socket = s
        Thread({ while (true) { val k = try { s.accept() } catch (_: Exception) { break }
            try { pool.execute { serve(k) } } catch (_: Exception) { k.close() } } }, "mcp").apply { isDaemon = true }.start()
        return s.localPort
    }

    // ---------- HTTP ----------
    private class Bad(val status: Int) : Exception()

    private fun line(i: InputStream, left: IntArray): String {
        val b = StringBuilder()
        while (true) { val ch = i.read(); if (ch < 0) throw Bad(400); if (--left[0] < 0) throw Bad(431); if (ch == 10) return b.toString().trimEnd('\r'); b.append(ch.toChar()) }
    }
    private fun exact(i: InputStream, n: Int): ByteArray { val b = ByteArray(n); var p = 0; while (p < n) { val r = i.read(b, p, n - p); if (r < 0) throw Bad(400); p += r }; return b }

    private fun serve(k: Socket) = k.use {
        k.soTimeout = 20_000
        val out = k.getOutputStream()
        val r = try {
            val i = BufferedInputStream(k.getInputStream()); val left = intArrayOf(32_768)
            val first = line(i, left).split(' '); if (first.size != 3) throw Bad(400)
            val h = HashMap<String, String>()
            while (true) { val l = line(i, left); if (l.isEmpty()) break; val p = l.indexOf(':'); if (p > 0) h[l.substring(0, p).trim().lowercase()] = l.substring(p + 1).trim() }
            if (h["expect"].equals("100-continue", true)) { out.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray()); out.flush() }
            val body = if (h["transfer-encoding"]?.contains("chunked", true) == true) {
                val o = java.io.ByteArrayOutputStream()
                while (true) { val n = line(i, intArrayOf(200)).substringBefore(';').trim().toIntOrNull(16) ?: throw Bad(400); if (n < 0 || o.size() + n > MAX) throw Bad(413); if (n == 0) break; o.write(exact(i, n)); line(i, intArrayOf(4)) }
                o.toByteArray()
            } else { val n = h["content-length"]?.let { it.toIntOrNull() ?: throw Bad(400) } ?: 0; if (n < 0) throw Bad(400); if (n > MAX) throw Bad(413); exact(i, n) }
            val u = first[1]
            handle(Req(first[0], u.substringBefore('?'), form(u.substringAfter('?', "")), h, String(body)))
        } catch (e: Bad) { Resp(e.status, """{"error":"bad_request"}""")
        } catch (_: java.io.IOException) { return@use
        } catch (_: Exception) { Resp(500, """{"error":"server_error"}""") }
        val b = r.body.toByteArray()
        val head = buildString {
            append("HTTP/1.1 ${r.status} X\r\nContent-Length: ${b.size}\r\nConnection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\n")
            if (b.isNotEmpty()) append("Content-Type: ${r.type}\r\n")
            r.headers.forEach { (n, v) -> append("$n: $v\r\n") }; append("\r\n")
        }
        runCatching { out.write(head.toByteArray()); out.write(b); out.flush() }
        Unit
    }

    private fun form(s: String): Map<String, String> = s.split('&').filter { it.isNotEmpty() }.associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }

    fun handle(q: Req): Resp {
        val base = Store.address.value.ifEmpty { "http://" + q.headers["host"].orEmpty().filter { it.isLetterOrDigit() || it in ".:-" } }
        return when {
            q.method == "OPTIONS" -> Resp(204)
            q.path == "/mcp" -> mcp(q, base)
            q.path.startsWith("/.well-known/oauth-protected-resource") -> json(JSONObject().put("resource", "$base/mcp").put("authorization_servers", JSONArray().put(base))
                .put("bearer_methods_supported", JSONArray().put("header")).put("resource_name", "Claude Screen Controller"))
            q.path == "/.well-known/oauth-authorization-server" || q.path == "/.well-known/openid-configuration" -> json(JSONObject().put("issuer", base)
                .put("authorization_endpoint", "$base/authorize").put("token_endpoint", "$base/token").put("registration_endpoint", "$base/register")
                .put("response_types_supported", JSONArray().put("code")).put("grant_types_supported", JSONArray().put("authorization_code").put("refresh_token"))
                .put("code_challenge_methods_supported", JSONArray().put("S256")).put("token_endpoint_auth_methods_supported", JSONArray().put("none")))
            q.path == "/register" && q.method == "POST" -> Access.register(q.body)
            q.path == "/authorize" && q.method == "GET" -> Access.authorize(q.query)
            q.path == "/wait" && q.method == "GET" -> Access.wait(q.query["r"].orEmpty())
            q.path == "/token" && q.method == "POST" -> Access.token(form(q.body))
            q.path == "/" -> page("Il telefono risponde", "Aggiungi in Claude l'indirizzo che vedi nell'app, quello che finisce con /mcp.")
            else -> error(404, "not_found")
        }
    }

    // ---------- MCP (Streamable HTTP, stateless JSON answers) ----------
    private fun mcp(q: Req, base: String): Resp {
        val t = q.headers["authorization"]?.takeIf { it.startsWith("Bearer ", true) }?.substring(7)?.trim()
        if (t == null || !Access.valid(t)) return Resp(401, """{"error":"unauthorized"}""", headers = mapOf("WWW-Authenticate" to "Bearer resource_metadata=\"$base/.well-known/oauth-protected-resource/mcp\""))
        if (q.method != "POST") return Resp(405, """{"error":"method_not_allowed"}""", headers = mapOf("Allow" to "POST"))
        val body = try { JSONTokener(q.body).nextValue() } catch (_: JSONException) { null }
        return when (body) {
            is JSONObject -> rpc(body)?.let(::json) ?: Resp(202)
            is JSONArray -> { val l = (0 until minOf(body.length(), 20)).mapNotNull { i -> body.optJSONObject(i)?.let(::rpc) }; if (l.isEmpty()) Resp(202) else Resp(200, JSONArray(l).toString()) }
            else -> Resp(400, """{"jsonrpc":"2.0","id":null,"error":{"code":-32700,"message":"Parse error"}}""")
        }
    }

    private fun rpc(m: JSONObject): JSONObject? {
        if (!m.has("id") || !m.has("method")) return null // notification or answer: nothing to say
        val r = JSONObject().put("jsonrpc", "2.0").put("id", m.get("id"))
        fun err(code: Int, s: String) = r.put("error", JSONObject().put("code", code).put("message", s))
        val p = m.optJSONObject("params") ?: JSONObject()
        return when (m.optString("method")) {
            "initialize" -> r.put("result", JSONObject().put("protocolVersion", p.optString("protocolVersion").takeIf { it in VERSIONS } ?: VERSIONS[1])
                .put("capabilities", JSONObject().put("tools", JSONObject())).put("instructions", tools.getString("instructions"))
                .put("serverInfo", JSONObject().put("name", "claude-screen-controller").put("title", "Claude Screen Controller").put("version", "2.1")))
            "ping" -> r.put("result", JSONObject())
            "tools/list" -> r.put("result", JSONObject().put("tools", tools.getJSONArray("tools")))
            "tools/call" -> {
                val l = tools.getJSONArray("tools"); val name = p.optString("name"); val a = p.optJSONObject("arguments") ?: JSONObject()
                val def = (0 until l.length()).map(l::getJSONObject).firstOrNull { it.getString("name") == name } ?: return err(-32602, "Unknown tool")
                val need = def.getJSONObject("inputSchema").getJSONArray("required").let { n -> (0 until n.length()).map(n::getString) }.filter { a.isNull(it) }
                val res = if (need.isNotEmpty()) Result.error("Missing: ${need.joinToString()}")
                    else runBlocking { withTimeoutOrNull(55_000) { Hub.track { ControlService.run(c, name, a) } } } ?: Result.error("The phone did not finish in time, or the user stopped it.")
                r.put("result", JSONObject().put("content", res.content).put("isError", !res.ok))
            }
            else -> err(-32601, "Method not found")
        }
    }

    companion object {
        private const val MAX = 4_000_000
        private val VERSIONS = listOf("2025-11-25", "2025-06-18", "2025-03-26", "2024-11-05")
        fun json(o: JSONObject, status: Int = 200) = Resp(status, o.toString())
        fun error(status: Int, e: String) = Resp(status, """{"error":"$e"}""")
        fun page(title: String, text: String, extra: String = "", status: Int = 200) = Resp(status, """<!doctype html><html lang="it"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Claude Screen Controller</title>
<style>:root{color-scheme:light dark;--b:#faf8f3;--t:#23211d;--m:#6b665c;--a:#b9532f}@media(prefers-color-scheme:dark){:root{--b:#1f1e1b;--t:#f1ede4;--m:#aaa497;--a:#e58a66}}html{background:var(--b)}body{margin:0 auto;min-height:100vh;display:grid;place-content:center;padding:24px;box-sizing:border-box;color:var(--t);font:17px/1.55 system-ui,sans-serif;max-width:32rem}h1{font:500 30px/1.2 "Source Serif 4",Georgia,"Noto Serif",serif;margin:0 0 8px}p{margin:0;color:var(--m)}.n{font:500 104px/1 "Source Serif 4",Georgia,"Noto Serif",serif;margin:32px 0;color:var(--a);font-variant-numeric:lining-nums}</style>
<main><h1>$title</h1><p>$text</p>$extra</main></html>""", "text/html; charset=utf-8", mapOf("Referrer-Policy" to "no-referrer", "X-Frame-Options" to "DENY"))
    }
}

/** Who may use the phone. Every login must be approved by hand in the app; only hashes are stored. */
object Access {
    private const val HOUR = 3_600_000L
    private class Wait(val rid: String, val client: String, val redirect: String, val challenge: String, val state: String?, val exp: Long) { @Volatile var answer: Boolean? = null }
    private class Code(val client: String, val redirect: String, val challenge: String, val exp: Long)
    private var waiting: Wait? = null
    private val codes = HashMap<String, Code>()
    private val db by lazy { JSONObject(Store.prefs.getString("access", null) ?: """{"clients":{},"tokens":{}}""") }
    private fun save() = Store.prefs.edit().putString("access", db.toString()).apply()

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    private fun rand(n: Int = 32) = b64(ByteArray(n).also(SecureRandom()::nextBytes))
    private fun sha(s: String) = b64(MessageDigest.getInstance("SHA-256").digest(s.toByteArray()))
    private fun trim(o: JSONObject, max: Int, key: String) { while (o.length() > max) o.keys().asSequence().minByOrNull { o.getJSONObject(it).getLong(key) }?.let(o::remove) }

    /** Only Claude, or a developer tool on the same computer, may receive a login code. */
    fun redirectOk(u: String): Boolean = runCatching { val x = URI(u)
        if (x.scheme == "https") x.rawAuthority in setOf("claude.ai", "claude.com") && x.path == "/api/mcp/auth_callback"
        else x.scheme == "http" && x.userInfo == null && x.host in setOf("localhost", "127.0.0.1") }.getOrDefault(false)

    @Synchronized fun register(body: String): Resp {
        val b = runCatching { JSONObject(body) }.getOrNull(); val a = b?.optJSONArray("redirect_uris")
        val uris = a?.let { (0 until it.length()).map(it::optString) }.orEmpty()
        if (uris.isEmpty() || uris.size > 10 || !uris.all(::redirectOk)) return McpServer.error(400, "invalid_redirect_uri")
        val id = rand(16); val name = b!!.optString("client_name").filter { it.isLetterOrDigit() || it in " .-_" }.take(30).ifBlank { "Claude" }
        db.getJSONObject("clients").put(id, JSONObject().put("uris", JSONArray(uris)).put("name", name).put("at", System.currentTimeMillis()))
        trim(db.getJSONObject("clients"), 30, "at"); save()
        return McpServer.json(JSONObject().put("client_id", id).put("client_name", name).put("redirect_uris", JSONArray(uris)).put("token_endpoint_auth_method", "none")
            .put("grant_types", JSONArray().put("authorization_code").put("refresh_token")).put("response_types", JSONArray().put("code")), 201)
    }

    @Synchronized fun authorize(q: Map<String, String>): Resp {
        val cli = db.getJSONObject("clients").optJSONObject(q["client_id"].orEmpty()); val redirect = q["redirect_uri"].orEmpty()
        if (cli == null || cli.getJSONArray("uris").let { u -> (0 until u.length()).none { u.getString(it) == redirect } }) return McpServer.page("Richiesta non valida", "Togli il connettore da Claude e aggiungilo di nuovo.", status = 400)
        if (q["response_type"] != "code" || q["code_challenge_method"] != "S256" || q["code_challenge"].isNullOrEmpty()) return McpServer.page("Richiesta non valida", "Manca la protezione PKCE.", status = 400)
        if (!Store.enabled.value) return McpServer.page("Il controllo è spento", "Apri l'app, premi Accendi e ricarica questa pagina.", status = 503)
        val w = Wait(rand(24), q["client_id"]!!, redirect, q["code_challenge"]!!, q["state"], System.currentTimeMillis() + 180_000); waiting = w
        val number = (10 + SecureRandom().nextInt(90)).toString()
        Hub.askPair(PairRequest(w.rid, number, cli.getString("name"), URI(redirect).host))
        return McpServer.page("Conferma nell'app", "Apri Claude Screen Controller e approva solo se vedi questo stesso numero. Poi torna qui.", """<div class="n">$number</div><p id="s" role="status">In attesa…</p><script>
const s=document.getElementById("s"),f=async()=>{try{const j=await(await fetch("/wait?r=${w.rid}")).json();
if(j.url){s.textContent="Collegato. Torno a Claude…";location.href=j.url;return}
if(j.state!=="wait"){s.textContent=j.state==="no"?"Rifiutato nell'app.":"Richiesta scaduta. Riprova da Claude.";return}}catch{}
setTimeout(f,1500)};f()</script>""")
    }

    @Synchronized fun answer(rid: String, ok: Boolean) { waiting?.takeIf { it.rid == rid }?.answer = ok }

    @Synchronized fun wait(rid: String): Resp {
        val w = waiting; fun st(s: String) = McpServer.json(JSONObject().put("state", s))
        if (w == null || w.rid != rid || w.exp < System.currentTimeMillis()) return st("expired")
        when (w.answer) { null -> return st("wait"); false -> return st("no"); else -> {} }
        waiting = null
        val code = rand(); codes[sha(code)] = Code(w.client, w.redirect, w.challenge, System.currentTimeMillis() + 60_000)
        fun e(s: String) = URLEncoder.encode(s, "UTF-8")
        return McpServer.json(JSONObject().put("state", "ok").put("url", w.redirect + (if ('?' in w.redirect) "&" else "?") + "code=" + e(code) + (w.state?.let { "&state=" + e(it) } ?: "")))
    }

    @Synchronized fun token(f: Map<String, String>): Resp {
        val now = System.currentTimeMillis(); val t = db.getJSONObject("tokens"); val client: String; val refresh: String
        when (f["grant_type"]) {
            "authorization_code" -> {
                val k = codes.remove(sha(f["code"].orEmpty())); codes.values.removeAll { it.exp < now }
                if (k == null || k.exp < now || k.client != f["client_id"] || k.redirect != f["redirect_uri"] || k.challenge != sha(f["code_verifier"].orEmpty())) return McpServer.error(400, "invalid_grant")
                client = k.client; refresh = rand()
            }
            "refresh_token" -> {
                refresh = f["refresh_token"].orEmpty(); val r = t.optJSONObject(sha(refresh))
                if (r == null || r.getString("k") != "r" || r.getLong("exp") < now || (f["client_id"] != null && f["client_id"] != r.getString("c"))) return McpServer.error(400, "invalid_grant")
                client = r.getString("c")
            }
            else -> return McpServer.error(400, "unsupported_grant_type")
        }
        t.keys().asSequence().toList().forEach { if (t.getJSONObject(it).getLong("exp") < now) t.remove(it) }
        val access = rand()
        t.put(sha(access), JSONObject().put("k", "a").put("c", client).put("exp", now + HOUR))
        t.put(sha(refresh), JSONObject().put("k", "r").put("c", client).put("exp", now + 90 * 24 * HOUR)); save()
        return McpServer.json(JSONObject().put("access_token", access).put("token_type", "Bearer").put("expires_in", 3600).put("refresh_token", refresh))
    }

    @Synchronized fun valid(t: String) = db.getJSONObject("tokens").optJSONObject(sha(t))?.let { it.getString("k") == "a" && it.getLong("exp") > System.currentTimeMillis() } == true
    @Synchronized fun any() = db.getJSONObject("tokens").length() > 0
    @Synchronized fun revokeAll() { db.put("clients", JSONObject()).put("tokens", JSONObject()); codes.clear(); waiting = null; save() }
}
