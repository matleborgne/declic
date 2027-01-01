package app.declic.actions

import android.app.NotificationManager
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.AlarmClock
import android.provider.Settings
import android.view.KeyEvent
import app.declic.actions.Registry.bool
import app.declic.actions.Registry.def
import app.declic.actions.Registry.num
import app.declic.actions.Registry.onOff
import app.declic.actions.Registry.opt
import app.declic.actions.Registry.par
import app.declic.actions.Registry.txt
import app.declic.auto.A11y
import app.declic.core.Packed
import app.declic.core.Values
import app.declic.sys.Access
import app.declic.sys.Shell

/** on / off / toggle → état voulu. */
private fun Args.want(current: () -> Boolean) = when (o("state")) { "off" -> false; "toggle" -> !current(); else -> true }
private val SHZ = listOf(Access.SHIZUKU)

internal fun device() {
    val state = opt("state", "État", *onOff)
    def("volume", "Régler le volume", Cat.DEVICE, "volume_up", "Régler le volume {stream} à {level} %", opt("stream", "Type", "3" to "multimédia", "2" to "de la sonnerie", "5" to "des notifications", "4" to "des alarmes", "0" to "des appels", "1" to "du système"), num("level", "Niveau", "50"), needs = emptyList(), kw = "son") {
        val am = c.getSystemService(AudioManager::class.java); val st = o("stream").toInt(); val lo = am.getStreamMinVolume(st); val hi = am.getStreamMaxVolume(st)
        try { am.setStreamVolume(st, lo + Math.round((hi - lo) * n("level").coerceIn(0.0, 100.0) / 100).toInt(), 0) } catch (e: SecurityException) { throw IllegalStateException("Le téléphone est en mode silencieux : autorisez l'accès à Ne pas déranger pour changer ce volume") }
        null
    }
    def("volget", "Obtenir le volume", Cat.DEVICE, "volume_up", "Obtenir le volume {stream}", opt("stream", "Type", "3" to "multimédia", "2" to "de la sonnerie", "4" to "des alarmes", "0" to "des appels")) {
        val am = c.getSystemService(AudioManager::class.java); val st = o("stream").toInt(); val lo = am.getStreamMinVolume(st); Math.round(100.0 * (am.getStreamVolume(st) - lo) / (am.getStreamMaxVolume(st) - lo)).toDouble()
    }
    def("ringer", "Mode silencieux", Cat.DEVICE, "volume_off", "Passer en mode {mode}", opt("mode", "Mode", "silent" to "silencieux", "vibrate" to "vibreur", "normal" to "sonnerie"), needs = listOf(Access.DND), kw = "sonnerie muet vibreur réunion") {
        c.getSystemService(AudioManager::class.java).ringerMode = when (o("mode")) { "vibrate" -> AudioManager.RINGER_MODE_VIBRATE; "normal" -> AudioManager.RINGER_MODE_NORMAL; else -> AudioManager.RINGER_MODE_SILENT }; null
    }
    def("dnd", "Ne pas déranger", Cat.DEVICE, "do_not_disturb_on", "Ne pas déranger : {mode}", opt("mode", "Mode", "priority" to "prioritaires uniquement", "alarms" to "alarmes uniquement", "none" to "silence total", "off" to "désactiver"), needs = listOf(Access.DND), kw = "concentration focus") {
        // Android 15 et plus : une app ne peut couper que son propre mode ; Shizuku agit sur le réglage global.
        if (Shell.ready()) Shell.must("cmd notification set_dnd ${o("mode")}")
        else {
            val nm = c.getSystemService(NotificationManager::class.java)
            if (!nm.isNotificationPolicyAccessGranted) throw IllegalStateException("Autorisez l'accès à Ne pas déranger")
            nm.setInterruptionFilter(when (o("mode")) { "off" -> NotificationManager.INTERRUPTION_FILTER_ALL; "alarms" -> NotificationManager.INTERRUPTION_FILTER_ALARMS; "none" -> NotificationManager.INTERRUPTION_FILTER_NONE; else -> NotificationManager.INTERRUPTION_FILTER_PRIORITY })
        }
        null
    }
    def("brightness", "Régler la luminosité", Cat.DEVICE, "brightness_6", "Régler la luminosité à {level} %", num("level", "Niveau", "50"), bool("auto", "Passer en luminosité automatique"), needs = listOf(Access.WRITE), kw = "écran") {
        val r = c.contentResolver
        Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS_MODE, if (b("auto")) 1 else 0)
        if (!b("auto")) Settings.System.putInt(r, Settings.System.SCREEN_BRIGHTNESS, Sys.brightness(n("level"))); null
    }
    def("rotation", "Rotation automatique", Cat.DEVICE, "screen_rotation", "{state} la rotation automatique", state, needs = listOf(Access.WRITE), kw = "orientation verrouillage") {
        val k = Settings.System.ACCELEROMETER_ROTATION; Settings.System.putInt(c.contentResolver, k, if (want { Settings.System.getInt(c.contentResolver, k, 0) == 1 }) 1 else 0); null
    }
    def("timeout", "Mise en veille de l'écran", Cat.DEVICE, "bedtime", "Éteindre l'écran après {sec} secondes", num("sec", "Durée", "60"), needs = listOf(Access.WRITE), kw = "délai") { Settings.System.putInt(c.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, (n("sec") * 1000).toInt().coerceAtLeast(5000)); null }
    def("torch", "Lampe torche", Cat.DEVICE, "flashlight_on", "{state} la lampe torche", state, kw = "flash") { Sys.torch(c, want { Sys.torchOn }); null }
    def("vibrate", "Vibrer", Cat.DEVICE, "vibration", "Vibrer pendant {ms} ms", num("ms", "Durée", "300")) { c.getSystemService(android.os.VibratorManager::class.java).defaultVibrator.vibrate(android.os.VibrationEffect.createOneShot(n("ms").toLong().coerceIn(1, 10000), 255)); null }
    def("dark", "Apparence", Cat.DEVICE, "dark_mode", "Passer en apparence {mode}", opt("mode", "Apparence", "yes" to "sombre", "no" to "claire", "auto" to "automatique", "toggle" to "inverse"), needs = SHZ, kw = "mode sombre nuit") {
        val m = o("mode").let { if (it == "toggle") (if (Shell.must("cmd uimode night").contains("yes")) "no" else "yes") else it }; Shell.must("cmd uimode night $m"); null
    }
    def("saver", "Économiseur de batterie", Cat.DEVICE, "battery_full", "{state} l'économiseur de batterie", state, needs = SHZ, kw = "mode économie énergie") { Shell.must("cmd power set-mode ${if (want { c.getSystemService(PowerManager::class.java).isPowerSaveMode }) 1 else 0}"); null }
    val secure = listOf(Access.SHIZUKU)
    def("nightlight", "Éclairage nocturne", Cat.DEVICE, "bedtime", "{state} l'éclairage nocturne", state, needs = secure, kw = "night shift") { toggleSetting(this, "secure", "night_display_activated") }
    def("aod", "Écran toujours actif", Cat.DEVICE, "smartphone", "{state} l'écran toujours actif", state, needs = secure, kw = "always on") { toggleSetting(this, "secure", "doze_always_on") }
    def("a11yset", "Réglage d'accessibilité", Cat.DEVICE, "visibility", "{state} {what}", state, opt("what", "Réglage", "secure/accessibility_display_inversion_enabled" to "l'inversion des couleurs", "secure/high_text_contrast_enabled" to "le texte à contraste élevé", "secure/accessibility_captioning_enabled" to "les sous-titres", "system/master_mono" to "l'audio mono", "secure/accessibility_display_daltonizer_enabled" to "la correction des couleurs"), needs = secure, kw = "sous-titres contraste mono inversion") {
        val (t, k) = o("what").split('/'); toggleSetting(this, t, k)
    }
    def("fontsize", "Taille du texte", Cat.DEVICE, "text_fields", "Régler la taille du texte à {p} %", num("p", "Taille", "100"), needs = listOf(Access.WRITE)) { Settings.System.putFloat(c.contentResolver, Settings.System.FONT_SCALE, (n("p") / 100).toFloat().coerceIn(.5f, 2f)); null }
    def("setting", "Réglage Android avancé", Cat.DEVICE, "tune", "Mettre {key} à {value} dans {table}", opt("table", "Table", "secure" to "secure", "global" to "global", "system" to "system"), txt("key", "Clé"), txt("value", "Valeur"), needs = secure, kw = "settings put") { Shell.setting(c, o("table"), need("key", "La clé"), s("value")); null }
    def("lock", "Verrouiller l'écran", Cat.DEVICE, "lock", "Verrouiller l'écran", needs = listOf(Access.A11Y)) { A11y.need().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN); null }
    def("global", "Action système", Cat.DEVICE, "touch_app", "Ouvrir {what}", opt("what", "Quoi", "2" to "l'écran d'accueil", "1" to "l'écran précédent", "3" to "les apps récentes", "4" to "les notifications", "5" to "les réglages rapides", "6" to "le menu Marche/Arrêt", "7" to "l'écran partagé"), needs = listOf(Access.A11Y), kw = "retour accueil") { A11y.need().performGlobalAction(o("what").toInt()); Thread.sleep(400); null }
    def("tap", "Toucher un élément à l'écran", Cat.DEVICE, "touch_app", "Toucher {text}", txt("text", "Texte affiché"), num("wait", "Attendre au plus (secondes)", "5"), needs = listOf(Access.A11Y), kw = "appuyer bouton clic") {
        val t = need("text", "Le texte"); val end = System.currentTimeMillis() + (nOr("wait", 5.0) * 1000).toLong()
        while (!A11y.need().tap(t)) { if (System.currentTimeMillis() > end) throw IllegalStateException("« $t » n'est pas à l'écran"); run.checkCancelled(); Thread.sleep(250) }; null
    }
    def("screentext", "Obtenir ce qui est à l'écran", Cat.DEVICE, "screenshot_monitor", "Obtenir le texte à l'écran", needs = listOf(Access.A11Y), kw = "lire contenu") { A11y.need().screenText() }
    def("screenshot", "Prendre une capture d'écran", Cat.DEVICE, "screenshot_monitor", "Prendre une capture d'écran", needs = listOf(Access.A11Y)) { A11y.need().shot(c) }
    def("battery", "Obtenir l'état de la batterie", Cat.DEVICE, "battery_full", "Obtenir {what}", opt("what", "Quoi", "level" to "le niveau de batterie", "charging" to "si le téléphone est en charge", "temp" to "la température de la batterie")) {
        val i = c.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))!!
        when (o("what")) { "charging" -> i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0; "temp" -> i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0; else -> 100.0 * i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100) }
    }
    def("devinfo", "Obtenir les détails de l'appareil", Cat.DEVICE, "info", "Obtenir {what}", opt("what", "Quoi", "model" to "le modèle", "android" to "la version d'Android", "width" to "la largeur de l'écran", "height" to "la hauteur de l'écran", "dark" to "si l'apparence est sombre", "ringer" to "le mode de sonnerie", "locked" to "si l'écran est verrouillé", "app" to "l'app à l'écran")) {
        when (o("what")) {
            "android" -> Build.VERSION.RELEASE; "width" -> c.resources.displayMetrics.widthPixels.toDouble(); "height" -> c.resources.displayMetrics.heightPixels.toDouble()
            "dark" -> c.resources.configuration.isNightModeActive; "ringer" -> listOf("silencieux", "vibreur", "sonnerie")[c.getSystemService(AudioManager::class.java).ringerMode]
            "locked" -> c.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked; "app" -> A11y.need().current?.let { Sys.appName(c, it) }
            else -> "${Build.MANUFACTURER} ${Build.MODEL}"
        }
    }
    def("power", "Redémarrer ou éteindre", Cat.DEVICE, "power_settings_new", "{what} le téléphone", opt("what", "Quoi", "reboot" to "Redémarrer", "shutdown" to "Éteindre"), needs = SHZ) { Shell.must(if (o("what") == "shutdown") "svc power shutdown" else "svc power reboot"); null }
    def("wallpaper", "Définir le fond d'écran", Cat.DEVICE, "image", "Mettre {img} sur {where}", txt("img", "Image"), opt("where", "Où", "3" to "les deux écrans", "1" to "l'écran d'accueil", "2" to "l'écran verrouillé")) { WallpaperManager.getInstance(c).setBitmap(Images.load(c, v("img")), null, true, o("where").toInt()); null }

    // Réseau
    def("hotspot", "Partage de connexion", Cat.NET, "wifi_tethering", "{state} le partage de connexion Wi-Fi", opt("state", "État", "on" to "activer", "off" to "désactiver"), needs = SHZ, kw = "hotspot point d'accès modem réunion") { Shell.hotspot(o("state") != "off"); null }
    def("datasim", "SIM de données mobiles", Cat.NET, "sim_card", "Utiliser {sim} pour les données mobiles", par("sim", "SIM", PT.SIM), needs = listOf(Access.SHIZUKU, Access.PHONE), kw = "données pro perso esim double ligne") {
        val id = id("sim").toIntOrNull() ?: throw IllegalArgumentException("Choisissez une SIM")
        if (Sys.sims(c).none { it.first == id }) throw IllegalStateException("La SIM « ${Packed.label(o("sim"))} » n'est pas active")
        Shell.dataSim(id); null
    }
    @android.annotation.SuppressLint("MissingPermission") // accès Shizuku, erreurs affichées
    def("data", "Données mobiles", Cat.NET, "cell_tower", "{state} les données mobiles", state, needs = SHZ) { Shell.must("svc data ${if (want { c.getSystemService(android.telephony.TelephonyManager::class.java).isDataEnabled }) "enable" else "disable"}"); null }
    def("wifi", "Wi-Fi", Cat.NET, "wifi", "{state} le Wi-Fi", state, needs = SHZ) { Shell.must("svc wifi ${if (want { c.getSystemService(android.net.wifi.WifiManager::class.java).isWifiEnabled }) "enable" else "disable"}"); null }
    def("bluetooth", "Bluetooth", Cat.NET, "bluetooth", "{state} le Bluetooth", state, needs = SHZ) {
        val e = want { c.getSystemService(android.bluetooth.BluetoothManager::class.java).adapter?.isEnabled == true }; val w = if (e) "enable" else "disable"
        if (Shell.exec("cmd bluetooth_manager $w").code != 0) Shell.must("svc bluetooth $w"); null
    }
    def("airplane", "Mode avion", Cat.NET, "flight", "{state} le mode avion", state, needs = SHZ) { Shell.must("cmd connectivity airplane-mode ${if (want { Sys.airplane(c) }) "enable" else "disable"}"); null }
    def("nfc", "NFC", Cat.NET, "nfc", "{state} le NFC", state, needs = SHZ) { Shell.must("svc nfc ${if (want { android.nfc.NfcAdapter.getDefaultAdapter(c)?.isEnabled == true }) "enable" else "disable"}"); null }
    def("gps", "Localisation", Cat.NET, "location_on", "{state} la localisation", state, needs = SHZ, kw = "gps") { Shell.must("cmd location set-location-enabled ${want { c.getSystemService(android.location.LocationManager::class.java).isLocationEnabled }}"); null }
    def("wireguard", "Tunnel VPN WireGuard", Cat.NET, "key_vertical", "{state} le tunnel {name}", opt("state", "État", "UP" to "activer", "DOWN" to "désactiver"), txt("name", "Nom du tunnel"), needs = listOf(Access.WIREGUARD), kw = "vpn") {
        c.sendBroadcast(Intent("com.wireguard.android.action.SET_TUNNEL_${o("state")}").setPackage("com.wireguard.android").putExtra("tunnel", need("name", "Le nom du tunnel"))); null
    }
    def("netinfo", "Obtenir les détails du réseau", Cat.NET, "info", "Obtenir {what}", opt("what", "Quoi", "type" to "le type de connexion", "ssid" to "le nom du réseau Wi-Fi", "ip" to "l'adresse IP locale", "pubip" to "l'adresse IP publique", "vpn" to "si un VPN est actif", "online" to "si Internet est accessible"), needs = emptyList(), kw = "wifi adresse") { Sys.net(c, o("what")) }
    def("settings", "Ouvrir un écran des Paramètres", Cat.NET, "settings", "Ouvrir les paramètres {what}", opt("what", "Écran", Settings.Panel.ACTION_INTERNET_CONNECTIVITY to "Internet (panneau)", "android.settings.TETHER_SETTINGS" to "Partage de connexion", "android.settings.MANAGE_ALL_SIM_PROFILES_SETTINGS" to "Cartes SIM", Settings.ACTION_WIFI_SETTINGS to "Wi-Fi", Settings.ACTION_BLUETOOTH_SETTINGS to "Bluetooth", Settings.ACTION_AIRPLANE_MODE_SETTINGS to "Mode avion", Settings.ACTION_VPN_SETTINGS to "VPN", Settings.ACTION_SOUND_SETTINGS to "Son", Settings.ACTION_DISPLAY_SETTINGS to "Écran", Settings.ACTION_BATTERY_SAVER_SETTINGS to "Batterie", Settings.ACTION_SETTINGS to "Accueil des Paramètres"), kw = "réglages") { Sys.start(c, Intent(o("what"))); null }

    // Apps
    def("open", "Ouvrir une app", Cat.APPS, "apps", "Ouvrir {app}", par("app", "App", PT.APP), needs = listOf(Access.OVERLAY), kw = "lancer application") { Sys.start(c, c.packageManager.getLaunchIntentForPackage(id("app")) ?: throw IllegalStateException("${Packed.label(o("app")).ifBlank { "L'app" }} n'est pas installée ou pas choisie")); null }
    def("kill", "Quitter une app", Cat.APPS, "close", "Quitter {app}", par("app", "App", PT.APP), needs = SHZ, kw = "fermer forcer arrêt") { val p = id("app"); if (!p.matches(Regex("[\\w.]+"))) throw IllegalArgumentException("Choisissez une app"); Shell.must("am force-stop $p"); null }
    def("intent", "Envoyer un intent", Cat.APPS, "terminal", "Envoyer {action} comme {kind}", opt("kind", "Type", "activity" to "écran", "broadcast" to "diffusion"), txt("action", "Action", "android.intent.action.VIEW"), txt("data", "Données (URI)"), txt("pkg", "Paquet"), txt("cls", "Classe"), txt("mime", "Type MIME"), par("extras", "Extras", PT.DICT), kw = "avancé tasker") {
        val i = Intent(s("action").ifBlank { null }); val d = s("data").ifBlank { null }?.let { Uri.parse(it) }; val m = s("mime").ifBlank { null }
        if (d != null && m != null) i.setDataAndType(d, m) else if (d != null) i.data = d else if (m != null) i.type = m
        if (s("pkg").isNotBlank()) { i.setPackage(s("pkg")); if (s("cls").isNotBlank()) i.component = ComponentName(s("pkg"), s("cls")) }
        dict("extras").forEach { (k, x) -> when (x) { is Boolean -> i.putExtra(k, x); is Double -> if (x == Math.rint(x)) i.putExtra(k, x.toInt()) else i.putExtra(k, x); else -> i.putExtra(k, Values.text(x)) } }
        if (o("kind") == "broadcast") c.sendBroadcast(i) else Sys.start(c, i); null
    }
    def("shell", "Commande shell", Cat.APPS, "terminal", "Exécuter {cmd}", txt("cmd", "Commande"), needs = SHZ, kw = "adb script terminal") { Shell.must(need("cmd", "La commande")) }

    // Médias
    def("media", "Contrôler la lecture", Cat.MEDIA, "play_arrow", "{op}", opt("op", "Commande", "85" to "Lecture ou pause", "126" to "Lecture", "127" to "Pause", "87" to "Titre suivant", "88" to "Titre précédent", "90" to "Avance rapide", "89" to "Retour rapide", "86" to "Arrêter"), kw = "musique pause suivant") {
        val am = c.getSystemService(AudioManager::class.java); val k = o("op").toInt(); am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k)); am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k)); null
    }
    def("nowplaying", "Obtenir le morceau en cours", Cat.MEDIA, "music_note", "Obtenir le morceau en cours", needs = listOf(Access.NOTIF), kw = "musique titre artiste") { Sys.nowPlaying(c) }
    def("speak", "Énoncer le texte", Cat.MEDIA, "record_voice_over", "Énoncer {text}", txt("text", "Texte"), num("rate", "Vitesse (1 = normale)", "1"), bool("wait", "Attendre la fin", true), kw = "voix parler lire synthèse") { Sys.speak(c, s("text"), nOr("rate", 1.0).toFloat(), b("wait"), run); null }
    def("sound", "Jouer un son", Cat.MEDIA, "music_note", "Jouer {what}", opt("what", "Son", "2" to "le son de notification", "1" to "la sonnerie", "4" to "le son d'alarme", "file" to "un fichier"), txt("file", "Fichier", showIf = "what" to setOf("file")), num("max", "Durée maximale (secondes)", "10")) { Sys.sound(c, if (o("what") == "file") Uri.parse(Files.of(v("file")).uri) else android.media.RingtoneManager.getDefaultUri(o("what").toInt()), nOr("max", 10.0), run); null }
    def("record", "Enregistrer un son", Cat.MEDIA, "record_voice_over", "Enregistrer pendant {sec} secondes", num("sec", "Durée", "10"), needs = listOf(Access.MIC), kw = "audio micro dictaphone") { Sys.record(c, n("sec"), run) }

    // Horloge
    def("alarm", "Créer une alarme", Cat.PLACE, "alarm", "Créer une alarme à {time}, {label}", txt("time", "Heure", "07:00"), txt("label", "Nom"), kw = "réveil horloge") {
        val d = Values.date(v("time")) ?: throw IllegalArgumentException("Heure non reconnue : « ${s("time")} »")
        Sys.start(c, Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, d.hour).putExtra(AlarmClock.EXTRA_MINUTES, d.minute).putExtra(AlarmClock.EXTRA_MESSAGE, s("label")).putExtra(AlarmClock.EXTRA_SKIP_UI, true)); null
    }
    def("timer", "Lancer un minuteur", Cat.PLACE, "timer", "Lancer un minuteur de {n} {unit}", num("n", "Durée", "5"), opt("unit", "Unité", "60" to "minutes", "1" to "secondes", "3600" to "heures"), txt("label", "Nom"), kw = "horloge compte à rebours") {
        Sys.start(c, Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, (n("n") * o("unit").toInt()).toInt()).putExtra(AlarmClock.EXTRA_MESSAGE, s("label")).putExtra(AlarmClock.EXTRA_SKIP_UI, true)); null
    }
    def("nextalarm", "Obtenir la prochaine alarme", Cat.PLACE, "alarm", "Obtenir la prochaine alarme", kw = "réveil") { c.getSystemService(android.app.AlarmManager::class.java).nextAlarmClock?.let { java.time.Instant.ofEpochMilli(it.triggerTime).atZone(java.time.ZoneId.systemDefault()) } }
}

private fun toggleSetting(a: Args, table: String, key: String): Any? {
    val r = a.c.contentResolver
    val on = when (a.o("state")) { "off" -> false; "toggle" -> (if (table == "system") Settings.System.getInt(r, key, 0) else Settings.Secure.getInt(r, key, 0)) != 1; else -> true }
    Shell.setting(a.c, table, key, if (on) "1" else "0"); return null
}
