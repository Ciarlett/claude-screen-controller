// SPDX-FileCopyrightText: 2026 Ciarlett
// SPDX-License-Identifier: AGPL-3.0-only

package it.vale.screencontroller

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h1100dp-xhdpi")
class AppTest {
    private val c get() = ApplicationProvider.getApplicationContext<Application>()

    @Test fun guard() {
        for (p in listOf("com.latuabanca.app", "it.bnl.apps.banking", "com.paypal.android.p2pmobile", "com.google.android.apps.walletnfcrel", "com.google.android.apps.authenticator2", "it.vale.screencontroller")) assertTrue(p, Guard.isBlocked(p, emptySet(), emptySet()))
        for (p in listOf("com.whatsapp", "com.android.chrome", "com.zhiliaoapp.musically", "com.marvel.spiderman")) assertFalse(p, Guard.isBlocked(p, emptySet(), emptySet()))
        assertTrue(Guard.isBlocked("it.vale.screencontroller", emptySet(), setOf("it.vale.screencontroller")))
        assertEquals("Il tuo codice è [codice nascosto]", Guard.hideCodes("Il tuo codice è 482913"))
        assertTrue(Access.redirectOk("https://claude.ai/api/mcp/auth_callback"))
        for (u in listOf("https://claude.ai.evil.com/api/mcp/auth_callback", "https://claude.ai@evil.com/api/mcp/auth_callback", "https://evil.com", "http://evil.com", "https://claude.ai/altro", "javascript:alert(1)")) assertFalse(u, Access.redirectOk(u))
    }

    @Test fun tunnelLines() {
        assertEquals(TunnelEvent.Address("https://a-b-c1.trycloudflare.com"), TunnelEvent.quick("2026 INF |  https://a-b-c1.trycloudflare.com      |"))
        assertNull(TunnelEvent.quick("Requesting new quick Tunnel on trycloudflare.com..."))
        assertNull(TunnelEvent.quick("Post \"https://api.trycloudflare.com/tunnel\""))
        assertEquals(TunnelEvent.Up, TunnelEvent.quick("INF Registered tunnel connection connIndex=0"))
        assertEquals(TunnelEvent.Address("https://x.ngrok-free.dev"), TunnelEvent.fixed("URL https://x.ngrok-free.dev"))
        assertTrue((TunnelEvent.fixed("ERROR failed ERR_NGROK_105") as TunnelEvent.Failed).fatal)
    }

    /** Whole on/off cycle with a stand-in for the tunnel program. */
    @Test fun hub() = runBlocking {
        val n = File(c.filesDir, "n"); val f = File(c.filesDir, "finto").apply { writeText("#!/bin/sh\necho \$\$ > ${c.filesDir}/pid\necho x >> ${n.path}\necho \"| https://prova-\$(wc -l < ${n.path} | tr -d ' ').trycloudflare.com |\"\necho 'INF Registered tunnel connection'\nexec sleep 300\n"); setExecutable(true) }
        val real = Hub.binary; Hub.binary = { _, _ -> f }
        Hub.start(c); withTimeout(8000) { Store.link.first { it == Link.ON } }
        assertEquals("https://prova-1.trycloudflare.com", Store.address.value)
        val slow = async(Dispatchers.Default) { Hub.track { ControlService.run(c, "wait", JSONObject("""{"seconds":10}""")) } }
        delay(500); val t = System.currentTimeMillis(); Hub.stop(c)
        assertFalse(slow.await().ok); assertTrue("fermato subito", System.currentTimeMillis() - t < 1500)
        assertFalse(ControlService.run(c, "device_info", JSONObject()).ok)
        assertEquals("indirizzo conservato", "https://prova-1.trycloudflare.com", Store.address.value)
        Hub.start(c); assertEquals(Link.ON, Store.link.value); assertEquals("https://prova-1.trycloudflare.com", Store.address.value)
        assertTrue(ControlService.run(c, "device_info", JSONObject()).ok)
        Runtime.getRuntime().exec(arrayOf("kill", File(c.filesDir, "pid").readText().trim()))
        withTimeout(15000) { Store.address.first { it == "https://prova-2.trycloudflare.com" } }
        Hub.setKey(c, "k".repeat(30)); Hub.stop(c); assertEquals(Link.OFF, Store.link.value); assertEquals("", Store.address.value)
        Hub.setKey(c, ""); Hub.binary = real
    }

    /** The real server inside the app, driven by the official MCP client in e2e.mjs. */
    @Test fun server() = runBlocking {
        val port = System.getenv("E2E"); Assume.assumeNotNull(port)
        Store.setEnabled(true); Store.address.value = ""
        val app = McpServer(c).start(); File(port!!).writeText("$app")
        val job = launch(Dispatchers.Default) { var i = 0; while (true) { val p = Store.pair.first { it != null }!!; Hub.answerPair(p, i++ > 0) } }
        withTimeout(60_000) { while (!File("$port.done").exists()) delay(200) }
        job.cancel(); Access.revokeAll(); File("$port.revoked").writeText("1"); delay(1500)
        assertEquals("ok", File("$port.done").readText())
    }

    private fun shot(n: String, dark: Boolean = false, f: @Composable () -> Unit) = captureRoboImage("build/shot/$n.png") { AppTheme(dark, f) }
    @Test fun screens() {
        val g = Grants.all(c); val url = "https://verde-lago-sette.trycloudflare.com/mcp"
        val off = HomeState(false, Link.OFF, "", "", false, g, true, null); val on = HomeState(true, Link.ON, "", url, false, g.map { it.copy(ok = true) }, true, LogLine(0, "Apre WhatsApp", true))
        shot("1") { HomeScreen(off, {}, {}, {}, {}, {}) }; shot("2") { HomeScreen(on, {}, {}, {}, {}, {}) }; shot("3", true) { HomeScreen(on, {}, {}, {}, {}, {}) }
        shot("4") { PairScreen(PairRequest("r", "47", "Claude", "claude.ai")) {} }; shot("5") { GrantsScreen(g.mapIndexed { i, x -> x.copy(ok = i < 3) }, {}, {}, {}) }
        shot("6") { AddressScreen("chiave-di-prova", {}, {}, {}) }; shot("7") { AppsScreen(listOf("Chrome" to "a", "PayPal" to "com.paypal", "WhatsApp" to "w"), { "paypal" in it }, { _, _ -> }, {}) }
        shot("8") { androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.ic_fg), null, Modifier.size(200.dp).background(Color(0xFFB9532F))) }
    }

    @Test @Config(sdk = [34], qualifiers = "w400dp-h860dp-xhdpi") fun glow() {
        for ((n, light) in listOf("a" to true, "b" to false)) for (m in 0..2) for (old in listOf(false, true)) {
            val g = Glow(c); if (old) Glow::class.java.getDeclaredField("shader").apply { isAccessible = true }.set(g, null)
            var now = 1000L; g.clock = { now }
            g.measure(android.view.View.MeasureSpec.makeMeasureSpec(800, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(1720, android.view.View.MeasureSpec.EXACTLY)); g.layout(0, 0, 800, 1720)
            g.show(); now = 2000L + m * 900; g.touch(400f, 1000f); now += 200
            val b = android.graphics.Bitmap.createBitmap(800, 1720, android.graphics.Bitmap.Config.ARGB_8888)
            val cv = android.graphics.Canvas(b); cv.drawColor(if (light) 0xFFFFFFFF.toInt() else 0xFF0B141A.toInt()); g.draw(cv)
            File("build/shot").mkdirs(); File("build/shot/g-$n$m-$old.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it) }
        }
    }
}
