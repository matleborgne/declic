package app.declic.actions

import android.content.Context
import app.declic.core.Action
import app.declic.core.Packed
import app.declic.core.Run
import app.declic.core.Values
import app.declic.sys.Access

enum class PT { TEXT, NUMBER, CHOICE, BOOL, VAR, LIST, DICT, APP, SHORTCUT, SIM, BT, TIME, DAYS, PLACE, NFC, KEY }

class Param(val key: String, val label: String, val type: PT, val def: String = "", val options: List<Pair<String, String>> = emptyList(), val showIf: Pair<String, Set<String>>? = null, val hint: String = "") {
    fun visible(p: Map<String, String>) = showIf == null || (p[showIf.first] ?: "") in showIf.second
}

/** Décrit une action ou un déclencheur : la phrase affichée, ses paramètres et les accès nécessaires. */
open class Def(val id: String, val title: String, val cat: Cat, val icon: String, val phrase: String, val params: List<Param>, val needs: List<Access>, val keywords: String = "", /** Passe par un écran du système : un geste de la personne, ou du service d'accessibilité. */ val guided: Boolean = false) {
    fun defaults(into: MutableMap<String, String>) { for (x in params) if (x.key !in into && x.def.isNotEmpty()) into[x.key] = x.def }
}

class ActionDef(id: String, title: String, cat: Cat, icon: String, phrase: String, params: List<Param>, needs: List<Access>, keywords: String, guided: Boolean, val run: (Args.() -> Any?)?) : Def(id, title, cat, icon, phrase, params, needs, keywords, guided)

enum class Cat(val label: String, val color: Long, val icon: String) {
    FLOW("Scripts", 0xFF6B7280, "alt_route"),
    DATA("Texte et données", 0xFFD98A00, "data_object"),
    DEVICE("Appareil", 0xFF3B6FE0, "smartphone"),
    NET("Réseau", 0xFF1E88A8, "wifi"),
    APPS("Apps", 0xFF7A5AE0, "apps"),
    COMM("Communication", 0xFF2E9E5B, "chat_bubble"),
    MEDIA("Médias", 0xFFD6457A, "music_note"),
    FILES("Fichiers et images", 0xFF4A7BD0, "folder"),
    PLACE("Lieux et temps", 0xFFC4552D, "map"),
    TRIGGER("Automatisation", 0xFF0F9D8A, "bolt"),
}

class Args(val c: Context, val run: Run, val a: Action) {
    fun v(k: String): Any? = run.value(a.p[k])
    fun s(k: String): String = Values.text(v(k))
    fun need(k: String, what: String): String = s(k).ifBlank { throw IllegalArgumentException("$what est vide") }
    fun n(k: String): Double = v(k).let { Values.number(it) ?: throw IllegalArgumentException("« ${Values.text(it)} » n'est pas un nombre") }
    fun nOr(k: String, d: Double): Double = if (s(k).isBlank()) d else n(k)
    fun o(k: String): String = a.p[k] ?: ""
    fun b(k: String): Boolean = a.p[k] == "1"
    fun id(k: String): String = Packed.id(a.p[k])
    fun list(k: String): List<Any?> = Packed.list(a.p[k]).map { run.value(it) }
    fun dict(k: String): Map<String, Any?> = Packed.dict(a.p[k]).filter { it.first.isNotBlank() }.associate { Values.text(run.value(it.first)) to run.value(it.second) }
}

object Registry {
    val actions = LinkedHashMap<String, ActionDef>()
    val all: Map<String, ActionDef> get() { if (actions.isEmpty()) synchronized(this) { if (actions.isEmpty()) { logic(); device(); content() } }; return actions }
    operator fun get(id: String): ActionDef? = all[id]

    internal fun def(id: String, title: String, cat: Cat, icon: String, phrase: String, vararg p: Param, needs: List<Access> = emptyList(), guided: Boolean = false, kw: String = "", run: (Args.() -> Any?)? = null) {
        check(id !in actions) { "action en double : $id" }
        actions[id] = ActionDef(id, title, cat, icon, phrase, p.toList(), needs, kw, guided, run)
    }

    internal fun txt(k: String, l: String, d: String = "", hint: String = "", showIf: Pair<String, Set<String>>? = null) = Param(k, l, PT.TEXT, d, hint = hint, showIf = showIf)
    internal fun num(k: String, l: String, d: String = "", showIf: Pair<String, Set<String>>? = null) = Param(k, l, PT.NUMBER, d, showIf = showIf)
    internal fun opt(k: String, l: String, vararg o: Pair<String, String>, showIf: Pair<String, Set<String>>? = null) = Param(k, l, PT.CHOICE, o[0].first, o.toList(), showIf)
    internal fun bool(k: String, l: String, d: Boolean = false) = Param(k, l, PT.BOOL, if (d) "1" else "0")
    internal fun par(k: String, l: String, t: PT, showIf: Pair<String, Set<String>>? = null) = Param(k, l, t, showIf = showIf)
    internal val onOff = arrayOf("on" to "activer", "off" to "désactiver", "toggle" to "inverser")
}
