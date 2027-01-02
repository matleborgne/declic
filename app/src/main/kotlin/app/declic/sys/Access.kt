package app.declic.sys

import android.Manifest
import android.app.Activity
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import app.declic.auto.A11y
import app.declic.auto.NotifListener

/** Autorisations et accès spéciaux, avec la raison affichée à l'utilisateur. */
enum class Access(val label: String, val why: String, val perms: List<String> = emptyList()) {
    NOTIFY("Notifications", "Afficher les messages et les questions des raccourcis", if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()),
    OVERLAY("Affichage par-dessus les autres apps", "Ouvrir une app ou poser une question depuis une automatisation"),
    DND("Ne pas déranger", "Mode silencieux et Ne pas déranger"),
    WRITE("Modifier les paramètres système", "Luminosité et rotation de l'écran"),
    USAGE("Accès à l'utilisation des apps", "Savoir quelle app s'ouvre, sans rien voir de son contenu"),
    A11Y("Service d'accessibilité", "Facultatif et puissant : toucher, lire ou verrouiller l'écran à votre place"),
    NOTIF("Accès aux notifications", "Déclencher sur une notification, lire la musique en cours"),
    LOCATION("Position", "Position actuelle, météo, lever du soleil", listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)),
    LOCATION_BG("Position en arrière-plan", "Arrivée, départ et nom du réseau Wi-Fi", listOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION)),
    BLUETOOTH("Appareils à proximité", "Connexion à la voiture, au casque…", listOf(Manifest.permission.BLUETOOTH_CONNECT)),
    PHONE("Téléphone", "Lister les cartes SIM", listOf(Manifest.permission.READ_PHONE_STATE)),
    CALL("Appels", "Appeler un numéro", listOf(Manifest.permission.CALL_PHONE)),
    SMS_SEND("Envoi de SMS", "Envoyer un SMS", listOf(Manifest.permission.SEND_SMS)),
    SMS_RECV("Réception de SMS", "Déclencher à la réception d'un SMS", listOf(Manifest.permission.RECEIVE_SMS)),
    CONTACTS("Contacts", "Rechercher un contact", listOf(Manifest.permission.READ_CONTACTS)),
    CALENDAR("Agenda", "Lire et ajouter des événements", listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)),
    IMAGES("Photos", "Dernières photos, captures d'écran", listOf(if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE)),
    MIC("Micro", "Enregistrer un son", listOf(Manifest.permission.RECORD_AUDIO)),
    WIREGUARD("Contrôle de WireGuard", "Activer ou désactiver un tunnel VPN", listOf("com.wireguard.android.permission.CONTROL_TUNNELS")),
    BATTERY("Batterie sans restriction", "Garder les automatisations actives en permanence");

    fun granted(c: Context): Boolean = when (this) {
        OVERLAY -> Settings.canDrawOverlays(c)
        DND -> c.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
        WRITE -> Settings.System.canWrite(c)
        A11Y -> enabledIn(c, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, A11y::class.java)
        NOTIF -> c.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(ComponentName(c, NotifListener::class.java))
        USAGE -> usage(c) || A11Y.granted(c)
        BATTERY -> c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)
        else -> perms.all { c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    }

    /** L'accès demande un passage par les Paramètres, souvent bloqué d'abord pour une app installée hors magasin. */
    val restricted get() = this == A11Y || this == USAGE || this == NOTIF || this == OVERLAY

    fun request(a: Activity) {
        val pkg = Uri.parse("package:${a.packageName}")
        when (this) {
            OVERLAY -> open(a, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg))
            DND -> open(a, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            WRITE -> open(a, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, pkg))
            A11Y -> open(a, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            NOTIF -> open(a, Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(a, NotifListener::class.java).flattenToString()))
            USAGE -> { val i = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS); open(a, if (Intent(i).setData(pkg).resolveActivity(a.packageManager) != null) i.setData(pkg) else i) }
            BATTERY -> open(a, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg))
            LOCATION_BG -> if (!LOCATION.granted(a)) LOCATION.request(a) else ask(a)
            else -> ask(a)
        }
    }

    private fun ask(a: Activity) {
        val p = Store.prefs(a); val key = "asked_$name"
        // Après un refus définitif, Android n'affiche plus rien : on ouvre la fiche de l'app.
        if (p.getBoolean(key, false) && perms.none { a.shouldShowRequestPermissionRationale(it) }) open(a, details(a))
        else { p.edit().putBoolean(key, true).apply(); a.requestPermissions(perms.toTypedArray(), 100 + ordinal) }
    }

    companion object {
        /** L'accès lui-même, sans tenir compte du service d'accessibilité qui peut le remplacer. */
        fun usage(c: Context) = c.getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED
        fun details(c: Context) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}"))
        private fun open(a: Activity, i: Intent) { try { a.startActivity(i) } catch (_: Exception) { a.startActivity(details(a)) } }
        private fun enabledIn(c: Context, key: String, cls: Class<*>): Boolean =
            (Settings.Secure.getString(c.contentResolver, key) ?: "").split(':').any { ComponentName.unflattenFromString(it) == ComponentName(c, cls) }
    }
}
