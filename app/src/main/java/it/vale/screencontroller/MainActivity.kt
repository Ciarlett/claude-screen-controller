// SPDX-FileCopyrightText: 2026 Ciarlett
// SPDX-License-Identifier: AGPL-3.0-only

package it.vale.screencontroller

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private var grants by mutableStateOf<List<Grant>>(emptyList())
    private var asked: Grant? = null
    private val perms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        grants = Grants.all(this)
        // Android stops showing the popup after two refusals: open the app page instead.
        if (r.values.any { !it } && asked?.runtime?.none { shouldShowRequestPermissionRationale(it) } == true) appInfo()
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge()
        if (android.os.Build.VERSION.SDK_INT >= 31) window.setHideOverlayWindows(true)
        grants = Grants.all(this)
        setContent {
            val enabled by Store.enabled.collectAsStateWithLifecycle(); val address by Store.address.collectAsStateWithLifecycle()
            val link by Store.link.collectAsStateWithLifecycle(); val problem by Store.problem.collectAsStateWithLifecycle()
            val pair by Store.pair.collectAsStateWithLifecycle(); val ngrok by Store.ngrok.collectAsStateWithLifecycle()
            val confirm by Store.confirm.collectAsStateWithLifecycle(); val log by Store.log.collectAsStateWithLifecycle()
            val blocked by Store.blocked.collectAsStateWithLifecycle(); val allowed by Store.allowed.collectAsStateWithLifecycle()
            var screen by remember { mutableStateOf(Screen.HOME) }
            val home = { screen = Screen.HOME }
            BackHandler(screen != Screen.HOME) { home() }
            AppTheme {
                val p = pair
                if (p != null) PairScreen(p) { Hub.answerPair(p, it) }
                else when (screen) {
                    Screen.HOME -> HomeScreen(HomeState(enabled, link, problem, if (address.isEmpty()) "" else "$address/mcp", ngrok.isNotEmpty(), grants, confirm, log.firstOrNull()), { on -> if (on) Hub.start(this) else Hub.stop(this) },
                        ::copy, ::ask, Store::setConfirm) { screen = it }
                    Screen.GRANTS -> GrantsScreen(grants, ::ask, ::appInfo, home)
                    Screen.APPS -> { val list = remember { DeviceTools(this, null).apps().filterNot { Guard.isAlways(it.second) } }
                        AppsScreen(list, { Guard.isBlocked(it, blocked, allowed) }, Store::setBlocked, home) }
                    Screen.ADDRESS -> AddressScreen(ngrok, { Hub.setKey(this, it); toast("Salvato"); home() }, { open("https://dashboard.ngrok.com/get-started/your-authtoken") }, home)
                    Screen.LOG -> LogScreen(log, { Hub.revokeAll(); toast("Accessi revocati") }, home)
                    Screen.ABOUT -> AboutScreen(remember { assets.open("licenze.txt").bufferedReader().readText() }, home)
                }
            }
        }
    }

    override fun onResume() { super.onResume(); grants = Grants.all(this) }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun copy(v: String) { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Indirizzo", v)); toast("Indirizzo copiato") }
    private fun open(u: String) { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } }
    private fun appInfo() = startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    private fun ask(g: Grant) {
        asked = g
        if (g.runtime.isNotEmpty()) perms.launch(g.runtime.toTypedArray())
        else runCatching { startActivity(g.settings!!) }.onFailure { appInfo() }
    }
}
