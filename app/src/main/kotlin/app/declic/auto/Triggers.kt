package app.declic.auto

import app.declic.actions.Cat
import app.declic.actions.Def
import app.declic.actions.PT
import app.declic.actions.Param
import app.declic.core.Packed
import app.declic.core.Trigger
import app.declic.sys.Access
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

object Triggers {
    val all = LinkedHashMap<String, Def>()
    private fun t(id: String, title: String, icon: String, phrase: String, vararg p: Param, needs: List<Access> = emptyList()) { all[id] = Def(id, title, Cat.TRIGGER, icon, phrase, p.toList(), needs) }
    private fun c(k: String, l: String, vararg o: Pair<String, String>) = Param(k, l, PT.CHOICE, o[0].first, o.toList())
    private fun x(k: String, l: String, hint: String = "", showIf: Pair<String, Set<String>>? = null) = Param(k, l, PT.TEXT, "", hint = hint, showIf = showIf)
    private val link = c("ev", "Événement", "on" to "se connecte", "off" to "se déconnecte")
    private val onOff = c("ev", "Événement", "on" to "s'active", "off" to "se désactive")

    init {
        t("time", "Heure de la journée", "schedule", "À {at}, {days}", Param("at", "Heure", PT.TIME, "08:00"), Param("days", "Jours", PT.DAYS, "1234567"))
        t("sun", "Lever ou coucher du soleil", "wb_sunny", "{off} {ev} du soleil, {days}", c("off", "Décalage", "0" to "Au", "-60" to "1 h avant le", "-30" to "30 min avant le", "-15" to "15 min avant le", "15" to "15 min après le", "30" to "30 min après le", "60" to "1 h après le"), c("ev", "Moment", "rise" to "lever", "set" to "coucher"), Param("days", "Jours", PT.DAYS, "1234567"), needs = listOf(Access.LOCATION))
        t("alarm", "Alarme", "alarm", "Quand la prochaine alarme sonne")
        t("place", "Arrivée ou départ", "location_on", "Quand {ev} {place}", c("ev", "Événement", "in" to "j'arrive à", "out" to "je quitte"), Param("place", "Lieu", PT.PLACE), x("from", "Pas avant", "08:00"), x("to", "Pas après", "20:00"), needs = listOf(Access.LOCATION, Access.LOCATION_BG))
        t("car", "Android Auto", "directions_car", "Quand Android Auto {ev}", link)
        t("bt", "Bluetooth", "bluetooth", "Quand {dev} {ev}", Param("dev", "Appareil", PT.BT), link, needs = listOf(Access.BLUETOOTH))
        t("app", "App", "apps", "Quand {app} {ev}", Param("app", "App", PT.APP), c("ev", "Événement", "on" to "s'ouvre", "off" to "se ferme"), needs = listOf(Access.USAGE, Access.OVERLAY))
        t("wifi", "Wi-Fi", "wifi", "Quand le Wi-Fi {ssid} {ev}", x("ssid", "Réseau (vide = tous)"), link, needs = listOf(Access.LOCATION, Access.LOCATION_BG))
        t("notif", "Notification", "notifications", "Quand {app} envoie une notification contenant {text}", Param("app", "App", PT.APP), x("text", "Texte (vide = toutes)"), needs = listOf(Access.NOTIF))
        t("sms", "SMS", "sms", "Quand je reçois un SMS de {from} contenant {text}", x("from", "Numéro (vide = tous)"), x("text", "Texte (vide = tous)"), needs = listOf(Access.SMS_RECV))
        t("battery", "Niveau de batterie", "battery_full", "Quand la batterie {op} {n} %", c("op", "Condition", "below" to "descend sous", "above" to "dépasse", "eq" to "atteint"), Param("n", "Niveau", PT.NUMBER, "20"))
        t("charger", "Chargeur", "battery_charging_full", "Quand le chargeur {ev}", c("ev", "Événement", "on" to "est branché", "off" to "est débranché"))
        t("saver", "Économiseur de batterie", "battery_full", "Quand l'économiseur de batterie {ev}", onOff)
        t("airplane", "Mode avion", "flight", "Quand le mode avion {ev}", onOff)
        t("dnd", "Ne pas déranger", "do_not_disturb_on", "Quand Ne pas déranger {ev}", onOff, needs = listOf(Access.DND))
        t("nfc", "Étiquette NFC", "nfc", "Quand je touche l'étiquette {tag}", Param("tag", "Étiquette", PT.NFC))
        t("screen", "Écran", "smartphone", "Quand l'écran {ev}", c("ev", "Événement", "unlock" to "est déverrouillé", "on" to "s'allume", "off" to "s'éteint"))
        t("headset", "Casque filaire", "headphones", "Quand le casque {ev}", link)
        t("keyboard", "Clavier", "keyboard", "Quand un clavier {ev}", link)
        t("shot", "Capture d'écran", "screenshot_monitor", "Quand une capture d'écran est enregistrée", needs = listOf(Access.IMAGES))
        t("boot", "Démarrage du téléphone", "restart_alt", "Quand le téléphone a démarré")
    }

    fun parseTime(s: String?): LocalTime? = try { s?.trim()?.takeIf { it.isNotEmpty() }?.replace('h', ':')?.split(':')?.let { LocalTime.of(it[0].toInt(), it.getOrNull(1)?.toIntOrNull() ?: 0) } } catch (_: Exception) { null }

    fun inWindow(now: LocalTime, from: LocalTime?, to: LocalTime?): Boolean {
        if (from == null && to == null) return true
        val a = from ?: LocalTime.MIN; val b = to ?: LocalTime.MAX
        return if (a <= b) now in a..b else now >= a || now <= b
    }

    private fun dayOk(days: String?, d: DayOfWeek) = (days ?: "1234567").contains(d.value.toString())

    /** Prochain déclenchement strictement après `after` pour une heure fixe ou solaire. */
    fun next(t: Trigger, after: ZonedDateTime, pos: Pair<Double, Double>?): ZonedDateTime? {
        for (k in -1..8) {
            val day = after.toLocalDate().plusDays(k.toLong()); if (!dayOk(t.p["days"], day.dayOfWeek)) continue
            val at = when (t.type) {
                "time" -> day.atTime(parseTime(t.p["at"]) ?: return null).atZone(after.zone)
                "sun" -> pos?.let { app.declic.actions.Sun.at(day, it.first, it.second, t.p["ev"] != "set", after.zone as ZoneId) }?.plusMinutes(t.p["off"]?.toLongOrNull() ?: 0)
                else -> null
            }
            if (at != null && at.isAfter(after)) return at
        }
        return null
    }

    /** Lieu : « latitude,longitude,rayon|nom ». */
    class Place(val lat: Double, val lon: Double, val radius: Float)
    fun place(s: String?): Place? = Packed.id(s).split(',').mapNotNull { it.toDoubleOrNull() }.takeIf { it.size == 3 }?.let { Place(it[0], it[1], it[2].toFloat()) }

    fun batteryHit(op: String?, n: Int, before: Int, now: Int) = before >= 0 && before != now && when (op) { "above" -> before <= n && now > n; "eq" -> now == n; else -> before >= n && now < n }
}
