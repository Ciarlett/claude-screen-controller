// SPDX-FileCopyrightText: 2026 Ciarlett
// SPDX-License-Identifier: AGPL-3.0-only

package it.vale.screencontroller

import kotlinx.coroutines.*
import java.io.File

/** What the tunnel programs print, reduced to what matters. */
sealed interface TunnelEvent {
    data class Address(val url: String) : TunnelEvent
    data object Up : TunnelEvent
    data object Down : TunnelEvent
    data class Failed(val why: String, val fatal: Boolean) : TunnelEvent

    companion object {
        private val QUICK = Regex("https://(?!api\\.)[a-z0-9-]+\\.trycloudflare\\.com")
        fun quick(l: String): TunnelEvent? = when {
            QUICK.containsMatchIn(l) -> Address(QUICK.find(l)!!.value)
            "Registered tunnel connection" in l -> Up
            "Retrying connection" in l || "Lost connection" in l || "Unregistered tunnel connection" in l || "Serve tunnel error" in l -> Down
            "failed to request quick Tunnel" in l || "429 Too Many" in l -> Failed("Il servizio di Cloudflare non dà un indirizzo adesso. Riprovo da solo.", false)
            else -> null
        }
        fun fixed(l: String): TunnelEvent? = when {
            l.startsWith("URL https://") -> Address(l.substring(4).trim().trimEnd('/'))
            l == "UP" -> Up
            l.startsWith("DOWN") -> if (l.endsWith("<nil>")) null else Down
            l.startsWith("ERROR") -> if (Regex("ERR_NGROK_(105|106|107|4018)\\b").containsMatchIn(l) || "authentication failed" in l) Failed("La chiave ngrok non è valida. Controllala in Indirizzo.", true) else Failed("ngrok non risponde. Riprovo da solo.", false)
            else -> null
        }
    }
}

/** Runs the tunnel program and restarts it when it dies. */
class Tunnel(private val bin: File, private val home: File, private val port: Int, private val key: String, private val on: (TunnelEvent) -> Unit) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var p: Process? = null
    @Volatile private var stopped = false

    fun start() = scope.launch {
        var tries = 0
        while (isActive && !stopped) {
            val began = System.currentTimeMillis(); var fatal = false
            try {
                val to = "http://127.0.0.1:$port"
                val cmd = if (key.isNotEmpty()) listOf(bin.path, to) else listOf(bin.path, "tunnel", "--no-autoupdate", "--protocol", "http2", "--retries", "1000000", "--metrics", "127.0.0.1:0",
                    // Android has no resolv.conf: naming the servers avoids the lookup that would need it.
                    "--edge", "region1.v2.argotunnel.com:7844", "--edge", "region2.v2.argotunnel.com:7844", "--url", to)
                val b = ProcessBuilder(cmd).directory(home).redirectErrorStream(true)
                b.environment().apply { put("HOME", home.path); put("TMPDIR", home.path); if (key.isNotEmpty()) put("NGROK_AUTHTOKEN", key) }
                val proc = b.start(); p = proc
                if (stopped) proc.destroyForcibly()
                proc.inputStream.bufferedReader().useLines { l -> l.forEach { s ->
                    (if (key.isEmpty()) TunnelEvent.quick(s) else TunnelEvent.fixed(s))?.let { e -> if (e is TunnelEvent.Failed) fatal = fatal || e.fatal; if (!stopped) on(e) } } }
                proc.waitFor()
            } catch (e: java.io.IOException) { if (!stopped) on(TunnelEvent.Failed("Il tunnel non parte su questo telefono: ${e.message?.take(120)}", false)) }
            if (stopped || fatal) break
            on(TunnelEvent.Down)
            if (System.currentTimeMillis() - began > 60_000) tries = 0
            delay(minOf(60_000L, 2000L shl minOf(tries++, 5)))
        }
    }
    fun stop() { stopped = true; p?.destroy(); scope.cancel() }
}
