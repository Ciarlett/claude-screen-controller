// SPDX-FileCopyrightText: 2026 Ciarlett
// SPDX-License-Identifier: AGPL-3.0-only

package it.vale.screencontroller

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

class ControlService : AccessibilityService() {
    companion object {
        val live = MutableStateFlow<ControlService?>(null)
        // One call at a time: while the owner is being asked to confirm, nothing else can touch the screen.
        private val lock = Mutex()
        private val SCREEN = setOf("get_screen", "screenshot", "tap", "swipe", "scroll", "type_text", "press_key", "expect")
        private val CHANGES = setOf("tap", "swipe", "scroll", "type_text", "press_key", "open_app", "open_url", "wake_screen", "wait", "expect")
        private val STEPS = CHANGES

        suspend fun run(c: Context, tool: String, a: JSONObject): Result = lock.withLock {
            if (tool != "run_steps") return@withLock step(c, tool, a, true)
            val l = a.optJSONArray("steps") ?: return@withLock Result.error("Give steps.")
            if (l.length() !in 1..15) return@withLock Result.error("Give 1 to 15 steps.")
            for (i in 0 until l.length()) {
                val x = l.optJSONObject(i) ?: return@withLock Result.error("Step ${i + 1} is not an object.")
                val t = x.optString("tool")
                if (t !in STEPS) return@withLock Result.error("Step ${i + 1}: '$t' cannot be used here. Allowed: ${STEPS.joinToString()}")
                val r = step(c, t, x, i == l.length() - 1)
                if (!r.ok) return@withLock Result.error("Stopped at step ${i + 1} of ${l.length()} ($t): ${r.content.getJSONObject(0).optString("text")}\nThe steps before it were done.\n${live.value?.after().orEmpty()}")
                if (i == l.length() - 1) return@withLock r
            }
            Result.text("Done.")
        }

        /** [show]: answer with the new screen, so that Claude does not have to ask for it. */
        private suspend fun step(c: Context, tool: String, a: JSONObject, show: Boolean): Result {
            val s = live.value
            val label = describe(tool, a)
            val r = try {
                currentCoroutineContext().ensureActive()
                if (!Store.enabled.value) throw ToolError("Claude Screen Controller is switched off on the phone: ask the user to turn it on.")
                s?.signal(label)
                val r = if (tool in SCREEN) (s ?: throw ToolError("Screen control is off. Ask the user to turn on Claude Screen Controller in Settings > Accessibility.")).screenTool(tool, a)
                    else DeviceTools(c, s).run(tool, a)
                if (show && tool in CHANGES && s != null) Result.text(r.content.getJSONObject(0).getString("text") + "\n" + s.after()) else r
            } catch (e: CancellationException) { throw e
            } catch (e: ToolError) { Result.error(e.message!!)
            } catch (e: SecurityException) { Result.error("Missing permission: ask the user to grant it in Claude Screen Controller. (${e.message?.take(160)})")
            } catch (e: Exception) { Result.error("${e.javaClass.simpleName}: ${e.message?.take(200)}") }
            Store.addLog(label, r.ok)
            return r
        }

        fun describe(t: String, a: JSONObject) = when (t) {
            "get_screen" -> "Legge lo schermo"; "screenshot" -> "Guarda lo schermo"; "tap" -> "Tocca lo schermo"; "expect" -> "Controlla lo schermo"
            "swipe", "scroll" -> "Scorre"; "type_text" -> "Scrive"; "press_key" -> "Preme ${a.optString("key")}"
            "open_app" -> "Apre ${a.optString("app").take(30)}"; "open_url" -> "Apre un link"; "read_notifications" -> "Legge le notifiche"
            "read_sms" -> "Legge gli SMS"; "send_sms" -> "Invia un SMS"; "call" -> "Telefona"; "get_location" -> "Legge la posizione"
            "search_contacts" -> "Cerca nei contatti"; "list_calendar" -> "Legge il calendario"; "list_files" -> "Guarda i file"
            "read_file" -> "Legge un file"; "write_file" -> "Scrive un file"; "wait" -> "Aspetta"; "wake_screen" -> "Accende lo schermo"
            "list_apps" -> "Elenca le app"; "device_info" -> "Controlla il telefono"; "flashlight" -> "Usa la torcia"
            "set_volume" -> "Cambia il volume"; "set_brightness" -> "Cambia la luminosità"; "set_clipboard" -> "Copia un testo"
            "set_do_not_disturb" -> "Cambia Non disturbare"; else -> t
        }
    }

    private val ui = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private var nodes: List<AccessibilityNodeInfo> = emptyList()
    @Volatile private var lastPkg: String? = null
    private var pill: TextView? = null
    private var pillJob: Job? = null

    override fun onServiceConnected() { live.value = this }
    @Volatile private var moved = 0L
    override fun onAccessibilityEvent(e: AccessibilityEvent) { if (e.packageName != packageName) moved = SystemClock.uptimeMillis(); if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && e.packageName != null && e.packageName != packageName) lastPkg = e.packageName.toString() }
    override fun onInterrupt() {}
    override fun onUnbind(i: android.content.Intent?): Boolean { live.value = null; return false }
    override fun onDestroy() { live.value = null; pill?.let { runCatching { wm.removeViewImmediate(it) } }; glow?.let { runCatching { wm.removeViewImmediate(it) } }; ui.cancel(); super.onDestroy() }

    // ---------- geometry: every coordinate given to Claude is in screenshot pixels ----------
    private fun size(): Rect = wm.maximumWindowMetrics.bounds
    private fun scale(): Float = size().let { minOf(1f, 1280f / maxOf(it.width(), it.height())) }

    // ---------- blocked apps ----------
    private fun pkg(w: AccessibilityWindowInfo) = w.root?.packageName?.toString()
        ?: if (w.type == AccessibilityWindowInfo.TYPE_APPLICATION && w.isActive) lastPkg else null
    private fun isOwnOverlay(w: AccessibilityWindowInfo) = w.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY
    private fun visible() = windows.filterNot(::isOwnOverlay).sortedByDescending { it.layer }

    private fun checkScreen() {
        val hit = visible().mapNotNull(::pkg).firstOrNull { Guard.isBlocked(it) } ?: rootInActiveWindow?.packageName?.toString()?.takeIf { Guard.isBlocked(it) }
        if (hit != null) throw ToolError("The app on screen ($hit) is blocked by the user. You can press home and do something else; do not work around it.")
    }

    suspend fun screenTool(tool: String, a: JSONObject): Result {
        // Leaving a blocked app is allowed, acting in it is not.
        if (!(tool == "press_key" && a.optString("key") in setOf("home", "lock_screen"))) checkScreen()
        return when (tool) {
            "get_screen" -> Result.text(readScreen())
            "screenshot" -> screenshot()
            "tap" -> tap(a)
            "swipe" -> {
                val k = scale()
                val p = listOf("x1", "y1", "x2", "y2").map { a.getDouble(it).toFloat() / k }
                gesture(p[0], p[1], p[2], p[3], a.optLong("duration_ms", 220).coerceIn(50, 3000)); done("Swiped.")
            }
            "scroll" -> scroll(a.getString("direction"))
            "type_text" -> type(a)
            "expect" -> { byText(a.getString("text")); done("Found.") }
            else -> key(a.getString("key"))
        }
    }

    private fun done(s: String) = Result.text(s)

    /** Returns as soon as the screen stops changing, instead of waiting a fixed time. */
    suspend fun settle(max: Long = 900) {
        val start = SystemClock.uptimeMillis()
        delay(70)
        while (true) { val n = SystemClock.uptimeMillis(); if (n - start > max || n - moved > 110) return; delay(25) }
    }
    suspend fun after(): String {
        settle()
        return try { checkScreen(); readScreen() } catch (e: ToolError) { e.message!! }
    }
    suspend fun waitFor(pkg: String): Boolean = withTimeoutOrNull(4000) { while (rootInActiveWindow?.packageName != pkg) delay(40); true } ?: false

    // ---------- reading ----------
    private fun readScreen(): String {
        val out = StringBuilder(); val found = ArrayList<AccessibilityNodeInfo>(); val k = scale(); val b = size()
        out.append("Screen ${(b.width() * k).roundToInt()}x${(b.height() * k).roundToInt()}, app ${rootInActiveWindow?.packageName ?: "unknown"}")
        if (getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked) out.append(" (LOCKED: only the user can unlock)")
        if (!getSystemService(PowerManager::class.java).isInteractive) out.append(" (display off: use wake_screen)")
        out.append('\n')
        for (w in visible()) {
            if (w.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) { out.append("-- keyboard is open\n"); continue }
            val root = rootOf(w) ?: continue
            // The status bar is noise; the open notification shade is not.
            if (w.type == AccessibilityWindowInfo.TYPE_SYSTEM && Rect().also(w::getBoundsInScreen).height() < b.height() / 4) continue
            out.append("-- ${root.packageName}\n")
            walk(root, out, found, k, b, 0)
            if (found.size >= 400) { out.append("(list cut at 400 elements: scroll for more)\n"); break }
        }
        nodes = found
        return out.toString()
    }

    // Asks Android for the whole tree at once instead of one request per element.
    private fun rootOf(w: AccessibilityWindowInfo) = if (android.os.Build.VERSION.SDK_INT >= 33) w.getRoot(AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_HYBRID) else w.root

    private fun walk(n: AccessibilityNodeInfo, out: StringBuilder, found: MutableList<AccessibilityNodeInfo>, k: Float, screen: Rect, depth: Int, above: String = "") {
        if (found.size >= 400 || depth > 60 || !n.isVisibleToUser) return
        val r = Rect().also(n::getBoundsInScreen)
        val act = n.isClickable || n.isLongClickable || n.isEditable || n.isCheckable
        val label = label(n).ifEmpty { if (act) childLabels(n) else "" }
        if (Rect.intersects(r, screen) && !r.isEmpty && (act || n.isScrollable || (label.isNotEmpty() && label !in above))) {
            out.append('[').append(found.size).append("] ").append(n.className?.toString()?.substringAfterLast('.') ?: "View")
            if (label.isNotEmpty()) out.append(" \"").append(label.replace('\n', ' ').take(300)).append('"')
            if (label.isEmpty()) n.viewIdResourceName?.let { out.append(" id=").append(it.substringAfterLast('/')) }
            if (n.isClickable) out.append(" clickable"); if (n.isEditable) out.append(" editable"); if (n.isScrollable) out.append(" scrollable")
            if (n.isCheckable) out.append(if (n.isChecked) " checked" else " unchecked")
            if (n.isSelected) out.append(" selected"); if (n.isFocused) out.append(" focused"); if (!n.isEnabled) out.append(" disabled")
            out.append(" @").append((r.centerX() * k).roundToInt()).append(',').append((r.centerY() * k).roundToInt()).append('\n')
            found += n
        }
        for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, out, found, k, screen, depth + 1, if (act) label else above) }
    }

    private fun label(n: AccessibilityNodeInfo): String {
        if (n.isPassword) return "(password hidden)"
        val t = n.text?.toString().orEmpty().trim(); val d = n.contentDescription?.toString().orEmpty().trim()
        return Guard.hideCodes(when { t.isEmpty() -> d.ifEmpty { n.hintText?.toString().orEmpty() }; d.isEmpty() || d == t -> t; else -> "$t ($d)" })
    }
    private fun childLabels(n: AccessibilityNodeInfo): String =
        (0 until n.childCount).mapNotNull { n.getChild(it) }.map { label(it).ifEmpty { childLabelsOnce(it) } }.filter { it.isNotEmpty() }.take(3).joinToString(" · ")
    private fun childLabelsOnce(n: AccessibilityNodeInfo) = (0 until n.childCount).mapNotNull { n.getChild(it) }.map(::label).filter { it.isNotEmpty() }.take(2).joinToString(" · ")

    private suspend fun screenshot(): Result {
        repeat(4) {
            var code = 0
            val bmp = suspendCancellableCoroutine<Bitmap?> { c ->
                takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                    override fun onSuccess(s: ScreenshotResult) {
                        val hw = Bitmap.wrapHardwareBuffer(s.hardwareBuffer, s.colorSpace)
                        val b = hw?.copy(Bitmap.Config.ARGB_8888, false); s.hardwareBuffer.close(); if (c.isActive) c.resumeWith(kotlin.Result.success(b))
                    }
                    override fun onFailure(e: Int) { code = e; if (c.isActive) c.resumeWith(kotlin.Result.success(null)) }
                })
            }
            if (bmp != null) {
                checkScreen() // a blocked app may have opened meanwhile
                val k = scale()
                val small = Bitmap.createScaledBitmap(bmp, (bmp.width * k).roundToInt(), (bmp.height * k).roundToInt(), true)
                val o = ByteArrayOutputStream(); small.compress(Bitmap.CompressFormat.JPEG, 72, o)
                return Result.image(o.toByteArray(), note = "${small.width}x${small.height}, app ${rootInActiveWindow?.packageName ?: "unknown"}")
            }
            if (code != ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) throw ToolError("Android refused the screenshot (code $code). The app may forbid it: use get_screen.")
            delay(350)
        }
        throw ToolError("Screenshot not available right now, try again.")
    }

    // ---------- acting ----------
    private fun element(a: JSONObject): AccessibilityNodeInfo? {
        if (!a.has("element")) return null
        val n = nodes.getOrNull(a.getInt("element")) ?: throw ToolError("Unknown element: call get_screen again.")
        if (!n.refresh()) throw ToolError("That element is gone: call get_screen again.")
        if (Guard.isBlocked(n.packageName?.toString())) throw ToolError("That app is blocked by the user.")
        return n
    }

    private fun clickable(n: AccessibilityNodeInfo, long: Boolean = false): AccessibilityNodeInfo? { var t: AccessibilityNodeInfo? = n; while (t != null && !(if (long) t.isLongClickable else t.isClickable)) t = t.parent; return t }
    private fun bounds(n: AccessibilityNodeInfo) = Rect().also(n::getBoundsInScreen)

    /** Finds one visible element by its text, waiting for it to appear. Refuses to guess between several. */
    private suspend fun byText(text: String): AccessibilityNodeInfo {
        val want = text.trim(); if (want.isEmpty()) throw ToolError("Empty text.")
        val end = SystemClock.uptimeMillis() + 3000
        while (true) {
            checkScreen()
            val all = ArrayList<Pair<AccessibilityNodeInfo, List<String>>>()
            fun look(n: AccessibilityNodeInfo, d: Int) { if (d > 60 || !n.isVisibleToUser) return
                if (!n.isPassword) listOfNotNull(n.text, n.contentDescription, n.hintText).map { it.toString().trim() }.filter { it.isNotEmpty() }.let { if (it.isNotEmpty()) all += n to it }
                for (i in 0 until n.childCount) n.getChild(i)?.let { look(it, d + 1) } }
            visible().filter { it.type != AccessibilityWindowInfo.TYPE_INPUT_METHOD }.forEach { w -> rootOf(w)?.let { look(it, 0) } }
            val exact = all.filter { (_, t) -> t.any { it.equals(want, true) } }
            val hits = exact.ifEmpty { all.filter { (_, t) -> t.any { it.contains(want, true) } } }.map { it.first }.distinctBy { bounds(clickable(it) ?: it) }
            if (hits.size == 1) return hits[0]
            if (hits.size > 1) { val k = scale(); throw ToolError("${hits.size} elements match \"$want\": " + hits.take(8).joinToString { h -> bounds(h).let { "\"${label(h).take(40)}\" at ${(it.centerX() * k).roundToInt()},${(it.centerY() * k).roundToInt()}" } } + ". Use x and y, or element.") }
            if (SystemClock.uptimeMillis() > end) throw ToolError("\"$want\" is not on the screen.")
            delay(60)
        }
    }

    private fun onlyField(): AccessibilityNodeInfo {
        val l = ArrayList<AccessibilityNodeInfo>()
        fun look(n: AccessibilityNodeInfo) { if (!n.isVisibleToUser) return; if (n.isEditable) l += n; for (i in 0 until n.childCount) n.getChild(i)?.let(::look) }
        rootInActiveWindow?.let(::look)
        return l.singleOrNull() ?: throw ToolError("No field is focused: tap one first.")
    }

    private suspend fun tap(a: JSONObject): Result {
        val long = a.optBoolean("long"); val n = element(a) ?: a.optString("text").takeIf { it.isNotEmpty() }?.let { byText(it) }
        if (n != null) {
            val r = bounds(n)
            touchMark(r.exactCenterX(), r.exactCenterY())
            if (clickable(n, long)?.performAction(if (long) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK) == true) return done("Tapped.")
            gesture(r.exactCenterX(), r.exactCenterY(), null, null, if (long) 650 else 40)
        } else {
            if (!a.has("x") || !a.has("y")) throw ToolError("Give text, element, or x and y.")
            val k = scale(); val x = a.getDouble("x").toFloat() / k; val y = a.getDouble("y").toFloat() / k
            touchMark(x, y); gesture(x, y, null, null, if (long) 650 else 40)
        }
        return done("Tapped.")
    }

    private suspend fun gesture(x: Float, y: Float, x2: Float?, y2: Float?, ms: Long) {
        val b = size()
        fun cx(v: Float) = v.coerceIn(0f, b.width() - 1f)
        fun cy(v: Float) = v.coerceIn(0f, b.height() - 1f)
        val p = Path().apply { moveTo(cx(x), cy(y)); if (x2 != null && y2 != null) lineTo(cx(x2), cy(y2)) }
        val ok = suspendCancellableCoroutine<Boolean> { c ->
            val sent = dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, ms)).build(), object : GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) { if (c.isActive) c.resumeWith(kotlin.Result.success(true)) }
                override fun onCancelled(g: GestureDescription?) { if (c.isActive) c.resumeWith(kotlin.Result.success(false)) }
            }, null)
            if (!sent && c.isActive) c.resumeWith(kotlin.Result.success(false))
        }
        if (!ok) throw ToolError("The gesture was interrupted, try again.")
    }

    private suspend fun scroll(dir: String): Result {
        val action = when (dir) { "down" -> AccessibilityAction.ACTION_SCROLL_DOWN; "up" -> AccessibilityAction.ACTION_SCROLL_UP
            "left" -> AccessibilityAction.ACTION_SCROLL_LEFT; "right" -> AccessibilityAction.ACTION_SCROLL_RIGHT; else -> throw ToolError("Bad direction.") }
        var best: AccessibilityNodeInfo? = null; var area = 0
        fun look(n: AccessibilityNodeInfo) {
            if (n.isScrollable && action in n.actionList) { val r = Rect().also(n::getBoundsInScreen); if (r.width() * r.height() > area) { area = r.width() * r.height(); best = n } }
            for (i in 0 until n.childCount) n.getChild(i)?.let(::look)
        }
        rootInActiveWindow?.let(::look)
        if (best?.performAction(action.id) == true) return done("Scrolled.")
        val b = size(); val cx = b.width() / 2f; val cy = b.height() / 2f; val dx = b.width() * .3f; val dy = b.height() * .25f
        when (dir) { "down" -> gesture(cx, cy + dy, cx, cy - dy, 220); "up" -> gesture(cx, cy - dy, cx, cy + dy, 220)
            "right" -> gesture(cx + dx, cy, cx - dx, cy, 220); else -> gesture(cx - dx, cy, cx + dx, cy, 220) }
        return done("Scrolled.")
    }

    private suspend fun type(a: JSONObject): Result {
        val n = element(a)?.also { it.performAction(AccessibilityNodeInfo.ACTION_FOCUS); it.performAction(AccessibilityNodeInfo.ACTION_CLICK); delay(60); it.refresh() }
            ?: findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: onlyField()
        checkScreen()
        if (n.isPassword) throw ToolError("Password fields are off limits: ask the user to type it on the phone.")
        val old = if (a.optBoolean("append") && !n.isShowingHintText) n.text?.toString().orEmpty() else ""
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, old + a.getString("text")) }
        if (!n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) throw ToolError("This field does not accept text. Tap it and try again.")
        if (a.optBoolean("submit")) { delay(40); if (!n.performAction(AccessibilityAction.ACTION_IME_ENTER.id)) return done("Typed, but enter did not work: tap the send or search button.") }
        return done("Typed.")
    }

    private suspend fun key(k: String): Result {
        val ok = when (k) {
            "back" -> performGlobalAction(GLOBAL_ACTION_BACK); "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS); "notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            "quick_settings" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS); "lock_screen" -> performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            "enter" -> findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.performAction(AccessibilityAction.ACTION_IME_ENTER.id) == true
            else -> throw ToolError("Unknown key.")
        }
        if (!ok) throw ToolError("Android refused the key.")
        return done("Pressed $k.")
    }

    // ---------- what the owner sees ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()
    private fun overlay(w: Int, flags: Int) = WindowManager.LayoutParams(w, WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT)

    private var glow: Glow? = null

    /** Glow and pill stay on between one action and the next, and fade when Claude is done. */
    fun signal(text: String) = ui.launch {
        val g = glow ?: Glow(this@ControlService).also { v ->
            v.importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
            wm.addView(v, overlay(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED).apply {
                height = WindowManager.LayoutParams.MATCH_PARENT; fitInsetsTypes = 0; layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS })
            glow = v
        }
        g.show()
        val v = pill ?: TextView(this@ControlService).apply {
            textSize = 13f; setTextColor(0xFFFFFFFF.toInt()); typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(16), dp(9), dp(16), dp(9)); background = GradientDrawable().apply { setColor(0xF223211D.toInt()); cornerRadius = dp(20).toFloat() }
            setOnClickListener { Hub.stop(this@ControlService); hideSignal() }
            wm.addView(this, overlay(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = dp(4) })
            pill = this
        }
        v.text = "$text  ·  Ferma"
        pillJob?.cancel(); pillJob = launch { delay(7000); hideSignal() }
    }
    private fun touchMark(x: Float, y: Float) { ui.launch { glow?.touch(x, y) } }
    fun hideSignal() { ui.launch {
        pillJob?.cancel()
        pill?.let { runCatching { wm.removeView(it) } }; pill = null
        glow?.let { g -> g.hide { if (glow === g) { glow = null; runCatching { wm.removeView(g) } } } }
    } }

    /** Asks the owner on top of everything. No answer within 40 seconds means no. */
    suspend fun ask(title: String, body: String): Boolean = withContext(Dispatchers.Main) {
        val answer = CompletableDeferred<Boolean>()
        fun btn(t: String, bg: Int, fg: Int, v: Boolean) = TextView(this@ControlService).apply {
            text = t; textSize = 16f; gravity = Gravity.CENTER; setTextColor(fg); typeface = Typeface.DEFAULT_BOLD; minHeight = dp(52)
            background = GradientDrawable().apply { setColor(bg); cornerRadius = dp(14).toFloat() }
            filterTouchesWhenObscured = true
            setOnClickListener { answer.complete(v) }
        }
        val box = LinearLayout(this@ControlService).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(22), dp(22), dp(22))
            background = GradientDrawable().apply { setColor(0xFFFAF8F3.toInt()); cornerRadius = dp(24).toFloat() }
            addView(TextView(context).apply { text = title; textSize = 20f; setTextColor(0xFF23211D.toInt()); typeface = Typeface.DEFAULT_BOLD })
            addView(TextView(context).apply { text = body; textSize = 16f; setTextColor(0xFF6B665C.toInt()); maxLines = 10; setPadding(0, dp(8), 0, dp(18)) })
            addView(LinearLayout(context).apply {
                addView(btn("Rifiuta", 0xFFEAE6DB.toInt(), 0xFF23211D.toInt(), false), LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(10) })
                addView(btn("Consenti", 0xFFB9532F.toInt(), 0xFFFFFFFF.toInt(), true), LinearLayout.LayoutParams(0, dp(52), 1f))
            })
        }
        val lp = overlay((size().width() * .9f).toInt(), WindowManager.LayoutParams.FLAG_DIM_BEHIND or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE).apply { gravity = Gravity.CENTER; dimAmount = .6f; flags = flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv() }
        wm.addView(box, lp)
        try { withTimeoutOrNull(40_000) { answer.await() } ?: false } finally { runCatching { wm.removeView(box) } }
    }
}
