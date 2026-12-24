// SPDX-FileCopyrightText: 2026 Ciarlett
// SPDX-License-Identifier: AGPL-3.0-only

package it.vale.screencontroller

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** On/off, the tunnel, and what the owner is told. */
object Hub {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var app: Context
    private var server: McpServer? = null
    private var tunnel: Tunnel? = null
    private var tunnelKey: String? = null
    private val calls = java.util.concurrent.ConcurrentHashMap.newKeySet<Job>()
    /** Replaced by tests, which cannot run Android programs. */
    var binary: (Context, Boolean) -> File = { c, fixed -> File(c.applicationInfo.nativeLibraryDir, if (fixed) "libfisso.so" else "libcf.so") }

    fun attach(c: Context) { app = c.applicationContext }

    @Synchronized fun start(c: Context) {
        app = c.applicationContext
        Store.setEnabled(true)
        val port = (server ?: McpServer(app).also { server = it }).start()
        val key = Store.ngrok.value
        if (tunnel == null || tunnelKey != key || Store.link.value == Link.ERROR) {
            closeTunnel()
            Store.link.value = Link.STARTING; tunnelKey = key
            lateinit var t: Tunnel
            t = Tunnel(binary(app, key.isNotEmpty()), app.filesDir, port, key) { event(t, it) }
            tunnel = t; t.start()
        }
        refresh()
    }

    /**
     * Stops every action at once. With a temporary address the tunnel stays open, because closing it would change
     * the address: Claude can still reach the app, but every request is answered "switched off".
     */
    @Synchronized fun stop(c: Context) {
        app = c.applicationContext
        Store.setEnabled(false)
        calls.forEach { it.cancel() }
        ControlService.live.value?.hideSignal()
        Store.pair.value = null
        if (Store.ngrok.value.isNotEmpty() || Store.link.value != Link.ON) closeTunnel()
        refresh()
    }

    @Synchronized private fun closeTunnel() { tunnel?.stop(); tunnel = null; Store.link.value = Link.OFF; Store.address.value = ""; Store.problem.value = "" }

    @Synchronized fun setKey(c: Context, key: String) { Store.setNgrok(key); app = c.applicationContext; closeTunnel(); if (Store.enabled.value) start(c) }

    @Synchronized private fun event(from: Tunnel, e: TunnelEvent) {
        if (from !== tunnel) return
        when (e) {
            is TunnelEvent.Address -> {
                val old = Store.prefs.getString("address", "")
                Store.address.value = e.url; Store.prefs.edit().putString("address", e.url).apply()
                if (old != e.url && !old.isNullOrEmpty() && Access.any()) notify(3, "L'indirizzo è cambiato", "Aggiorna il connettore in Claude con quello nuovo")
                if (Store.ngrok.value.isNotEmpty()) up()
            }
            TunnelEvent.Up -> if (Store.address.value.isNotEmpty()) up()
            TunnelEvent.Down -> if (Store.link.value != Link.ERROR) Store.link.value = Link.STARTING
            is TunnelEvent.Failed -> { Store.problem.value = e.why; Store.link.value = if (e.fatal) Link.ERROR else Link.STARTING }
        }
        refresh()
    }
    private fun up() { Store.link.value = Link.ON; Store.problem.value = "" }

    /** Lets [stop] cancel whatever Claude is doing right now. */
    suspend fun track(f: suspend () -> Result): Result {
        val d = scope.async { f() }; calls += d; d.invokeOnCompletion { calls -= d }
        return try { d.await() } catch (e: CancellationException) { currentCoroutineContext().ensureActive(); Result.error("The user pressed stop on the phone.") } finally { d.cancel() }
    }

    private fun openApp(id: Int) = PendingIntent.getActivity(app, id, Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
    private fun notify(id: Int, title: String, text: String) = app.getSystemService(NotificationManager::class.java).notify(id,
        Notification.Builder(app, "richieste").setSmallIcon(R.drawable.ic_app).setContentTitle(title).setContentText(text).setContentIntent(openApp(id)).setAutoCancel(true).build())

    fun askPair(r: PairRequest) {
        Store.pair.value = r
        notify(2, "${r.name} vuole usare il telefono", "Tocca per controllare il numero ${r.number}")
        scope.launch { delay(180_000); if (Store.pair.compareAndSet(r, null)) app.getSystemService(NotificationManager::class.java).cancel(2) }
    }

    fun answerPair(r: PairRequest, ok: Boolean) {
        Access.answer(r.rid, ok)
        Store.pair.compareAndSet(r, null)
        app.getSystemService(NotificationManager::class.java).cancel(2)
        Store.addLog(if (ok) "Accesso approvato" else "Accesso rifiutato", ok)
    }

    fun revokeAll() { calls.forEach { it.cancel() }; Access.revokeAll(); Store.addLog("Accessi revocati", true) }

    private fun refresh() {
        val nm = app.getSystemService(NotificationManager::class.java)
        if (Store.enabled.value) {
            val stop = PendingIntent.getBroadcast(app, 0, Intent(app, StopReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
            nm.notify(1, Notification.Builder(app, "stato").setSmallIcon(R.drawable.ic_app).setOngoing(true)
                .setContentTitle(if (Store.link.value == Link.ON) "Claude può usare il telefono" else "Collegamento in corso")
                .setContentText("Premi Spegni per fermare tutto").setContentIntent(openApp(1))
                .addAction(Notification.Action.Builder(null, "Spegni", stop).build()).build())
        } else nm.cancel(1)
        TileService.requestListeningState(app, ComponentName(app, SwitchTile::class.java))
    }
}

class StopReceiver : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = Hub.stop(c) }

class SwitchTile : TileService() {
    override fun onStartListening() { qsTile?.run { state = if (Store.enabled.value) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE; updateTile() } }
    // Off is always one tap. On goes through the app, so that Claude can never switch itself back on.
    override fun onClick() {
        if (Store.enabled.value) Hub.stop(this)
        else {
            val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (android.os.Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 3, i, PendingIntent.FLAG_IMMUTABLE))
            else @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated") startActivityAndCollapse(i)
        }
        onStartListening()
    }
}

class Result(val ok: Boolean, val content: JSONArray) {
    companion object {
        fun text(s: String) = Result(true, JSONArray().put(JSONObject().put("type", "text").put("text", s)))
        fun error(s: String) = Result(false, JSONArray().put(JSONObject().put("type", "text").put("text", s)))
        fun image(jpeg: ByteArray, mime: String = "image/jpeg", note: String? = null) = Result(true, JSONArray().apply {
            put(JSONObject().put("type", "image").put("mimeType", mime).put("data", android.util.Base64.encodeToString(jpeg, android.util.Base64.NO_WRAP)))
            if (note != null) put(JSONObject().put("type", "text").put("text", note))
        })
    }
}
class ToolError(m: String) : Exception(m)
