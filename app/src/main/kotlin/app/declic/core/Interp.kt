package app.declic.core

import java.time.ZonedDateTime

class StopSignal(val out: Any?) : RuntimeException(null, null, false, false)
class CancelSignal : RuntimeException("Arrêté", null, false, false)
class ActionError(val actionId: String, message: String, cause: Throwable?) : RuntimeException(message, cause)

/** Ce que l'interpréteur attend du système ; remplacé par un faux dans les tests. */
interface Host {
    fun exec(a: Action, run: Run): Any?
    fun menu(prompt: String, options: List<String>): Int?
    fun ask(prompt: String): Any?
    fun clipboard(): Any?
}

class Run(val host: Host, val shortcut: Shortcut, val input: Any?, val depth: Int = 0, val parent: Run? = null) {
    val vars = HashMap<String, Any?>()
    val outs = HashMap<String, Any?>()
    var last: Any? = null
    @Volatile private var stop = false
    @Volatile var currentId: String? = null
    var onStep: ((String) -> Unit)? = null
    private val items = ArrayList<Pair<Any?, Int>>()

    val cancelled: Boolean get() = stop || parent?.cancelled == true
    fun cancel() { stop = true; workers.forEach { it.interrupt() } }
    private val workers = java.util.concurrent.CopyOnWriteArraySet<Thread>()

    fun execute(): Any? {
        workers.add(Thread.currentThread())
        return try { run(Parser(shortcut.actions).parse()); last } catch (s: StopSignal) { s.out } finally { workers.clear() }
    }

    fun checkCancelled() { if (cancelled) throw CancelSignal() }

    private fun run(nodes: List<Node>) { for (n in nodes) { checkCancelled(); step(n) } }

    private fun <T> guard(a: Action, f: () -> T): T {
        currentId = a.id; onStep?.invoke(a.id)
        return try { f() } catch (e: StopSignal) { throw e } catch (e: CancelSignal) { throw e } catch (e: ActionError) { throw e } catch (e: InterruptedException) {
            throw if (cancelled) CancelSignal() else ActionError(a.id, "Interrompu", e)
        } catch (e: Throwable) { if (cancelled) throw CancelSignal(); throw ActionError(a.id, e.message ?: e.javaClass.simpleName, e) }
    }

    private fun step(n: Node) {
        when (n) {
            is Node.Act -> {
                val r = guard(n.a) { builtin(n.a) }
                if (r !== KEEP) { outs[n.a.id] = r; last = r }
            }
            is Node.If -> {
                last = null
                for ((c, body) in n.branches) if (c == null || guard(c) { cond(c) }) { run(body); break }
                outs[n.head.id] = last
            }
            is Node.Loop -> {
                val src: List<Any?>? = if (n.a.type == "each") guard(n.a) { Values.list(value(n.a.p["list"])) } else null
                val count = src?.size ?: guard(n.a) { (Values.number(value(n.a.p["count"] ?: "1")) ?: throw IllegalArgumentException("Le nombre de répétitions est vide")).toInt() }
                val res = ArrayList<Any?>()
                for (k in 0 until count) {
                    checkCancelled(); last = null
                    items.add((src?.get(k)) to (k + 1))
                    try { run(n.body) } finally { items.removeAt(items.size - 1) }
                    if (last != null) res.add(last)
                }
                outs[n.a.id] = res; last = res
            }
            is Node.Menu -> {
                val k = guard(n.a) { host.menu(Values.text(value(n.a.p["prompt"])), n.cases.map { Values.text(value(it.first.p["title"])) }) } ?: throw CancelSignal()
                last = null; n.cases.getOrNull(k)?.let { run(it.second) }
                outs[n.a.id] = last
            }
        }
    }

    private fun cond(c: Action) = Values.test(value(c.p["a"]), c.p["op"] ?: "hasval", value(c.p["b"]), value(c.p["c"]))

    private fun builtin(a: Action): Any? = when (a.type) {
        "comment" -> KEEP
        "nothing" -> null
        "setvar" -> { val v = value(a.p["value"] ?: ""); vars[name(a)] = v; v }
        "appendvar" -> { val k = name(a); val l = Values.list(vars[k]) + Values.list(value(a.p["value"] ?: "")); vars[k] = l; l }
        "getvar" -> vars[name(a)]
        "stop" -> throw StopSignal(value(a.p["out"]))
        else -> host.exec(a, this)
    }

    private fun name(a: Action) = (a.p["name"] ?: "").trim().ifEmpty { throw IllegalArgumentException("Donnez un nom à la variable") }

    /** Résout un modèle : un jeton seul garde son type d'origine, sinon le tout devient du texte. */
    fun value(t: String?): Any? {
        if (t.isNullOrEmpty()) return null
        TOKEN.matchEntire(t.trim())?.let { m -> if (!m.groupValues[1].contains("}}")) return token(m.groupValues[1]) }
        if (!t.contains("{{")) return t
        return TOKEN.replace(t) { Values.text(token(it.groupValues[1])) }
    }


    private fun token(raw: String): Any? {
        val ref = raw.substringBefore('|'); val path = raw.substringAfter('|', "")
        val v: Any? = when {
            ref.startsWith("out:") -> outs[ref.substring(4)]
            ref.startsWith("var:") -> vars[ref.substring(4)]
            ref == "sys:input" -> input
            ref == "sys:item" -> items.lastOrNull()?.first
            ref == "sys:index" -> items.lastOrNull()?.second?.toDouble()
            ref == "sys:now" -> ZonedDateTime.now()
            ref == "sys:clipboard" -> host.clipboard()
            ref == "sys:ask" -> host.ask("Entrez une valeur")
            else -> null
        }
        return if (path.isEmpty()) v else Values.path(v, path)
    }

    companion object {
        val TOKEN = Regex("\\{\\{([^{}]+?)\\}\\}")
        private val KEEP = Any()
    }
}
