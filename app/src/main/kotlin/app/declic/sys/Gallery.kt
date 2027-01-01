package app.declic.sys

import app.declic.actions.Registry
import app.declic.auto.Triggers
import app.declic.core.Action
import app.declic.core.Flow
import app.declic.core.Packed
import app.declic.core.Shortcut
import app.declic.core.Trigger

/** Raccourcis prêts à l'emploi. Ceux qui dépendent d'un choix (SIM, voiture, app) arrivent avec l'automatisation désactivée. */
object Gallery {
    class Item(val about: String, val make: () -> Shortcut)

    private class B(val s: Shortcut) {
        fun a(type: String, vararg p: Pair<String, String>): String { val x = Action(type, linkedMapOf(*p)); Registry[type]?.defaults(x.p); s.actions.add(x); return "{{out:${x.id}}}" }
        fun block(type: String, vararg p: Pair<String, String>, alt: (B.() -> Unit)? = null, body: B.(String) -> Unit): String {
            val l = Flow.create(type); l[0].p.putAll(p); Registry[type]?.defaults(l[0].p); s.actions.add(l[0]); body("{{out:${l[0].id}}}"); if (type == "if") { s.actions.add(l[1]); alt?.invoke(this) }; s.actions.add(l.last()); return "{{out:${l[0].id}}}"
        }
        fun on(type: String, vararg p: Pair<String, String>) { s.triggers.add(Trigger(type, linkedMapOf(*p), enabled = false).also { Triggers.all[type]?.defaults(it.p) }) }
    }
    private fun item(name: String, icon: String, color: Int, about: String, share: Boolean = false, f: B.() -> Unit) = Item(about) { B(Shortcut(name = name, icon = icon, color = color, inShare = share)).also(f).s }

    val items: List<Item> = listOf(
        item("Mode réunion", "groups", 1, "Silencieux, données sur la SIM pro et partage de connexion, en un geste.") { a("ringer", "mode" to "silent"); a("datasim"); a("hotspot", "state" to "on"); a("notify", "title" to "Mode réunion", "text" to "Silencieux, SIM pro et partage de connexion activés", "sound" to "0") },
        item("Fin de réunion", "volume_up", 7, "Rétablit la sonnerie et la SIM habituelle, coupe le partage.") { a("ringer", "mode" to "normal"); a("hotspot", "state" to "off"); a("datasim"); a("notify", "title" to "Fin de réunion", "text" to "Sonnerie rétablie", "sound" to "0") },
        item("En voiture", "directions_car", 0, "À la connexion Bluetooth de la voiture : volume, musique et navigation.") { on("bt"); a("volume", "stream" to "3", "level" to "70"); a("media", "op" to "126"); a("open") },
        item("Quand j'ouvre une app", "apps", 9, "Exemple : rotation automatique et luminosité à l'ouverture d'une app vidéo.") { on("app"); a("rotation", "state" to "on"); a("brightness", "level" to "80") },
        item("Partage de connexion sans Shizuku", "wifi_tethering", 8, "Touche la tuile des Réglages rapides à votre place. Adaptez le nom de la tuile si besoin.") { a("global", "what" to "5"); a("tap", "text" to "Point d'accès"); a("wait", "sec" to "1"); a("global", "what" to "2") },
        item("Bonne nuit", "bedtime", 1, "Ne pas déranger, luminosité basse et alarme du lendemain.") { on("time", "at" to "22:30"); a("dnd", "mode" to "alarms"); a("brightness", "level" to "5"); val h = a("ask", "kind" to "time", "prompt" to "Réveil à quelle heure ?", "def" to "07:00"); a("alarm", "time" to h, "label" to "Réveil") },
        item("Météo du matin", "partly_cloudy_day", 9, "Énonce la météo et vos rendez-vous du jour.") { on("time", "at" to "07:15", "days" to "12345"); val m = a("weather").dropLast(2); val c = a("calget", "span" to "today"); val n = a("count", "what" to "items", "x" to c); val t = a("text", "text" to "Bonjour. Il fait $m|temperature}} degrés, $m|ciel}}. Vous avez $n rendez-vous aujourd'hui."); a("speak", "text" to t) },
        item("Batterie faible", "battery_full", 4, "Sous 20 %, baisse la luminosité et prévient.") { on("battery", "op" to "below", "n" to "20"); a("brightness", "level" to "25"); a("notify", "title" to "Batterie faible", "text" to "Luminosité réduite à 25 %") },
        item("Arrivée au bureau", "work", 10, "En arrivant : vibreur et Wi-Fi.") { on("place", "ev" to "in"); a("ringer", "mode" to "vibrate"); a("wifi", "state" to "on") },
        item("Itinéraire maison", "home", 0, "Lance la navigation vers chez vous. Saisissez votre adresse dans l'action.") { a("route", "to" to "") },
        item("Journal rapide", "description", 6, "Ajoute une ligne datée à un fichier texte.") { val t = a("ask", "prompt" to "Que voulez-vous noter ?"); val d = a("fmtdate", "fmt" to "both"); a("append", "text" to "$d : $t", "name" to "journal.txt") },
        item("Compteur d'eau", "lightbulb", 9, "Compte les verres bus dans la journée.") { val j = a("fmtdate", "fmt" to "cu", "cu" to "yyyyMMdd"); val n = a("store_get", "key" to "eau-$j", "def" to "0"); val t = a("calc", "expr" to "$n + 1"); a("store_set", "value" to t, "key" to "eau-$j"); a("notify", "title" to "Hydratation", "text" to "$t verre(s) aujourd'hui", "sound" to "0") },
        item("Addition et pourboire", "calculate", 5, "Partage une note entre plusieurs personnes.") { val m = a("ask", "kind" to "number", "prompt" to "Montant de la note"); val p = a("ask", "kind" to "number", "prompt" to "Combien de personnes ?", "def" to "2"); val k = a("ask", "kind" to "number", "prompt" to "Pourboire (%)", "def" to "5"); val r = a("calc", "expr" to "$m * (1 + $k / 100) / $p"); val f = a("fmtnum", "n" to r, "d" to "2"); a("show", "text" to "$f € par personne") },
        item("Réduire les images", "image", 3, "Depuis la feuille de partage : réduit puis repartage.", true) { val i = a("image", "op" to "resize", "img" to "{{sys:input}}", "w" to "1280"); val j = a("image", "op" to "jpeg", "img" to i, "q" to "80"); a("share", "x" to j) },
        item("Code QR d'un texte", "qr_code", 10, "Transforme un lien ou un texte en code QR.", true) { val t = block("if", "a" to "{{sys:input}}", "op" to "hasval", alt = { a("ask", "prompt" to "Texte ou lien") }) { a("text", "text" to "{{sys:input}}") }; val q = a("qr", "text" to t); a("show", "text" to q) },
        item("Résumer un texte", "auto_awesome", 2, "Depuis la feuille de partage, avec le service d'IA de votre choix.", true) { val r = a("ai", "system" to "Résume en français, en cinq points courts.", "prompt" to "{{sys:input}}"); a("show", "text" to r) },
        item("Domotique", "lightbulb", 6, "Appelle Home Assistant. Remplacez l'adresse, le jeton et l'appareil.") { a("http", "method" to "POST", "url" to "http://homeassistant.local:8123/api/services/light/toggle", "headers" to Packed.dict(listOf("Authorization" to "Bearer VOTRE_JETON")), "body" to "json", "fields" to Packed.dict(listOf("entity_id" to "light.salon"))) },
    )
    fun starters(): List<Shortcut> = items.take(4).map { it.make() }
}
