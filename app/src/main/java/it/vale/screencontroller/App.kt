// SPDX-FileCopyrightText: 2026 Ciarlett
// SPDX-License-Identifier: AGPL-3.0-only

package it.vale.screencontroller

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        Hub.attach(this)
        getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(
            NotificationChannel("stato", "Controllo attivo", NotificationManager.IMPORTANCE_LOW),
            NotificationChannel("richieste", "Richieste e avvisi", NotificationManager.IMPORTANCE_HIGH)))
        if (Store.enabled.value) Hub.start(this)
    }
}

data class PairRequest(val rid: String, val number: String, val name: String, val host: String)
data class LogLine(val time: Long, val text: String, val ok: Boolean)
enum class Link { OFF, STARTING, ON, ERROR }

/** Everything the app remembers, plus the live state the screens show. */
object Store {
    lateinit var prefs: SharedPreferences private set
    val enabled = MutableStateFlow(false)
    val confirm = MutableStateFlow(true)
    val blocked = MutableStateFlow<Set<String>>(emptySet())
    val allowed = MutableStateFlow<Set<String>>(emptySet())
    /** Empty = temporary address, otherwise the ngrok key that gives a fixed one. */
    val ngrok = MutableStateFlow("")
    val link = MutableStateFlow(Link.OFF)
    val problem = MutableStateFlow("")
    val address = MutableStateFlow("")
    val pair = MutableStateFlow<PairRequest?>(null)
    val log = MutableStateFlow<List<LogLine>>(emptyList())

    fun init(c: Context) {
        prefs = c.getSharedPreferences("app", Context.MODE_PRIVATE)
        enabled.value = prefs.getBoolean("on", false)
        confirm.value = prefs.getBoolean("confirm", true)
        ngrok.value = prefs.getString("ngrok", "")!!
        blocked.value = prefs.getStringSet("blocked", emptySet())!!.toSet()
        allowed.value = prefs.getStringSet("allowed", emptySet())!!.toSet()
    }

    fun setEnabled(v: Boolean) { enabled.value = v; prefs.edit().putBoolean("on", v).apply() }
    fun setConfirm(v: Boolean) { confirm.value = v; prefs.edit().putBoolean("confirm", v).apply() }
    fun setNgrok(v: String) { ngrok.value = v; prefs.edit().putString("ngrok", v).apply() }
    fun setBlocked(pkg: String, block: Boolean) {
        blocked.update { if (block) it + pkg else it - pkg }
        allowed.update { if (block) it - pkg else it + pkg }
        prefs.edit().putStringSet("blocked", blocked.value).putStringSet("allowed", allowed.value).apply()
    }
    fun addLog(text: String, ok: Boolean) = log.update { (listOf(LogLine(System.currentTimeMillis(), text, ok)) + it).take(100) }
}
