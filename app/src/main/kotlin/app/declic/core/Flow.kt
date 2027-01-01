package app.declic.core

/** Structure des blocs (si, répéter, menu) dans une liste plate d'actions, comme dans l'éditeur de Raccourcis. */
object Flow {
    val OPEN = mapOf("if" to "endif", "repeat" to "endrepeat", "each" to "endeach", "menu" to "endmenu")
    val MID = mapOf("elif" to "if", "else" to "if", "case" to "menu")
    val CLOSE = OPEN.entries.associate { it.value to it.key }
    fun isStructural(t: String) = t in MID || t in CLOSE

    fun create(type: String): List<Action> {
        val g = newId()
        fun a(t: String, vararg p: Pair<String, String>) = Action(t, linkedMapOf(*p), newId(), g)
        return when (type) {
            "if" -> listOf(a("if"), a("else"), a("endif"))
            "repeat", "each" -> listOf(a(type), a(OPEN.getValue(type)))
            "menu" -> listOf(a("menu"), a("case", "title" to "Option 1"), a("case", "title" to "Option 2"), a("endmenu"))
            else -> listOf(Action(type))
        }
    }

    fun depths(l: List<Action>): List<Int> {
        var d = 0
        return l.map { a ->
            when (a.type) {
                in OPEN -> d++
                in MID -> maxOf(0, d - 1)
                in CLOSE -> { d = maxOf(0, d - 1); d }
                else -> d
            }
        }
    }

    fun valid(l: List<Action>): Boolean {
        val st = ArrayList<Action>(); val elseSeen = HashSet<String?>()
        for ((i, a) in l.withIndex()) when (a.type) {
            in OPEN -> st.add(a)
            in MID -> {
                val o = st.lastOrNull() ?: return false
                if (o.type != MID[a.type] || o.group != a.group) return false
                if (a.type != "case" && a.group in elseSeen) return false
                if (a.type == "else") elseSeen.add(a.group)
            }
            in CLOSE -> { val o = st.removeLastOrNull() ?: return false; if (o.type != CLOSE[a.type] || o.group != a.group) return false }
            else -> if (i > 0 && l[i - 1].type == "menu") return false
        }
        return st.isEmpty()
    }

    /** Ôte une action ; pour un bloc, ôte ses bornes et garde son contenu. */
    fun remove(l: MutableList<Action>, a: Action) {
        when (a.type) {
            in OPEN, in CLOSE -> l.removeAll { it.group == a.group && a.group != null && (it.type in OPEN || isStructural(it.type)) }
            "case" -> {
                val i = l.indexOf(a); var j = i + 1; var d = 0
                while (j < l.size && !(d == 0 && (l[j].type == "case" || l[j].type == "endmenu"))) { if (l[j].type in OPEN) d++; if (l[j].type in CLOSE) d--; j++ }
                l.subList(i, j).clear()
            }
            else -> l.remove(a)
        }
    }

    /** Duplique une action ou un bloc entier avec son contenu. */
    fun duplicate(l: MutableList<Action>, a: Action) {
        val i = l.indexOf(a)
        if (a.type !in OPEN) { if (!isStructural(a.type)) l.add(i + 1, a.copy()); return }
        val end = l.indexOfLast { it.group == a.group }
        val ids = HashMap<String, String>()
        val copy = l.subList(i, end + 1).map { x -> val c = x.copy(); c.group = x.group?.let { g -> ids.getOrPut(g) { newId() } }; ids[x.id] = c.id; c }
        copy.forEach { c -> c.p.keys.toList().forEach { k -> c.p[k] = Regex("out:(\\w+)").replace(c.p.getValue(k)) { m -> "out:" + (ids[m.groupValues[1]] ?: m.groupValues[1]) } } }
        l.addAll(end + 1, copy)
    }
}

sealed class Node {
    class Act(val a: Action) : Node()
    class If(val head: Action, val branches: List<Pair<Action?, List<Node>>>) : Node()
    class Loop(val a: Action, val body: List<Node>) : Node()
    class Menu(val a: Action, val cases: List<Pair<Action, List<Node>>>) : Node()
}

class Parser(private val l: List<Action>) {
    private var i = 0
    fun parse(): List<Node> { val out = ArrayList<Node>(); while (i < l.size) { out.addAll(block()); i++ }; return out }

    private fun block(): List<Node> {
        val out = ArrayList<Node>()
        while (i < l.size) {
            val a = l[i]
            if (Flow.isStructural(a.type)) return out
            i++
            when (a.type) {
                "if" -> {
                    val br = ArrayList<Pair<Action?, List<Node>>>(); br.add(a to block())
                    while (i < l.size && l[i].type in setOf("elif", "else")) { val m = l[i++]; br.add((if (m.type == "elif") m else null) to block()) }
                    i++; out.add(Node.If(a, br))
                }
                "repeat", "each" -> { val b = block(); i++; out.add(Node.Loop(a, b)) }
                "menu" -> {
                    val cs = ArrayList<Pair<Action, List<Node>>>(); block()
                    while (i < l.size && l[i].type == "case") { val m = l[i++]; cs.add(m to block()) }
                    i++; out.add(Node.Menu(a, cs))
                }
                else -> out.add(Node.Act(a))
            }
        }
        return out
    }
}
