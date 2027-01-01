package app.declic.core

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString().take(8)

class Action(val type: String, val p: LinkedHashMap<String, String> = LinkedHashMap(), val id: String = newId(), var group: String? = null) {
    fun copy(keepId: Boolean = false) = Action(type, LinkedHashMap(p), if (keepId) id else newId(), group)
    fun json(): JSONObject = JSONObject().put("type", type).put("id", id).put("p", JSONObject(p as Map<*, *>)).also { if (group != null) it.put("group", group) }

    companion object {
        fun from(j: JSONObject) = Action(j.getString("type"), params(j.optJSONObject("p")), j.optString("id").ifEmpty { newId() }, j.optString("group").ifEmpty { null })
    }
}

class Trigger(val type: String, val p: LinkedHashMap<String, String> = LinkedHashMap(), val id: String = newId(), var enabled: Boolean = true, var confirm: Boolean = false) {
    fun json(): JSONObject = JSONObject().put("type", type).put("id", id).put("p", JSONObject(p as Map<*, *>)).put("enabled", enabled).put("confirm", confirm)

    companion object {
        fun from(j: JSONObject) = Trigger(j.getString("type"), params(j.optJSONObject("p")), j.optString("id").ifEmpty { newId() }, j.optBoolean("enabled", true), j.optBoolean("confirm", false))
    }
}

class Shortcut(
    val id: String = newId(), var name: String = "Nouveau raccourci", var color: Int = 0, var icon: String = "bolt", var folder: String = "",
    val actions: MutableList<Action> = ArrayList(), val triggers: MutableList<Trigger> = ArrayList(), var inShare: Boolean = false,
) {
    fun json(): JSONObject = JSONObject().put("id", id).put("name", name).put("color", color).put("icon", icon).put("folder", folder).put("inShare", inShare)
        .put("actions", JSONArray(actions.map { it.json() })).put("triggers", JSONArray(triggers.map { it.json() }))

    /** Copie indépendante ; les identifiants internes restent cohérents car ils sont propres à chaque raccourci. */
    fun duplicate(newName: String = name): Shortcut = from(json().put("id", newId()).put("name", newName)).also { c ->
        val fresh = c.triggers.map { Trigger(it.type, it.p, newId(), false, it.confirm) }
        c.triggers.clear(); c.triggers.addAll(fresh)
    }

    companion object {
        fun from(j: JSONObject) = Shortcut(
            j.optString("id").ifEmpty { newId() }, j.optString("name", "Sans nom"), j.optInt("color"), j.optString("icon", "bolt"), j.optString("folder"),
            j.optJSONArray("actions").objects().map { Action.from(it) }.toMutableList(),
            j.optJSONArray("triggers").objects().map { Trigger.from(it) }.toMutableList(), j.optBoolean("inShare"),
        )
    }
}

private fun params(j: JSONObject?): LinkedHashMap<String, String> = LinkedHashMap<String, String>().also { m -> j?.keys()?.forEach { m[it] = j.optString(it) } }
fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

/** Listes et dictionnaires dans un paramètre : tableau JSON de modèles de texte. */
object Packed {
    fun list(s: String?): List<String> = try { JSONArray(s ?: "[]").let { a -> (0 until a.length()).map { a.getString(it) } } } catch (_: Exception) { emptyList() }
    fun list(l: List<String>): String = JSONArray(l).toString()
    fun dict(s: String?): List<Pair<String, String>> = try { JSONArray(s ?: "[]").let { a -> (0 until a.length()).map { a.getJSONArray(it).let { e -> e.getString(0) to e.getString(1) } } } } catch (_: Exception) { emptyList() }
    fun dict(l: List<Pair<String, String>>): String = JSONArray(l.map { JSONArray(listOf(it.first, it.second)) }).toString()

    /** Valeurs « identifiant|libellé » (application, appareil, SIM…). */
    fun id(s: String?) = (s ?: "").substringBefore('|')
    fun label(s: String?) = (s ?: "").let { if (it.contains('|')) it.substringAfter('|') else it }
}
