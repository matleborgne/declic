package app.declic

import app.declic.auto.SmsReceiver
import app.declic.auto.Triggers
import app.declic.actions.Registry
import app.declic.actions.Sun
import app.declic.actions.Units
import app.declic.core.*
import app.declic.sys.Gallery
import app.declic.ui.Icons
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class) @org.robolectric.annotation.Config(sdk = [36])
class EngineTest {
    private val log = ArrayList<String>()
    private inner class Fake(val pick: Int? = 0) : Host {
        override fun exec(a: Action, run: Run): Any? = when (a.type) { "text" -> Values.text(run.value(a.p["text"])); "calc" -> Expr.eval(Values.text(run.value(a.p["expr"]))); "log" -> { log.add(Values.text(run.value(a.p["x"]))); null }; "boom" -> throw IllegalStateException("cassé"); else -> null }
        override fun menu(prompt: String, options: List<String>) = pick; override fun ask(prompt: String) = "réponse"; override fun clipboard() = "presse"
    }
    private fun run(vararg l: Action, input: Any? = null, pick: Int? = 0): Any? = Run(Fake(pick), Shortcut(actions = l.toMutableList()), input).execute()
    private fun a(t: String, vararg p: Pair<String, String>, g: String? = null, id: String = newId()) = Action(t, linkedMapOf(*p), id, g)

    @Test fun calculs() {
        assertEquals(31.0, Expr.eval("(12,5 + 3) × 2"), 1e-9); assertEquals(-8.0, Expr.eval("-2^3"), 1e-9); assertEquals(512.0, Expr.eval("2^3^2"), 1e-9); assertEquals(3.0, Expr.eval("max(1; 3; 2)"), 1e-9)
        assertEquals(1234.5, Expr.eval("1 234,5"), 1e-9); assertEquals(2.0, Expr.eval("10 % 4"), 1e-9)
        for (bad in listOf("", "2 +", "2 2", "(1", "1/0", "foo(1)", "1..2")) assertThrows("« $bad »", IllegalArgumentException::class.java) { Expr.eval(bad) }
    }
    @Test fun valeurs() {
        assertEquals("3", Values.text(3.0)); assertEquals("0.1", Values.text(0.1)); assertEquals(1234.56, Values.number("1 234,56")!!, 1e-9); assertNull(Values.number("abc")); assertNull(Values.number("NaN"))
        val j = Values.parseJson("""{"a":{"b":[{"c":1},{"c":2}]},"x.y":5}"""); assertEquals(2.0, Values.path(j, "a.b.2.c")); assertEquals(5.0, Values.path(j, "x.y")); assertEquals(listOf(1.0, 2.0), Values.path(j, "a.b.c")); assertNull(Values.path(j, "z.q"))
        assertEquals("""{"n":2,"l":[true,null]}""", Values.toJson(mapOf("n" to 2.0, "l" to listOf(true, null))).toString())
        assertEquals(LocalDate.of(2027, 12, 25), Values.date("25/12/2027")!!.toLocalDate()); assertEquals(18, Values.date("25/12/2027 18:30")!!.hour); assertEquals(7, Values.date("07:15")!!.hour); assertNull(Values.date("n'importe"))
        assertTrue(Values.test("Bonjour", "contains", "JOUR")); assertTrue(Values.test("10", "gt", "9")); assertTrue(Values.test(5.0, "between", "1", "5")); assertTrue(Values.test(null, "noval", null)); assertFalse(Values.test("", "hasval", null)); assertTrue(Values.test(true, "eq", "oui"))
    }
    @Test fun conditions() {
        fun t(x: String): Any? { val g = "g"; return run(a("if", "a" to x, "op" to "eq", "b" to "1", g = g), a("text", "text" to "un"), a("elif", "a" to x, "op" to "eq", "b" to "2", g = g), a("text", "text" to "deux"), a("else", g = g), a("text", "text" to "autre"), a("endif", g = g)) }
        assertEquals("un", t("1")); assertEquals("deux", t("2")); assertEquals("autre", t("3"))
    }
    @Test fun boucles() {
        val r = run(a("each", "list" to "{{sys:input}}", g = "x", id = "E"), a("repeat", "count" to "2", g = "y"), a("log", "x" to "{{sys:item}}{{sys:index}}"), a("endrepeat", g = "y"), a("text", "text" to "{{sys:item}}{{sys:index}}"), a("endeach", g = "x"), a("text", "text" to "{{out:E}}"), input = listOf("a", "b"))
        assertEquals("a1\nb2", r); assertEquals(listOf("1", "2", "1", "2"), log)
    }
    @Test fun menuVariablesArret() {
        fun m(p: Int?) = run(a("menu", g = "m"), a("case", "title" to "A", g = "m"), a("text", "text" to "A"), a("case", "title" to "B", g = "m"), a("setvar", "name" to "v", "value" to "B{{sys:clipboard}}"), a("stop", "out" to "{{var:v}}"), a("endmenu", g = "m"), a("log", "x" to "suite"), pick = p)
        assertEquals("B" + "presse", m(1)); assertTrue(log.isEmpty()); m(0); assertEquals(listOf("suite"), log); assertThrows(CancelSignal::class.java) { m(null) }
        assertEquals(listOf("1", "2"), run(a("appendvar", "name" to "l", "value" to "1"), a("appendvar", "name" to "l", "value" to "2"), a("getvar", "name" to "l")))
    }
    @Test fun typesConserves() { assertEquals(3.0, run(a("calc", "expr" to "1+2", id = "C"), a("setvar", "name" to "n", "value" to "{{out:C}}"))); assertEquals("a\$1\\3b", run(a("calc", "expr" to "1+2", id = "C"), a("text", "text" to "a\$1\\{{out:C}}b"))); assertEquals("v", run(a("setvar", "name" to "q", "value" to "{{sys:input|k}}"), input = mapOf("k" to "v"))) }
    @Test fun erreurs() { val e = assertThrows(ActionError::class.java) { run(a("text"), a("boom", id = "B")) }; assertEquals("B", e.actionId); assertEquals("cassé", e.message) }

    @Test fun structure() {
        val l = ArrayList<Action>(); l.addAll(Flow.create("if")); l.addAll(1, Flow.create("repeat")); assertTrue(Flow.valid(l)); assertEquals(listOf(0, 1, 1, 0, 0), Flow.depths(l))
        val m = l.toMutableList(); m.add(0, m.removeAt(1)); assertFalse(Flow.valid(m)); Flow.duplicate(l, l[0]); assertEquals(10, l.size); assertTrue(Flow.valid(l)); assertEquals(10, l.map { it.id }.toSet().size); Flow.remove(l, l[0]); assertEquals(7, l.size); assertTrue(Flow.valid(l))
        val k = Flow.create("menu").toMutableList(); k.add(2, Action("text")); Flow.remove(k, k[1]); assertEquals(listOf("menu", "case", "endmenu"), k.map { it.type }); assertFalse(Flow.valid(listOf(Action("else", group = "z"))))
    }
    @Test fun structureAbimee() { Parser(listOf(Action("endif"), Action("if", group = "a"), Action("text"), Action("case"))).parse() }

    @Test fun catalogue() {
        val d = Registry.all.values + Triggers.all.values; assertTrue("${Registry.all.size}", Registry.all.size > 100)
        for (x in d) { assertTrue("icône ${x.icon} (${x.id})", Icons.has(x.icon)); val k = x.params.map { it.key }; assertEquals(x.id, k.size, k.toSet().size); Regex("\\{(\\w+)\\}").findAll(x.phrase).forEach { assertTrue("${x.id}: ${it.value}", it.groupValues[1] in k) }; x.params.forEach { p -> p.showIf?.let { assertTrue("${x.id}.${p.key}", it.first in k) } } }
        val builtin = setOf("setvar", "appendvar", "getvar", "stop", "comment", "nothing") + Flow.OPEN.keys + Flow.MID.keys + Flow.CLOSE.keys; Registry.all.values.filter { it.run == null }.forEach { assertTrue(it.id, it.id in builtin) }
        app.declic.ui.ParamEditor.NO_OUTPUT.forEach { assertNotNull(it, Registry[it]) }; app.declic.ui.ICONS.forEach { assertTrue(it, Icons.has(it)) }
    }
    @Test fun galerie() { for (g in Gallery.items) { val s = g.make(); assertTrue(s.name, Flow.valid(s.actions)); assertTrue(s.name, s.actions.isNotEmpty()); val ids = s.actions.map { it.id }.toSet(); s.actions.forEach { a -> val d = Registry[a.type]; assertNotNull("${s.name}: ${a.type}", d); a.p.keys.forEach { k -> assertTrue("${s.name}: ${a.type}.$k", d!!.params.any { it.key == k }) }; a.p.forEach { (k, v) -> val o = d!!.params.first { it.key == k }.options; if (o.isNotEmpty()) assertTrue("${s.name} ${a.type}.$k=$v", o.any { it.first == v }); Regex("out:(\\w+)").findAll(v).forEach { assertTrue(s.name, it.groupValues[1] in ids) } } }; s.triggers.forEach { t -> assertFalse(t.enabled); t.p.keys.forEach { k -> assertTrue("$k", Triggers.all[t.type]!!.params.any { it.key == k }) } }; assertEquals(s.json().toString(), Shortcut.from(s.json()).json().toString()) } }

    private val paris = ZoneId.of("Europe/Paris")
    @Test fun horaires() {
        val fri = ZonedDateTime.of(2027, 1, 1, 8, 0, 0, 0, paris); fun n(at: String, d: String, z: ZonedDateTime = fri) = Triggers.next(Trigger("time", linkedMapOf("at" to at, "days" to d)), z, null)
        assertEquals(fri.plusDays(1), n("08:00", "1234567")); assertEquals(fri.plusMinutes(1), n("08:01", "1234567")); assertEquals(fri.plusDays(3), n("08:00", "12345")); assertNull(n("08:00", "")); assertNull(n("zz", "1234567")); assertEquals(fri, n("08:00", "5", fri.minusNanos(1)))
        val dst = ZonedDateTime.of(2027, 3, 27, 12, 0, 0, 0, paris); assertEquals(8, n("08:00", "1234567", dst)!!.hour); assertEquals(20, java.time.Duration.between(dst, n("08:00", "1234567", dst)).toHours() + 1)
        assertTrue(Triggers.inWindow(java.time.LocalTime.of(23, 0), Triggers.parseTime("22:00"), Triggers.parseTime("6h"))); assertFalse(Triggers.inWindow(java.time.LocalTime.of(12, 0), Triggers.parseTime("22:00"), Triggers.parseTime("06:00")))
    }
    @Test fun soleil() {
        fun near(h: Int, m: Int, z: ZonedDateTime?) = assertTrue("$z", Math.abs(z!!.hour * 60 + z.minute - h * 60 - m) <= 4)
        near(5, 47, Sun.at(LocalDate.of(2027, 6, 21), 48.8566, 2.3522, true, paris)); near(21, 58, Sun.at(LocalDate.of(2027, 6, 21), 48.8566, 2.3522, false, paris)); near(8, 44, Sun.at(LocalDate.of(2027, 1, 1), 48.8566, 2.3522, true, paris)); near(17, 4, Sun.at(LocalDate.of(2027, 1, 1), 48.8566, 2.3522, false, paris)); assertNull(Sun.at(LocalDate.of(2027, 6, 21), 69.6, 18.9, false, ZoneId.of("Europe/Oslo")))
        val au = Sun.at(LocalDate.of(2027, 1, 1), -33.87, 151.21, false, ZoneId.of("Australia/Sydney"))!!; near(20, 9, au); assertEquals(LocalDate.of(2027, 1, 1), au.toLocalDate())
    }
    @Test fun divers() {
        assertTrue(SmsReceiver.sameNumber("06 12 34 56 78", "+33612345678")); assertFalse(SmsReceiver.sameNumber("0612345679", "+33612345678")); assertTrue(SmsReceiver.sameNumber("", "x")); assertTrue(SmsReceiver.sameNumber("Banque", "BANQUE"))
        assertTrue(Triggers.batteryHit("below", 20, 20, 19)); assertFalse(Triggers.batteryHit("below", 20, 19, 18)); assertFalse(Triggers.batteryHit("below", 20, -1, 10)); assertTrue(Triggers.batteryHit("above", 80, 80, 81))
        assertEquals(100.0, Units.convert(212.0, "f", "c"), 1e-9); assertEquals(1.609344, Units.convert(1.0, "mi", "km"), 1e-9); assertThrows(IllegalArgumentException::class.java) { Units.convert(1.0, "km", "kg") }
        assertEquals(listOf("a" to "b|\"c"), Packed.dict(Packed.dict(listOf("a" to "b|\"c")))); assertEquals(150f, Triggers.place("48.1,2.2,150|Maison")!!.radius); assertNull(Triggers.place("x"))
    }
}
