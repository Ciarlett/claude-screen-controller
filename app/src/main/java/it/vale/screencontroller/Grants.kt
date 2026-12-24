// SPDX-FileCopyrightText: 2026 Ciarlett
// SPDX-License-Identifier: AGPL-3.0-only

package it.vale.screencontroller

import android.Manifest
import androidx.compose.ui.graphics.vector.ImageVector
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings

/** One line of the setup list. [runtime] = normal permission popup, [settings] = a system page. */
data class Grant(val icon: ImageVector, val title: String, val why: String, val ok: Boolean, val runtime: List<String> = emptyList(), val settings: Intent? = null, val essential: Boolean = false)

object Grants {
    fun all(c: Context): List<Grant> {
        val pkg = Uri.parse("package:${c.packageName}")
        fun has(vararg p: String) = p.all { c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        fun ask(i: ImageVector, t: String, w: String, vararg p: String) = Grant(i, t, w, has(*p), runtime = p.toList())
        fun page(i: ImageVector, t: String, w: String, ok: Boolean, action: String, data: Uri? = pkg, essential: Boolean = false) = Grant(i, t, w, ok, settings = Intent(action, data), essential = essential)
        val me = ComponentName(c, ControlService::class.java)
        val access = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty().split(':').any { ComponentName.unflattenFromString(it) == me }
        val nm = c.getSystemService(NotificationManager::class.java)
        val fine = Manifest.permission.ACCESS_FINE_LOCATION
        return listOfNotNull(
            page(Ic.Accessibility, "Controllo dello schermo", "In Accessibilità, attiva questa app", access, Settings.ACTION_ACCESSIBILITY_SETTINGS, null, true),
            if (Build.VERSION.SDK_INT >= 33) ask(Ic.Bell, "Mostrare notifiche", "Per avvisarti e avere sempre il tasto Spegni", Manifest.permission.POST_NOTIFICATIONS).copy(essential = true) else null,
            page(Ic.BatteryCharging, "Batteria senza limiti", "Resta collegato anche a schermo spento", c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName), Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, essential = true),
            page(Ic.AppWindow, "Aprire app", "Aprire le app anche dallo sfondo", Settings.canDrawOverlays(c), Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
            page(Ic.BellRing, "Leggere le notifiche", "Sapere cosa è arrivato", nm.isNotificationListenerAccessGranted(ComponentName(c, NotificationReader::class.java)), Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, null),
            page(Ic.Folder, "File", "Leggere e salvare file e foto", runCatching { Environment.isExternalStorageManager() }.getOrDefault(false), Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION),
            ask(Ic.Users, "Contatti", "Trovare un numero", Manifest.permission.READ_CONTACTS),
            ask(Ic.Calendar, "Calendario", "Leggere gli impegni", Manifest.permission.READ_CALENDAR),
            ask(Ic.MessageSquare, "SMS", "Leggerli e inviarli", Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS),
            ask(Ic.Phone, "Telefono", "Avviare chiamate", Manifest.permission.CALL_PHONE),
            ask(Ic.MapPin, "Posizione", "Sapere dove si trova il telefono", fine, Manifest.permission.ACCESS_COARSE_LOCATION),
            // Android only accepts the background request after the first one was granted.
            if (has(fine)) ask(Ic.MapPinned, "Posizione sempre", "Scegli «Consenti sempre»", Manifest.permission.ACCESS_BACKGROUND_LOCATION) else null,
            page(Ic.Sun, "Luminosità", "Modificare le impostazioni di sistema", Settings.System.canWrite(c), Settings.ACTION_MANAGE_WRITE_SETTINGS),
            page(Ic.Moon, "Non disturbare", "Attivarlo e disattivarlo", nm.isNotificationPolicyAccessGranted, Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS, null),
        )
    }
}
