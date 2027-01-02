package app.declic.sys

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.net.TetheringInterface
import android.net.TetheringManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import app.declic.actions.Sys
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** Ce qu'il reste à obtenir sur un écran du système : l'état voulu, et où se trouve l'interrupteur. */
class Goal(val title: String, val intent: Intent, val pkg: String, /** Noms possibles de l'écran, pour ne jamais agir sur un autre. */ val screens: Set<String>, /** Faux : le geste est toujours laissé à la personne. */ val auto: Boolean, val want: Boolean?, val labels: List<String>, val kind: Panels.Kind, private val read: () -> Boolean?) {
    /** Vrai quand l'interrupteur a été vu dans la bonne position, pour les états qu'Android ne laisse pas lire. */
    @Volatile var seen = false
    fun state(): Boolean? = if (seen) want ?: true else try { read() } catch (_: Exception) { null }
    fun reached() = seen || (want != null && state() == want)
}

/**
 * Réglages qu'Android réserve au système. Déclic n'a aucun droit spécial : il ouvre le bon écran,
 * attend que l'état change, puis rend la main. L'interrupteur est touché par la personne,
 * ou par le service d'accessibilité si elle l'a activé.
 */
object Panels {
    /** SWITCH : un interrupteur. BUTTON : un bouton désigné par son texte. DIALOG : la question du système elle-même. */
    enum class Kind { SWITCH, BUTTON, DIALOG }

    private class P(val what: String, val intents: List<Intent>, val rows: List<String> = emptyList(), val kind: Kind = Kind.SWITCH, val read: (Context) -> Boolean? = { null })
    private fun p(what: String, vararg actions: String, rows: List<String> = emptyList(), read: (Context) -> Boolean? = { null }) = P(what, actions.map { Intent(it) }, rows, read = read)
    private fun secure(c: Context, k: String) = Settings.Secure.getInt(c.contentResolver, k, 0) == 1

    // « rows » : noms des textes dans l'app Paramètres, lus dans la langue du téléphone. Vide = interrupteur principal de l'écran.
    private val all = mapOf(
        "hotspot" to p("le partage de connexion", "com.android.settings.WIFI_TETHER_SETTINGS", "android.settings.TETHER_SETTINGS", read = ::hotspot),
        "wifi" to p("le Wi-Fi", Settings.ACTION_WIFI_SETTINGS) { it.getSystemService(WifiManager::class.java).isWifiEnabled },
        "airplane" to p("le mode avion", Settings.ACTION_AIRPLANE_MODE_SETTINGS, rows = listOf("airplane_mode")) { Sys.airplane(it) },
        "nfc" to p("le NFC", Settings.ACTION_NFC_SETTINGS) { android.nfc.NfcAdapter.getDefaultAdapter(it)?.isEnabled },
        "gps" to p("la localisation", Settings.ACTION_LOCATION_SOURCE_SETTINGS) { it.getSystemService(android.location.LocationManager::class.java).isLocationEnabled },
        "saver" to p("l'économiseur de batterie", Settings.ACTION_BATTERY_SAVER_SETTINGS) { it.getSystemService(PowerManager::class.java).isPowerSaveMode },
        "nightlight" to p("l'éclairage nocturne", Settings.ACTION_NIGHT_DISPLAY_SETTINGS) { secure(it, "night_display_activated") },
        "dark" to p("l'apparence sombre", "android.settings.DARK_THEME_SETTINGS") { it.resources.configuration.isNightModeActive },
        "aod" to p("l'écran toujours actif", "android.settings.LOCK_SCREEN_SETTINGS", Settings.ACTION_DISPLAY_SETTINGS, rows = listOf("doze_always_on_title", "doze_always_on_title2")) { secure(it, "doze_always_on") },
        "inversion" to p("l'inversion des couleurs", "android.settings.COLOR_INVERSION_SETTINGS", Settings.ACTION_ACCESSIBILITY_SETTINGS) { secure(it, "accessibility_display_inversion_enabled") },
        "colors" to p("la correction des couleurs", "com.android.settings.ACCESSIBILITY_COLOR_SPACE_SETTINGS", Settings.ACTION_ACCESSIBILITY_SETTINGS) { secure(it, "accessibility_display_daltonizer_enabled") },
        "captions" to p("les sous-titres", Settings.ACTION_CAPTIONING_SETTINGS) { it.getSystemService(android.view.accessibility.CaptioningManager::class.java).isEnabled },
        "contrast" to p("le texte à contraste élevé", "android.settings.TEXT_READING_SETTINGS", Settings.ACTION_ACCESSIBILITY_SETTINGS, rows = listOf("accessibility_toggle_high_text_contrast_preference_title")) { secure(it, "high_text_contrast_enabled") },
        "mono" to p("l'audio mono", Settings.ACTION_ACCESSIBILITY_SETTINGS, rows = listOf("accessibility_toggle_primary_mono_title")) { Settings.System.getInt(it.contentResolver, "master_mono", 0) == 1 },
    )

    // Android 16 publie les partages en cours ; avant, seule l'annonce permanente du système les donne.
    private var tether: CompletableFuture<Unit>? = null
    @Volatile private var tethered: Boolean? = null
    private fun hotspot(c: Context): Boolean? {
        if (Build.VERSION.SDK_INT >= 36) {
            val f = synchronized(this) { tether ?: CompletableFuture<Unit>().also { f -> tether = f
                c.applicationContext.getSystemService(TetheringManager::class.java).registerTetheringEventCallback({ it.run() }, object : TetheringManager.TetheringEventCallback { override fun onTetheredInterfacesChanged(s: Set<TetheringInterface>) { tethered = s.any { it.type == TetheringManager.TETHERING_WIFI }; f.complete(Unit) } })
            } }
            try { f.get(1500, TimeUnit.MILLISECONDS) } catch (_: Exception) {}; tethered?.let { return it }
        }
        return c.registerReceiver(null, IntentFilter("android.net.conn.TETHER_STATE_CHANGED"))?.getStringArrayListExtra("tetherArray")?.any(::wifiShare)
    }
    /** Les partages par câble ou Bluetooth ont leurs propres noms d'interface. */
    internal fun wifiShare(name: String) = !Regex("(usb|rndis|ncm|bt|eth).*").matches(name)

    private fun simScreen(sub: Int) = listOf(Intent(Settings.ACTION_NETWORK_OPERATOR_SETTINGS).putExtra(Settings.EXTRA_SUB_ID, sub), Intent(Settings.ACTION_DATA_ROAMING_SETTINGS).putExtra(Settings.EXTRA_SUB_ID, sub))
    // Depuis Android 15, l'interrupteur des données et le choix de la SIM sont sur la page qui liste les SIM.
    private fun dataScreen(sub: Int) = if (Build.VERSION.SDK_INT >= 35) listOf(Intent("android.settings.MANAGE_ALL_SIM_PROFILES_SETTINGS")) + simScreen(sub) else simScreen(sub)
    @android.annotation.SuppressLint("MissingPermission") // ACCESS_NETWORK_STATE suffit ; Goal.state() traite un refus comme « inconnu »
    private fun dataOn(c: Context, sub: Int) = c.getSystemService(TelephonyManager::class.java).createForSubscriptionId(sub).isDataEnabled

    /** state : on, off ou toggle. */
    fun set(c: Context, id: String, state: String) = run(c, all.getValue(id), state)

    fun data(c: Context, state: String) {
        val sub = SubscriptionManager.getDefaultDataSubscriptionId(); if (sub == SubscriptionManager.INVALID_SUBSCRIPTION_ID) throw IllegalStateException("Aucune carte SIM active")
        run(c, P("les données mobiles", dataScreen(sub), listOf("mobile_data_settings_title")) { dataOn(it, sub) }, state)
    }

    /** Jusqu'à Android 14, l'interrupteur « Données mobiles » de la page d'une SIM propose d'en faire la SIM de données. Ensuite, c'est une liste où la personne choisit. */
    fun sim(c: Context, sub: Int, name: String) = go(c, "utiliser $name pour les données mobiles", P("", dataScreen(sub), listOf("mobile_data_settings_title")) { SubscriptionManager.getDefaultDataSubscriptionId() == sub && dataOn(it, sub) }, true, auto = Build.VERSION.SDK_INT < 35)

    fun bluetooth(c: Context, state: String) {
        val read = { x: Context -> x.getSystemService(android.bluetooth.BluetoothManager::class.java).adapter?.isEnabled }; val want = want(state, read(c)) ?: throw IllegalStateException("Ce téléphone n'a pas de Bluetooth")
        // La question du système n'existe pas sur tous les téléphones pour l'arrêt : l'écran des Paramètres sert alors de repli.
        val ask = Intent(if (want) android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE else "android.bluetooth.adapter.action.REQUEST_DISABLE"); val dialog = ask.resolveActivity(c.packageManager) != null
        go(c, verb(want) + " le Bluetooth", if (dialog) P("", listOf(ask), kind = Kind.DIALOG, read = read) else P("", listOf(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)), read = read), want)
    }

    fun forceStop(c: Context, pkg: String, name: String) = go(c, "forcer l'arrêt de $name", P("", listOf(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))), listOf("force_stop"), Kind.BUTTON) { it.packageManager.getApplicationInfo(pkg, 0).flags and ApplicationInfo.FLAG_STOPPED != 0 }, true)

    internal fun want(state: String, now: Boolean?): Boolean? = when (state) { "off" -> false; "toggle" -> now?.not(); else -> true }
    private fun verb(on: Boolean?) = when (on) { true -> "activer"; false -> "désactiver"; null -> "changer" }
    private fun run(c: Context, p: P, state: String) { val w = want(state, try { p.read(c) } catch (_: Exception) { null }); go(c, "${verb(w)} ${p.what}", p, w) }

    private fun go(c: Context, title: String, p: P, want: Boolean?, auto: Boolean = true) {
        val i = p.intents.firstOrNull { it.resolveActivity(c.packageManager) != null } ?: throw IllegalStateException("Cet écran des Paramètres n'existe pas sur ce téléphone")
        val a = c.packageManager.resolveActivity(i, 0)!!.activityInfo; val pkg = a.packageName
        val l = p.rows.mapNotNull { text(c, pkg, it) }
        // Certains écrans récents (liste des SIM, fiche d'une app) s'ouvrent dans une activité commune. On ne l'accepte que pour un élément désigné par son texte.
        val g = Goal(title, i, pkg, setOfNotNull(a.targetActivity ?: a.name, "com.android.settings.spa.SpaActivity".takeIf { l.isNotEmpty() }), auto && (p.rows.isEmpty() || l.isNotEmpty()), want, l, p.kind) { p.read(c) }
        if (!g.reached()) Prompts.guide(c, g)
    }

    /** Texte d'une app du système, dans la langue du téléphone. */
    fun text(c: Context, pkg: String, name: String): String? = try { c.packageManager.getResourcesForApplication(pkg).let { r -> r.getIdentifier(name, "string", pkg).takeIf { it != 0 }?.let { r.getString(it) } } } catch (_: Exception) { null }
}
