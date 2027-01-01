package app.declic.core

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Un fichier qui circule entre les actions (uri file:// ou content://). */
data class FileVal(val uri: String, val name: String, val mime: String)

/**
 * Conversions entre types de contenu. Les valeurs sont : null, String, Double, Boolean,
 * ZonedDateTime, FileVal, List<Any?> et Map<String, Any?>.
 */
object Values {
    val LOCALE: Locale = Locale.FRANCE
    private val DATE_FMT = DateTimeFormatter.ofPattern("d MMMM yyyy 'à' HH:mm", LOCALE)

    fun text(v: Any?): String = when (v) {
        null -> ""
        is String -> v
        is Boolean -> if (v) "Oui" else "Non"
        is Number -> num(v.toDouble())
        is ZonedDateTime -> v.format(DATE_FMT)
        is FileVal -> v.name
        is List<*> -> v.joinToString("\n") { text(it) }
        is Map<*, *> -> toJson(v).toString()
        else -> v.toString()
    }

    fun num(d: Double): String {
        if (d.isNaN()) return "Erreur"
        if (d.isInfinite()) return if (d > 0) "∞" else "-∞"
        return BigDecimal(d).setScale(10, RoundingMode.HALF_UP).stripTrailingZeros().let {
            if (it.signum() == 0) "0" else it.toPlainString()
        }
    }

    fun number(v: Any?): Double? = when (v) {
        null -> null
        is Number -> v.toDouble()
        is Boolean -> if (v) 1.0 else 0.0
        is ZonedDateTime -> v.toEpochSecond().toDouble()
        is List<*> -> v.firstOrNull()?.let { number(it) }
        is String -> parseNumber(v)
        else -> null
    }

    fun parseNumber(s: String): Double? {
        val t = s.trim().replace("\u00a0", "").replace("\u202f", "").replace(" ", "")
        if (t.isEmpty()) return null
        t.toDoubleOrNull()?.let { return it.takeIf { d -> !d.isNaN() } }
        return t.replace(',', '.').toDoubleOrNull()
    }

    fun list(v: Any?): List<Any?> = when (v) {
        null -> emptyList()
        is List<*> -> v
        else -> listOf(v)
    }

    fun hasValue(v: Any?): Boolean = when (v) {
        null -> false
        is String -> v.isNotEmpty()
        is List<*> -> v.isNotEmpty()
        is Map<*, *> -> v.isNotEmpty()
        else -> true
    }

    fun truthy(v: Any?): Boolean = when (v) {
        is Boolean -> v
        is Number -> v.toDouble() != 0.0
        is String -> v.trim().lowercase() !in setOf("", "non", "no", "false", "faux", "0")
        else -> hasValue(v)
    }

    @Suppress("UNCHECKED_CAST")
    fun map(v: Any?): Map<String, Any?>? = when (v) {
        is Map<*, *> -> v as Map<String, Any?>
        is String -> parseJson(v) as? Map<String, Any?>
        is List<*> -> v.firstOrNull()?.let { map(it) }
        else -> null
    }

    /** Lit « a.b.2.c » ; les positions dans une liste commencent à 1, comme dans Raccourcis. */
    fun path(v: Any?, path: String): Any? {
        var cur: Any? = v
        if (cur is String) cur = parseJson(cur) ?: cur
        (cur as? Map<*, *>)?.let { if (it.containsKey(path)) return it[path] }
        for (k in path.split('.').filter { it.isNotEmpty() }) {
            cur = when (val c = cur) {
                is Map<*, *> -> c[k]
                is List<*> -> k.toIntOrNull()?.let { c.getOrNull(it - 1) }
                    ?: c.map { (it as? Map<*, *>)?.get(k) }.takeIf { l -> l.any { it != null } }
                else -> return null
            }
        }
        return cur
    }

    fun parseJson(s: String): Any? {
        val t = s.trim()
        if (!t.startsWith("{") && !t.startsWith("[")) return null
        return try { fromJson(JSONTokener(t).nextValue()) } catch (_: Exception) { null }
    }

    fun fromJson(o: Any?): Any? = when (o) {
        null, JSONObject.NULL -> null
        is JSONObject -> LinkedHashMap<String, Any?>().also { m -> o.keys().forEach { k -> m[k] = fromJson(o.get(k)) } }
        is JSONArray -> (0 until o.length()).map { fromJson(o.get(it)) }
        is Number -> o.toDouble()
        else -> o
    }

    fun toJson(v: Any?): Any = when (v) {
        null -> JSONObject.NULL
        is Map<*, *> -> JSONObject().also { j -> v.forEach { (k, x) -> j.put(k.toString(), toJson(x)) } }
        is List<*> -> JSONArray().also { a -> v.forEach { a.put(toJson(it)) } }
        is Double -> if (v.isNaN() || v.isInfinite()) num(v) else if (v == Math.rint(v) && Math.abs(v) < 9e15) v.toLong() else v
        is Number, is Boolean, is String -> v
        is ZonedDateTime -> v.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        else -> text(v)
    }

    fun date(v: Any?): ZonedDateTime? = when (v) {
        is ZonedDateTime -> v
        is Number -> java.time.Instant.ofEpochSecond(v.toLong()).atZone(ZoneId.systemDefault())
        is List<*> -> v.firstOrNull()?.let { date(it) }
        is String -> parseDate(v)
        else -> null
    }

    private val PATTERNS = listOf("d/M/yyyy HH:mm", "d/M/yyyy H:mm", "yyyy-MM-dd HH:mm", "yyyy-MM-dd HH:mm:ss", "d MMMM yyyy 'à' HH:mm", "d MMMM yyyy HH:mm")
    private val DAY_PATTERNS = listOf("d/M/yyyy", "yyyy-MM-dd", "d MMMM yyyy", "d MMM yyyy", "d-M-yyyy", "d.M.yyyy")

    fun parseDate(raw: String): ZonedDateTime? {
        val s = raw.trim(); val z = ZoneId.systemDefault()
        if (s.isEmpty()) return null
        val now = ZonedDateTime.now(z)
        when (s.lowercase()) {
            "maintenant", "now" -> return now
            "aujourd'hui", "aujourd’hui" -> return now.truncatedTo(java.time.temporal.ChronoUnit.DAYS)
            "demain" -> return now.plusDays(1).truncatedTo(java.time.temporal.ChronoUnit.DAYS)
            "hier" -> return now.minusDays(1).truncatedTo(java.time.temporal.ChronoUnit.DAYS)
        }
        fun <T> t(f: () -> T): T? = try { f() } catch (_: Exception) { null }
        t { OffsetDateTime.parse(s).atZoneSameInstant(z) }?.let { return it }
        t { ZonedDateTime.parse(s) }?.let { return it }
        t { LocalDateTime.parse(s).atZone(z) }?.let { return it }
        for (p in PATTERNS) t { LocalDateTime.parse(s, DateTimeFormatter.ofPattern(p, LOCALE)).atZone(z) }?.let { return it }
        for (p in DAY_PATTERNS) t { LocalDate.parse(s, DateTimeFormatter.ofPattern(p, LOCALE)).atStartOfDay(z) }?.let { return it }
        for (p in listOf("H:mm", "H'h'mm")) t { LocalTime.parse(s, DateTimeFormatter.ofPattern(p, LOCALE)) }?.let { return now.toLocalDate().atTime(it).atZone(z) }
        return null
    }

    fun equal(a: Any?, b: Any?): Boolean {
        val x = number(a); val y = number(b)
        if (x != null && y != null && a !is List<*> && b !is List<*>) return Math.abs(x - y) < 1e-9
        if (a is Boolean || b is Boolean) return truthy(a) == truthy(b)
        return text(a).equals(text(b), ignoreCase = true)
    }

    fun compare(a: Any?, b: Any?): Int {
        val x = number(a); val y = number(b)
        if (x != null && y != null) return x.compareTo(y)
        val d = date(a); val e = date(b)
        if (d != null && e != null) return d.compareTo(e)
        return text(a).compareTo(text(b), ignoreCase = true)
    }

    fun test(a: Any?, op: String, b: Any?, c: Any? = null): Boolean = when (op) {
        "eq" -> equal(a, b)
        "neq" -> !equal(a, b)
        "contains" -> if (a is List<*>) a.any { equal(it, b) } || text(a).contains(text(b), true) else text(a).contains(text(b), true)
        "ncontains" -> !test(a, "contains", b)
        "begins" -> text(a).startsWith(text(b), true)
        "ends" -> text(a).endsWith(text(b), true)
        "gt" -> compare(a, b) > 0
        "ge" -> compare(a, b) >= 0
        "lt" -> compare(a, b) < 0
        "le" -> compare(a, b) <= 0
        "between" -> compare(a, b) >= 0 && compare(a, c) <= 0
        "hasval" -> hasValue(a)
        "noval" -> !hasValue(a)
        "true" -> truthy(a)
        "false" -> !truthy(a)
        else -> false
    }
}
