// SPDX-FileCopyrightText: 2026 Ciarlett
// SPDX-License-Identifier: AGPL-3.0-only

package it.vale.screencontroller

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.*
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.Location
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.*
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Settings
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telephony.SmsManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

class NotificationReader : NotificationListenerService() {
    companion object { @Volatile var live: NotificationReader? = null }
    override fun onListenerConnected() { live = this }
    override fun onListenerDisconnected() { live = null }
    fun all(): List<StatusBarNotification> = activeNotifications?.toList().orEmpty()
}

class DeviceTools(private val c: Context, private val svc: ControlService?) {
    private fun fmt(t: Long) = SimpleDateFormat("EEE d MMM yyyy HH:mm", Locale.ITALY).format(Date(t))
    private fun need(vararg p: String) { p.firstOrNull { c.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }?.let { throw ToolError("Missing permission ${it.substringAfterLast('.')}: ask the user to grant it in Claude Screen Controller.") } }
    private fun appName(pkg: String) = runCatching { c.packageManager.run { getApplicationLabel(getApplicationInfo(pkg, 0)).toString() } }.getOrDefault(pkg)

    private suspend fun confirm(title: String, body: String) {
        if (!Store.confirm.value) return
        val s = svc ?: throw ToolError("Confirmation needs Claude Screen Controller turned on in Settings > Accessibility.")
        wake()
        if (!s.ask(title, body)) throw ToolError("The owner of the phone said no (or did not answer). Do not retry unless they ask.")
    }

    suspend fun run(tool: String, a: JSONObject): Result = when (tool) {
        "wait" -> { delay((a.getDouble("seconds").coerceIn(.2, 15.0) * 1000).toLong()); Result.text("Done.") }
        "wake_screen" -> { wake(); delay(150); Result.text(if (c.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked) "Display on, but the phone is locked: ask the user to unlock it." else "Display on.") }
        "list_apps" -> Result.text(apps().filter { a.optString("query").let { q -> q.isEmpty() || it.first.contains(q, true) } }
            .joinToString("\n") { "${it.first} — ${it.second}${if (Guard.isBlocked(it.second)) " (blocked)" else ""}" }.ifEmpty { "No app found." })
        "open_app" -> openApp(a.getString("app"))
        "open_url" -> openUrl(a.getString("url"))
        "device_info" -> Result.text(info())
        "read_notifications" -> notifications()
        "set_volume" -> { val am = c.getSystemService(AudioManager::class.java); val p = a.getInt("percent").coerceIn(0, 100)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * p / 100f), 0); Result.text("Volume $p%.") }
        "set_brightness" -> { if (!Settings.System.canWrite(c)) throw ToolError("Missing permission: ask the user to allow 'Modify system settings' in Claude Screen Controller.")
            val p = a.getInt("percent").coerceIn(0, 100); val r = c.contentResolver
            Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, 0); Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS, maxOf(1, p * 255 / 100)); Result.text("Brightness $p%.") }
        "set_do_not_disturb" -> { val nm = c.getSystemService(NotificationManager::class.java)
            if (!nm.isNotificationPolicyAccessGranted) throw ToolError("Missing permission: ask the user to allow Do Not Disturb in Claude Screen Controller.")
            val on = a.getBoolean("on"); nm.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL); Result.text("Do Not Disturb ${if (on) "on" else "off"}.") }
        "flashlight" -> { val cm = c.getSystemService(CameraManager::class.java)
            val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it)[CameraCharacteristics.FLASH_INFO_AVAILABLE] == true } ?: throw ToolError("No flashlight.")
            cm.setTorchMode(id, a.getBoolean("on")); Result.text("Flashlight ${if (a.getBoolean("on")) "on" else "off"}.") }
        "set_clipboard" -> { c.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Claude Screen Controller", a.getString("text"))); Result.text("Copied.") }
        "get_location" -> location()
        "search_contacts" -> contacts(a.getString("query"))
        "list_calendar" -> calendar(a.optInt("days", 7).coerceIn(1, 60))
        "read_sms" -> sms(a.optInt("limit", 20).coerceIn(1, 50), a.optString("from"))
        "send_sms" -> { need(Manifest.permission.SEND_SMS); val n = a.getString("number"); val t = a.getString("text")
            confirm("Inviare questo SMS?", "A: ${who(n)}\n\n$t")
            @Suppress("DEPRECATION") val sm = if (Build.VERSION.SDK_INT >= 31) c.getSystemService(SmsManager::class.java) else SmsManager.getDefault(); sm.sendMultipartTextMessage(n, null, sm.divideMessage(t), null, null); Result.text("SMS handed to Android for sending.") }
        "call" -> { need(Manifest.permission.CALL_PHONE); val n = a.getString("number"); confirm("Chiamare?", who(n))
            start(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", n, null))); Result.text("Calling.") }
        "list_files" -> listFiles(a.optString("path"))
        "read_file" -> readFile(a.getString("path"))
        "write_file" -> { val f = file(a.getString("path")); if (f.isDirectory) throw ToolError("That is a folder.")
            if (f.exists()) confirm("Sovrascrivere il file?", f.path.removePrefix(root.path + "/"))
            f.parentFile?.mkdirs(); f.writeText(a.getString("text")); Result.text("Saved ${f.length()} bytes.") }
        else -> throw ToolError("This version of Claude Screen Controller does not know '$tool': update the app.")
    }

    @Suppress("DEPRECATION") private fun wake() {
        c.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "csc:wake").acquire(10_000)
    }

    fun apps(): List<Pair<String, String>> = c.packageManager.run {
        queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).map { it.loadLabel(this).toString() to it.activityInfo.packageName }
            .distinctBy { it.second }.sortedBy { it.first.lowercase() } }

    private fun start(i: Intent) = (svc ?: c).startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    private suspend fun openApp(q: String): Result {
        val l = apps()
        val hit = l.firstOrNull { it.second == q } ?: l.firstOrNull { it.first.equals(q, true) } ?: l.filter { it.first.contains(q, true) }.let { m ->
            if (m.size > 1) throw ToolError("Which one? " + m.joinToString { "${it.first} (${it.second})" }); m.firstOrNull() } ?: throw ToolError("App not found: try list_apps.")
        if (Guard.isBlocked(hit.second)) throw ToolError("${hit.first} is blocked by the user.")
        start(c.packageManager.getLaunchIntentForPackage(hit.second) ?: throw ToolError("This app cannot be opened."))
        if (svc == null || svc.waitFor(hit.second)) return Result.text("Opened ${hit.first}.")
        return Result.text("Asked Android to open ${hit.first}, but it is not in front yet.")
    }

    private suspend fun openUrl(u: String): Result {
        val uri = Uri.parse(u.trim())
        if (uri.scheme?.lowercase() !in setOf("http", "https", "mailto", "geo")) throw ToolError("Only http, https, mailto and geo links.")
        val i = Intent(if (uri.scheme == "mailto") Intent.ACTION_SENDTO else Intent.ACTION_VIEW, uri)
        i.resolveActivity(c.packageManager)?.packageName?.let { if (Guard.isBlocked(it)) throw ToolError("The link opens a blocked app.") }
        start(i); if (svc == null) delay(500) else { delay(250); svc.settle(2500) }; return Result.text("Opened.")
    }

    private fun info(): String {
        val bat = c.getSystemService(BatteryManager::class.java); val am = c.getSystemService(AudioManager::class.java)
        val cm = c.getSystemService(ConnectivityManager::class.java); val n = cm.getNetworkCapabilities(cm.activeNetwork)
        val fs = StatFs(Environment.getDataDirectory().path)
        return """Model: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}
Time: ${fmt(System.currentTimeMillis())} (${TimeZone.getDefault().id})
Battery: ${bat.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)}%${if (bat.isCharging) ", charging" else ""}
Network: ${when { n == null -> "none"; n.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"; n.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile data"; else -> "other" }}
Media volume: ${am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)}%
Free storage: ${fs.availableBytes / 1_000_000_000} GB of ${fs.totalBytes / 1_000_000_000} GB
Display on: ${c.getSystemService(PowerManager::class.java).isInteractive}
Screen control: ${if (svc != null) "on" else "off"}"""
    }

    private fun notifications(): Result {
        val l = (NotificationReader.live ?: throw ToolError("Missing permission: ask the user to allow notification access in Claude Screen Controller.")).all()
            .filter { !Guard.isBlocked(it.packageName) && !it.isOngoing }.sortedByDescending { it.postTime }.take(40)
        return Result.text(l.joinToString("\n") { n -> val e = n.notification.extras
            val body = e.getCharSequence("android.bigText") ?: e.getCharSequence("android.text") ?: ""
            "${fmt(n.postTime)} · ${appName(n.packageName)}: ${Guard.hideCodes("${e.getCharSequence("android.title") ?: ""} — ${body.toString().take(500)}")}" }.ifEmpty { "No notifications." })
    }

    @SuppressLint("MissingPermission") private suspend fun location(): Result {
        need(Manifest.permission.ACCESS_FINE_LOCATION)
        val lm = c.getSystemService(LocationManager::class.java)
        if (!lm.isLocationEnabled) throw ToolError("Location is off on the phone.")
        val prov = listOf("fused", "network", "gps").first { it in lm.allProviders }
        val cancel = CancellationSignal()
        val l: Location? = withTimeoutOrNull(20_000) { suspendCancellableCoroutine<Location?> { k ->
            k.invokeOnCancellation { cancel.cancel() }
            lm.getCurrentLocation(prov, cancel, c.mainExecutor) { if (k.isActive) k.resumeWith(kotlin.Result.success(it)) } } } ?: lm.getLastKnownLocation(prov)
        l ?: throw ToolError("Position not available. Location may need to be set to 'Allow all the time'.")
        return Result.text("${l.latitude}, ${l.longitude} (±${l.accuracy.toInt()} m, ${fmt(l.time)})")
    }

    private fun <T> query(u: Uri, cols: Array<String>, sel: String?, args: Array<String>?, sort: String?, max: Int, f: (android.database.Cursor) -> T): List<T> =
        c.contentResolver.query(u, cols, sel, args, sort)?.use { q -> buildList { while (q.moveToNext() && size < max) add(f(q)) } }.orEmpty()

    private fun who(n: String): String {
        if (c.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return n
        val name = runCatching { query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(n)), arrayOf("display_name"), null, null, null, 1) { it.getString(0) } }.getOrNull()?.firstOrNull()
        return if (name == null) n else "$name ($n)"
    }

    private fun contacts(q: String): Result { need(Manifest.permission.READ_CONTACTS)
        val p = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        return Result.text(query(p, arrayOf("display_name", "data1"), "display_name LIKE ?", arrayOf("%$q%"), "display_name", 30) { "${it.getString(0)}: ${it.getString(1)}" }.distinct().joinToString("\n").ifEmpty { "Nobody found." }) }

    private fun calendar(days: Int): Result { need(Manifest.permission.READ_CALENDAR); val now = System.currentTimeMillis()
        val u = CalendarContract.Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, now); ContentUris.appendId(it, now + days * 86_400_000L) }.build()
        return Result.text(query(u, arrayOf("title", "begin", "end", "eventLocation", "allDay"), null, null, "begin ASC", 100) {
            "${fmt(it.getLong(1))}${if (it.getInt(4) == 1) " (all day)" else " → ${fmt(it.getLong(2))}"} · ${it.getString(0)}${it.getString(3)?.takeIf(String::isNotEmpty)?.let { p -> " @ $p" } ?: ""}" }.joinToString("\n").ifEmpty { "No events." }) }

    private fun sms(limit: Int, from: String): Result { need(Manifest.permission.READ_SMS)
        return Result.text(query(Telephony.Sms.CONTENT_URI, arrayOf("address", "date", "type", "body"), if (from.isEmpty()) null else "address LIKE ?", if (from.isEmpty()) null else arrayOf("%$from%"), "date DESC", limit) {
            "${fmt(it.getLong(1))} ${if (it.getInt(2) == 2) "to" else "from"} ${it.getString(0)}: ${Guard.hideCodes(it.getString(3).orEmpty())}" }.joinToString("\n").ifEmpty { "No SMS." }) }

    private val root = Environment.getExternalStorageDirectory().canonicalFile
    private fun file(p: String): File {
        if (!Environment.isExternalStorageManager()) throw ToolError("Missing permission: ask the user to allow file access in Claude Screen Controller.")
        val f = File(root, p.removePrefix(root.path).removePrefix("/sdcard").trimStart('/')).canonicalFile
        if (f != root && !f.path.startsWith(root.path + "/")) throw ToolError("Only shared storage is available.")
        return f
    }
    private fun listFiles(p: String): Result { val d = file(p); val l = d.listFiles() ?: throw ToolError("Not a folder, or not readable.")
        return Result.text(l.sortedWith(compareBy({ !it.isDirectory }, { -it.lastModified() })).take(200).joinToString("\n") { if (it.isDirectory) "${it.name}/" else "${it.name} · ${it.length() / 1024} KB · ${fmt(it.lastModified())}" }.ifEmpty { "Empty." } + if (l.size > 200) "\n(first 200 of ${l.size})" else "") }
    private fun readFile(p: String): Result { val f = file(p); if (!f.isFile) throw ToolError("File not found.")
        if (f.extension.lowercase() in setOf("jpg", "jpeg", "png", "webp", "heic", "gif", "bmp")) {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(f.path, o)
            var s = 1; while (maxOf(o.outWidth, o.outHeight) / s > 2560) s *= 2
            val b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: throw ToolError("Unreadable image.")
            val k = minOf(1f, 1280f / maxOf(b.width, b.height)); val out = ByteArrayOutputStream()
            Bitmap.createScaledBitmap(b, maxOf(1, (b.width * k).toInt()), maxOf(1, (b.height * k).toInt()), true).compress(Bitmap.CompressFormat.JPEG, 78, out)
            return Result.image(out.toByteArray(), note = "${f.name}, original ${o.outWidth}x${o.outHeight}")
        }
        val bytes = f.inputStream().use { i -> val b = ByteArray(200_000); var n = 0; while (n < b.size) { val r = i.read(b, n, b.size - n); if (r < 0) break; n += r }; b.copyOf(n) }
        if (bytes.take(2000).any { it == 0.toByte() }) throw ToolError("Not a text file (${f.length() / 1024} KB).")
        return Result.text(String(bytes) + if (f.length() > bytes.size) "\n(cut at 200 KB of ${f.length() / 1024} KB)" else "") }
}
