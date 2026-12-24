// SPDX-FileCopyrightText: 2026 Ciarlett
// SPDX-License-Identifier: AGPL-3.0-only

package it.vale.screencontroller

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class Screen { HOME, GRANTS, APPS, ADDRESS, LOG, ABOUT }
data class HomeState(val enabled: Boolean, val link: Link, val problem: String, val url: String, val fixed: Boolean, val grants: List<Grant>, val confirm: Boolean, val last: LogLine?)

private class Palette(val bg: Color, val card: Color, val line: Color, val ink: Color, val soft: Color, val accent: Color, val onAccent: Color, val good: Color)
private val Light = Palette(Color(0xFFFAF8F3), Color.White, Color(0xFFE8E3D8), Color(0xFF23211D), Color(0xFF6B665C), Color(0xFFB9532F), Color.White, Color(0xFF4C7A52))
private val Dark = Palette(Color(0xFF1F1E1B), Color(0xFF292824), Color(0xFF3B3934), Color(0xFFF1EDE4), Color(0xFFAAA497), Color(0xFFE58A66), Color(0xFF1F1E1B), Color(0xFF8DBE92))
private val LocalP = staticCompositionLocalOf { Light }
private val P @Composable get() = LocalP.current
private val Serif = FontFamily(Font(R.font.serif_400, FontWeight.Normal), Font(R.font.serif_600, FontWeight.SemiBold))
private val Title = TextStyle(fontFamily = Serif, fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = (-.3).sp)

@Composable fun AppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val p = if (dark) Dark else Light
    val s = (if (dark) darkColorScheme() else lightColorScheme()).copy(primary = p.accent, onPrimary = p.onAccent, background = p.bg, onBackground = p.ink, surface = p.bg, onSurface = p.ink,
        surfaceVariant = p.card, onSurfaceVariant = p.soft, outline = p.soft, outlineVariant = p.line, surfaceContainerHighest = p.line)
    CompositionLocalProvider(LocalP provides p) { MaterialTheme(s) { Surface(Modifier.fillMaxSize(), color = p.bg, contentColor = p.ink, content = content) } }
}

// ---------- building blocks ----------
@Composable private fun Card(m: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(m.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(P.card).border(1.dp, P.line, RoundedCornerShape(16.dp)), content = content)
@Composable private fun Rule() = HorizontalDivider(Modifier.padding(start = 56.dp), color = P.line)

@Composable private fun Item(icon: ImageVector, title: String, note: String? = null, m: Modifier = Modifier, end: @Composable () -> Unit = { Icon(Ic.ChevronRight, null, Modifier.size(18.dp), P.soft) }) =
    Row(m.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(22.dp), P.soft); Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) { Text(title, fontSize = 16.sp); if (note != null) Text(note, color = P.soft, fontSize = 14.sp, lineHeight = 19.sp) }
        Spacer(Modifier.width(12.dp)); end()
    }
@Composable private fun Big(text: String, icon: ImageVector?, primary: Boolean, m: Modifier = Modifier, onClick: () -> Unit) =
    Button(onClick, m.height(52.dp), shape = RoundedCornerShape(12.dp), border = if (primary) null else BorderStroke(1.dp, P.line),
        colors = if (primary) ButtonDefaults.buttonColors(P.accent, P.onAccent) else ButtonDefaults.buttonColors(P.card, P.ink)) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp)); Spacer(Modifier.width(10.dp)) }
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
@Composable private fun Toggle(on: Boolean) = Switch(on, null, colors = SwitchDefaults.colors(uncheckedTrackColor = P.bg, uncheckedBorderColor = P.soft, uncheckedThumbColor = P.soft))

@Composable private fun Back(onClick: () -> Unit) = IconButton(onClick, Modifier.offset(x = (-12).dp)) { Icon(Ic.ChevronLeft, "Indietro", Modifier.size(24.dp)) }
@Composable private fun Page(title: String, sub: String?, back: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).safeDrawingPadding().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Back(back); Text(title, style = Title)
        if (sub != null) Text(sub, color = P.soft, fontSize = 16.sp, lineHeight = 23.sp, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(24.dp)); content(); Spacer(Modifier.height(24.dp))
    }

// ---------- screens ----------
@Composable fun HomeScreen(s: HomeState, power: (Boolean) -> Unit, copy: (String) -> Unit, ask: (Grant) -> Unit, confirm: (Boolean) -> Unit, go: (Screen) -> Unit) =
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).safeDrawingPadding().padding(horizontal = 20.dp, vertical = 20.dp)) {
        val on = s.enabled && s.link == Link.ON; val need = s.grants.filter { !it.ok && it.essential }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.Smartphone, null, Modifier.size(20.dp), P.accent); Spacer(Modifier.width(8.dp)); Text("Claude Screen Controller", fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
        Spacer(Modifier.height(44.dp))
        Text(when { !s.enabled -> "Il controllo è spento"; on -> "Claude può usare il telefono"; s.link == Link.ERROR -> "Serve un controllo"; else -> "Collegamento in corso" }, style = Title)
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val dot by animateColorAsState(if (on) P.good else if (s.enabled) P.accent else P.soft, label = "stato")
            Box(Modifier.size(8.dp).background(dot, CircleShape)); Spacer(Modifier.width(10.dp))
            Text(when { !s.enabled -> "Claude non può vedere né toccare lo schermo"; s.problem.isNotEmpty() -> s.problem; on -> "Attivo"; else -> "Di solito basta qualche secondo" }, color = P.soft, fontSize = 16.sp, lineHeight = 22.sp)
        }
        Spacer(Modifier.height(24.dp))
        Big(if (s.enabled) "Spegni" else "Accendi", Ic.Power, !s.enabled, Modifier.fillMaxWidth()) { power(!s.enabled) }

        if (on && s.url.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Card {
                Column(Modifier.padding(16.dp)) {
                    Text("Aggiungilo in Claude come connettore personalizzato", fontSize = 16.sp)
                    Text(s.url, color = P.soft, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 8.dp, bottom = 14.dp))
                    Big("Copia indirizzo", Ic.Copy, true, Modifier.fillMaxWidth()) { copy(s.url) }
                }
            }
        }
        if (need.isNotEmpty()) {
            Text("Da completare", fontSize = 14.sp, color = P.soft, modifier = Modifier.padding(top = 28.dp, bottom = 8.dp))
            Card { need.forEachIndexed { i, g -> if (i > 0) Rule(); Item(g.icon, g.title, g.why, Modifier.clickable(role = Role.Button) { ask(g) }) } }
        }
        Text("Impostazioni", fontSize = 14.sp, color = P.soft, modifier = Modifier.padding(top = 28.dp, bottom = 8.dp))
        Card {
            fun Modifier.to(x: Screen) = clickable(role = Role.Button) { go(x) }
            Item(Ic.KeyRound, "Permessi", s.grants.count { it.ok }.let { if (it == s.grants.size) "Tutti concessi" else "$it su ${s.grants.size}" }, Modifier.to(Screen.GRANTS)); Rule()
            Item(Ic.Link, "Indirizzo", if (s.fixed) "Fisso" else "Temporaneo", Modifier.to(Screen.ADDRESS)); Rule()
            Item(Ic.ShieldCheck, "Chiedi conferma", "Per SMS, chiamate e file da sovrascrivere", Modifier.toggleable(s.confirm, role = Role.Switch, onValueChange = confirm)) { Toggle(s.confirm) }; Rule()
            Item(Ic.Ban, "App bloccate", "Banche, pagamenti e password", Modifier.to(Screen.APPS)); Rule()
            Item(Ic.Activity, "Attività e accessi", s.last?.text ?: "Ancora nessuna azione", Modifier.to(Screen.LOG)); Rule()
            Item(Ic.Info, "Informazioni", null, Modifier.to(Screen.ABOUT))
        }
    }

@Composable fun PairScreen(p: PairRequest, answer: (Boolean) -> Unit) =
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 48.dp)) {
        Text("${p.name} vuole usare il telefono", style = Title)
        Text("Approva solo se l'hai chiesto tu e la pagina aperta da Claude mostra questo numero.", color = P.soft, fontSize = 16.sp, lineHeight = 23.sp, modifier = Modifier.padding(top = 10.dp))
        Text(p.number, fontFamily = Serif, fontSize = 112.sp, lineHeight = 120.sp, color = P.accent, modifier = Modifier.padding(vertical = 28.dp))
        Text("Richiesta da ${p.host}", color = P.soft, fontSize = 14.sp)
        Spacer(Modifier.height(24.dp))
        Big("Approva", Ic.Check, true, Modifier.fillMaxWidth()) { answer(true) }
        Spacer(Modifier.height(10.dp))
        Big("Rifiuta", null, false, Modifier.fillMaxWidth()) { answer(false) }
    }

@Composable fun GrantsScreen(l: List<Grant>, ask: (Grant) -> Unit, info: () -> Unit, back: () -> Unit) = Page("Permessi", "Tocca una voce per concederla. Puoi lasciarne fuori alcune: quelle funzioni non andranno.", back) {
    Card { l.forEachIndexed { i, g -> if (i > 0) Rule()
        if (g.ok) Item(g.icon, g.title, g.why) { Icon(Ic.Check, "Concesso", Modifier.size(20.dp), P.good) } else Item(g.icon, g.title, g.why, Modifier.clickable(role = Role.Button) { ask(g) }) } }
    if (l.any { !it.ok }) { Spacer(Modifier.height(16.dp))
        Card { Item(Ic.Info, "Una voce è grigia?", "Apri qui, tocca ⋮ in alto e scegli «Consenti impostazioni con limitazioni»", Modifier.clickable(role = Role.Button, onClick = info)) } }
}

@Composable fun AddressScreen(key: String, save: (String) -> Unit, site: () -> Unit, back: () -> Unit) = Page("Indirizzo", "È la strada con cui Claude raggiunge il telefono.", back) {
    var fixed by remember { mutableStateOf(key.isNotEmpty()) }; var v by remember { mutableStateOf(key) }
    Card {
        @Composable fun Choice(on: Boolean, t: String, n: String, f: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(role = Role.RadioButton, onClick = f).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(on, null); Spacer(Modifier.width(16.dp)); Column { Text(t, fontSize = 16.sp); Text(n, color = P.soft, fontSize = 14.sp, lineHeight = 19.sp) } }
        Choice(!fixed, "Temporaneo", "Pronto subito, senza account. Cambia se l'app si chiude o il telefono si riavvia, e va aggiornato in Claude.") { fixed = false }; Rule()
        Choice(fixed, "Fisso", "Resta sempre lo stesso. Serve un account ngrok gratuito.") { fixed = true }
    }
    if (fixed) {
        Spacer(Modifier.height(20.dp))
        OutlinedTextField(v, { v = it.trim() }, Modifier.fillMaxWidth(), label = { Text("Chiave ngrok (authtoken)") }, singleLine = true, shape = RoundedCornerShape(12.dp))
        TextButton(site, contentPadding = PaddingValues(0.dp)) { Text("Apri ngrok per copiarla", fontSize = 15.sp) }
    }
    Spacer(Modifier.height(20.dp))
    Button({ save(if (fixed) v else "") }, Modifier.fillMaxWidth().height(52.dp), enabled = !fixed || v.length > 20, shape = RoundedCornerShape(12.dp)) { Text("Salva", fontSize = 16.sp) }
}

@Composable fun LogScreen(l: List<LogLine>, revoke: () -> Unit, back: () -> Unit) = Page("Attività e accessi", null, back) {
    val f = remember { SimpleDateFormat("HH:mm", Locale.ITALY) }
    if (l.isEmpty()) Text("Qui vedrai ogni azione di Claude.", color = P.soft, fontSize = 16.sp)
    else Card { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { l.forEach { Row {
        Text(f.format(Date(it.time)), color = P.soft, fontSize = 15.sp, modifier = Modifier.width(56.dp)); Text(if (it.ok) it.text else "${it.text} (non riuscito)", fontSize = 15.sp) } } } }
    Spacer(Modifier.height(24.dp))
    Big("Revoca tutti gli accessi", Ic.Trash2, false, Modifier.fillMaxWidth(), revoke)
    Text("Claude dovrà chiedere di nuovo la tua approvazione.", color = P.soft, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
}

@Composable fun AboutScreen(licenses: String, back: () -> Unit) = Page("Informazioni", "Progetto personale e indipendente. Non è un'app di Anthropic. Il controllo gira sul telefono; per arrivarci, i dati passano dal tunnel di Cloudflare o di ngrok.", back) {
    Text("Licenze", fontFamily = Serif, fontSize = 22.sp, modifier = Modifier.padding(bottom = 10.dp)); Text(licenses, color = P.soft, fontSize = 12.sp, lineHeight = 17.sp)
}

@Composable fun AppsScreen(apps: List<Pair<String, String>>, blocked: (String) -> Boolean, set: (String, Boolean) -> Unit, back: () -> Unit) {
    var q by remember { mutableStateOf("") }
    // Blocked ones first, in an order that does not jump while the user is switching them.
    val order = remember(apps) { apps.sortedByDescending { blocked(it.second) } }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Back(back); Text("App bloccate", style = Title)
        Text("Claude non può aprirle, vederle o toccarle.", color = P.soft, fontSize = 16.sp, modifier = Modifier.padding(top = 6.dp))
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(vertical = 14.dp), label = { Text("Cerca") }, singleLine = true, shape = RoundedCornerShape(12.dp))
        LazyColumn(Modifier.fillMaxSize()) { items(order.filter { it.first.contains(q, true) }, key = { it.second }) { (name, pkg) ->
            val b = blocked(pkg)
            Row(Modifier.fillMaxWidth().toggleable(b, role = Role.Switch) { set(pkg, it) }.heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f).padding(end = 12.dp), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Toggle(b) }
            HorizontalDivider(color = P.line)
        } }
    }
}
