package app.declic.actions

import app.declic.actions.Registry.bool
import app.declic.actions.Registry.def
import app.declic.actions.Registry.num
import app.declic.actions.Registry.opt
import app.declic.actions.Registry.par
import app.declic.actions.Registry.txt
import app.declic.auto.Runner
import app.declic.core.Expr
import app.declic.core.Values
import app.declic.sys.Access
import app.declic.sys.Prompts
import app.declic.sys.Store
import java.time.Duration
import java.time.Period
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit

val CONDITIONS = arrayOf("eq" to "est", "neq" to "n'est pas", "contains" to "contient", "ncontains" to "ne contient pas", "begins" to "commence par", "ends" to "finit par",
    "gt" to "est supérieur à", "ge" to "est supérieur ou égal à", "lt" to "est inférieur à", "le" to "est inférieur ou égal à", "between" to "est entre", "hasval" to "a une valeur", "noval" to "n'a pas de valeur", "true" to "est vrai", "false" to "est faux")
private val WITH_B = setOf("eq", "neq", "contains", "ncontains", "begins", "ends", "gt", "ge", "lt", "le", "between")

internal fun logic() {
    val cond = arrayOf(txt("a", "Valeur"), opt("op", "Condition", *CONDITIONS), txt("b", "Comparer à", showIf = "op" to WITH_B), txt("c", "et", showIf = "op" to setOf("between")))
    def("if", "Si", Cat.FLOW, "alt_route", "Si {a} {op} {b} {c}", *cond, kw = "condition sinon")
    def("elif", "Sinon si", Cat.FLOW, "alt_route", "Sinon si {a} {op} {b} {c}", *cond)
    def("else", "Sinon", Cat.FLOW, "alt_route", "Sinon"); def("endif", "Fin de Si", Cat.FLOW, "alt_route", "Fin de Si")
    def("menu", "Choisir dans le menu", Cat.FLOW, "menu_open", "Choisir dans le menu {prompt}", txt("prompt", "Question"), kw = "options liste")
    def("case", "Option", Cat.FLOW, "menu_open", "{title}", txt("title", "Option")); def("endmenu", "Fin du menu", Cat.FLOW, "menu_open", "Fin du menu")
    def("repeat", "Répéter", Cat.FLOW, "repeat", "Répéter {count} fois", num("count", "Nombre", "2"), kw = "boucle")
    def("endrepeat", "Fin de Répéter", Cat.FLOW, "repeat", "Fin de Répéter")
    def("each", "Répéter avec chaque élément", Cat.FLOW, "repeat", "Répéter avec chaque élément de {list}", txt("list", "Liste"), kw = "boucle pour chaque")
    def("endeach", "Fin de Répéter", Cat.FLOW, "repeat", "Fin de Répéter")
    def("wait", "Attendre", Cat.FLOW, "hourglass_empty", "Attendre {sec} secondes", num("sec", "Durée", "2"), kw = "pause délai") { Thread.sleep((n("sec") * 1000).toLong().coerceAtLeast(0)); null }
    def("stop", "Arrêter le raccourci", Cat.FLOW, "stop_circle", "Arrêter et renvoyer {out}", txt("out", "Résultat"), kw = "quitter sortie")
    def("comment", "Commentaire", Cat.FLOW, "comment", "{text}", txt("text", "Commentaire"), kw = "note")
    def("nothing", "Rien", Cat.FLOW, "block", "Rien")
    def("run", "Exécuter un raccourci", Cat.FLOW, "bolt", "Exécuter {shortcut} avec {input}", par("shortcut", "Raccourci", PT.SHORTCUT), txt("input", "Entrée")) {
        val s = Store.find(c, id("shortcut")) ?: throw IllegalArgumentException("Raccourci introuvable")
        Runner.nested(c, s, v("input"), run)
    }
    def("setvar", "Définir une variable", Cat.FLOW, "variable_insert", "Définir {name} sur {value}", par("name", "Variable", PT.VAR), txt("value", "Valeur"))
    def("appendvar", "Ajouter à la variable", Cat.FLOW, "variable_insert", "Ajouter {value} à {name}", txt("value", "Valeur"), par("name", "Variable", PT.VAR))
    def("getvar", "Obtenir une variable", Cat.FLOW, "variable_insert", "Obtenir {name}", par("name", "Variable", PT.VAR))
    def("store_set", "Stocker un contenu", Cat.FLOW, "database", "Stocker {value} sous {key}", txt("value", "Contenu"), txt("key", "Nom"), kw = "mémoriser enregistrer compteur") { val x = v("value"); Store.kvSet(c, need("key", "Le nom"), x); x }
    def("store_get", "Obtenir un contenu stocké", Cat.FLOW, "database", "Obtenir le contenu {key}, sinon {def}", txt("key", "Nom"), txt("def", "Valeur par défaut")) { Store.kvGet(c, need("key", "Le nom")) ?: v("def") }
    def("store_add", "Ajouter à une liste stockée", Cat.FLOW, "database", "Ajouter {value} à la liste {key}", txt("value", "Élément"), txt("key", "Nom")) { val k = need("key", "Le nom"); (Values.list(Store.kvGet(c, k)) + v("value")).also { Store.kvSet(c, k, it) } }
    def("store_del", "Supprimer un contenu stocké", Cat.FLOW, "database", "Supprimer le contenu {key}", txt("key", "Nom")) { Store.kvDel(c, need("key", "Le nom")); null }

    // Dialogue
    val ui = listOf(Access.NOTIFY, Access.OVERLAY)
    def("ask", "Demander une entrée", Cat.FLOW, "chat_bubble", "Demander {kind} : {prompt}", opt("kind", "Type", "text" to "un texte", "number" to "un nombre", "url" to "une URL", "date" to "une date", "time" to "une heure"), txt("prompt", "Question"), txt("def", "Réponse par défaut"), needs = ui, kw = "question saisir") {
        Prompts.ask(c, s("prompt"), o("kind"), s("def"))
    }
    def("choose", "Choisir dans la liste", Cat.FLOW, "list", "Choisir dans {list}", txt("list", "Liste"), txt("prompt", "Question"), bool("multi", "Plusieurs choix"), needs = ui) {
        val l = Values.list(v("list")); if (l.isEmpty()) throw IllegalArgumentException("La liste est vide")
        val r = Prompts.choose(c, s("prompt"), l.map { Values.text(it) }, b("multi")).map { l[it] }
        if (b("multi")) r else r.first()
    }
    def("alert", "Afficher une alerte", Cat.FLOW, "warning", "Afficher l'alerte {title} : {text}", txt("title", "Titre"), txt("text", "Message"), bool("cancel", "Bouton Annuler", true), needs = ui, kw = "confirmer") { Prompts.alert(c, s("title"), s("text"), b("cancel")); null }
    def("show", "Afficher le résultat", Cat.FLOW, "visibility", "Afficher {text}", txt("text", "Contenu"), needs = ui, kw = "contenu aperçu") { val x = v("text"); Prompts.show(c, run.shortcut.name, x); x }
    def("notify", "Afficher une notification", Cat.FLOW, "notifications", "Notifier {text}", txt("text", "Message"), txt("title", "Titre"), bool("sound", "Avec son", true), needs = listOf(Access.NOTIFY)) { Sys.notify(c, s("title").ifBlank { run.shortcut.name }, s("text"), b("sound")); null }

    // Texte
    def("text", "Texte", Cat.DATA, "text_fields", "{text}", txt("text", "Texte")) { s("text") }
    def("replace", "Remplacer du texte", Cat.DATA, "find_replace", "Remplacer {find} par {by} dans {text}", txt("find", "Rechercher"), txt("by", "Remplacer"), txt("text", "Texte"), bool("regex", "Expression régulière"), bool("case", "Respecter la casse")) {
        val ro = HashSet<RegexOption>(); if (!b("case")) ro.add(RegexOption.IGNORE_CASE)
        val f = s("find"); if (f.isEmpty()) s("text") else if (b("regex")) Regex(f, ro).replace(s("text"), s("by")) else s("text").replace(f, s("by"), !b("case"))
    }
    def("split", "Diviser le texte", Cat.DATA, "call_split", "Diviser {text} par {sep}", txt("text", "Texte"), opt("sep", "Séparateur", "nl" to "nouvelles lignes", "sp" to "espaces", "ch" to "chaque caractère", "cu" to "texte personnalisé"), txt("cu", "Séparateur", showIf = "sep" to setOf("cu"))) {
        val t = s("text"); when (o("sep")) { "sp" -> t.split(Regex("\\s+")).filter { it.isNotEmpty() }; "ch" -> t.map { it.toString() }; "cu" -> if (s("cu").isEmpty()) listOf(t) else t.split(s("cu")); else -> t.lines() }
    }
    def("combine", "Combiner le texte", Cat.DATA, "list", "Combiner {list} avec {sep}", txt("list", "Liste"), opt("sep", "Séparateur", "nl" to "nouvelles lignes", "sp" to "espaces", "co" to "virgules", "no" to "rien", "cu" to "texte personnalisé"), txt("cu", "Séparateur", showIf = "sep" to setOf("cu"))) {
        Values.list(v("list")).joinToString(when (o("sep")) { "sp" -> " "; "co" -> ", "; "no" -> ""; "cu" -> s("cu"); else -> "\n" }) { Values.text(it) }
    }
    def("case_", "Changer la casse", Cat.DATA, "text_fields", "Mettre {text} en {mode}", txt("text", "Texte"), opt("mode", "Casse", "up" to "MAJUSCULES", "low" to "minuscules", "title" to "Majuscule À Chaque Mot", "sent" to "Majuscule en début de phrase")) {
        val t = s("text"); val l = Values.LOCALE
        when (o("mode")) { "low" -> t.lowercase(l); "title" -> Regex("\\p{L}[\\p{L}'’]*").replace(t.lowercase(l)) { it.value.replaceFirstChar { x -> x.titlecase(l) } }; "sent" -> t.lowercase(l).replaceFirstChar { it.titlecase(l) }; else -> t.uppercase(l) }
    }
    def("match", "Trouver dans le texte", Cat.DATA, "search", "Trouver {re} dans {text}", txt("re", "Expression régulière"), txt("text", "Texte"), num("group", "Groupe (0 = tout)", "0"), kw = "regex correspondance extraire") {
        val g = nOr("group", 0.0).toInt(); Regex(need("re", "L'expression"), RegexOption.IGNORE_CASE).findAll(s("text")).mapNotNull { it.groupValues.getOrNull(g) }.toList()
    }
    def("encode", "Encoder ou décoder", Cat.DATA, "key", "{op} {text}", opt("op", "Opération", "b64" to "Encoder en Base64", "ub64" to "Décoder le Base64", "url" to "Encoder pour une URL", "uurl" to "Décoder une URL", "md5" to "Hachage MD5", "sha1" to "Hachage SHA-1", "sha256" to "Hachage SHA-256", "sha512" to "Hachage SHA-512"), txt("text", "Texte"), kw = "base64 hash") {
        val t = s("text"); val u = "UTF-8"
        when (o("op")) {
            "b64" -> java.util.Base64.getEncoder().encodeToString(t.toByteArray()); "ub64" -> String(java.util.Base64.getMimeDecoder().decode(t))
            "url" -> java.net.URLEncoder.encode(t, u).replace("+", "%20"); "uurl" -> java.net.URLDecoder.decode(t, u)
            else -> java.security.MessageDigest.getInstance(mapOf("md5" to "MD5", "sha1" to "SHA-1", "sha256" to "SHA-256", "sha512" to "SHA-512").getValue(o("op"))).digest(t.toByteArray()).joinToString("") { "%02x".format(it) }
        }
    }

    // Nombres
    def("number", "Nombre", Cat.DATA, "tag", "{n}", num("n", "Nombre", "0")) { n("n") }
    def("calc", "Calculer", Cat.DATA, "calculate", "Calculer {expr}", txt("expr", "Calcul", hint = "(12,5 + 3) × 2"), kw = "expression mathématique") { Expr.eval(need("expr", "Le calcul")) }
    def("random", "Nombre aléatoire", Cat.DATA, "casino", "Nombre aléatoire entre {min} et {max}", num("min", "Minimum", "1"), num("max", "Maximum", "100")) { val a = n("min").toLong(); val z = n("max").toLong(); (minOf(a, z)..maxOf(a, z)).random().toDouble() }
    def("round", "Arrondir", Cat.DATA, "tag", "Arrondir {n} à {d} décimales", num("n", "Nombre"), num("d", "Décimales", "0"), opt("mode", "Sens", "near" to "au plus proche", "up" to "au-dessus", "down" to "au-dessous")) {
        java.math.BigDecimal.valueOf(n("n")).setScale(nOr("d", 0.0).toInt(), when (o("mode")) { "up" -> java.math.RoundingMode.CEILING; "down" -> java.math.RoundingMode.FLOOR; else -> java.math.RoundingMode.HALF_UP }).toDouble()
    }
    def("fmtnum", "Formater un nombre", Cat.DATA, "tag", "Formater {n} avec {d} décimales", num("n", "Nombre"), num("d", "Décimales", "2")) { String.format(Values.LOCALE, "%,.${nOr("d", 2.0).toInt().coerceIn(0, 15)}f", n("n")) }
    def("stats", "Statistiques", Cat.DATA, "calculate", "{op} de {list}", opt("op", "Calcul", "sum" to "Somme", "avg" to "Moyenne", "min" to "Minimum", "max" to "Maximum", "med" to "Médiane", "dev" to "Écart-type"), txt("list", "Liste")) {
        val l = Values.list(v("list")).map { Values.number(it) ?: throw IllegalArgumentException("« ${Values.text(it)} » n'est pas un nombre") }; if (l.isEmpty()) throw IllegalArgumentException("La liste est vide")
        when (o("op")) { "avg" -> l.average(); "min" -> l.min(); "max" -> l.max(); "med" -> l.sorted().let { if (it.size % 2 == 1) it[it.size / 2] else (it[it.size / 2 - 1] + it[it.size / 2]) / 2 }; "dev" -> l.average().let { m -> Math.sqrt(l.sumOf { (it - m) * (it - m) } / l.size) }; else -> l.sum() }
    }
    val units = Units.all.map { it.key to it.label }.toTypedArray()
    def("convert", "Convertir une mesure", Cat.DATA, "repeat", "Convertir {n} de {from} en {to}", num("n", "Valeur"), opt("from", "Unité de départ", *units), opt("to", "Unité d'arrivée", *units), kw = "unité kilomètre température") { Units.convert(n("n"), o("from"), o("to")) }

    // Listes et dictionnaires
    def("list", "Liste", Cat.DATA, "list", "Liste {items}", par("items", "Éléments", PT.LIST)) { list("items") }
    def("count", "Compter", Cat.DATA, "tag", "Compter les {what} de {x}", opt("what", "Quoi", "items" to "éléments", "chars" to "caractères", "words" to "mots", "lines" to "lignes"), txt("x", "Contenu")) {
        when (o("what")) { "chars" -> s("x").let { it.codePointCount(0, it.length) }; "words" -> s("x").split(Regex("\\s+")).count { it.isNotEmpty() }; "lines" -> s("x").let { if (it.isEmpty()) 0 else it.lines().size }; else -> Values.list(v("x")).size }.toDouble()
    }
    def("item", "Obtenir un élément de la liste", Cat.DATA, "list", "Obtenir {which} {n} de {list}", opt("which", "Lequel", "first" to "le premier élément", "last" to "le dernier élément", "rand" to "un élément au hasard", "at" to "l'élément numéro"), num("n", "Numéro", "1", "which" to setOf("at")), txt("list", "Liste")) {
        val l = Values.list(v("list")); when (o("which")) { "last" -> l.lastOrNull(); "rand" -> l.randomOrNull(); "at" -> l.getOrNull(n("n").toInt() - 1); else -> l.firstOrNull() }
    }
    def("filter", "Filtrer et trier la liste", Cat.DATA, "search", "Filtrer {list} où l'élément {op} {b} {c}", txt("list", "Liste"), opt("op", "Condition", "any" to "est quelconque", *CONDITIONS), txt("b", "Comparer à", showIf = "op" to WITH_B), txt("c", "et", showIf = "op" to setOf("between")), txt("key", "Clé à comparer (dictionnaires)"), opt("sort", "Tri", "no" to "aucun", "asc" to "croissant", "desc" to "décroissant", "rand" to "aléatoire", "rev" to "inversé"), bool("uniq", "Sans doublons"), num("limit", "Limite"), kw = "trier rechercher") {
        fun k(x: Any?) = if (s("key").isEmpty()) x else Values.path(x, s("key"))
        var l = Values.list(v("list")); if (o("op") != "any") { val b = v("b"); val z = v("c"); l = l.filter { Values.test(k(it), o("op"), b, z) } }
        if (b("uniq")) l = l.distinctBy { Values.text(k(it)) }
        l = when (o("sort")) { "asc" -> l.sortedWith { x, y -> Values.compare(k(x), k(y)) }; "desc" -> l.sortedWith { x, y -> Values.compare(k(y), k(x)) }; "rand" -> l.shuffled(); "rev" -> l.reversed(); else -> l }
        if (s("limit").isNotBlank()) l.take(n("limit").toInt()) else l
    }
    def("dict", "Dictionnaire", Cat.DATA, "data_object", "Dictionnaire {items}", par("items", "Clés et valeurs", PT.DICT)) { dict("items") }
    def("parse", "Obtenir un dictionnaire depuis l'entrée", Cat.DATA, "data_object", "Lire le JSON {text}", txt("text", "Texte JSON")) { v("text").let { if (it is Map<*, *>) it else Values.parseJson(Values.text(it)) ?: throw IllegalArgumentException("Ce texte n'est pas du JSON valide") } }
    def("get", "Obtenir une valeur du dictionnaire", Cat.DATA, "data_object", "Obtenir {what} {key} de {dict}", opt("what", "Quoi", "value" to "la valeur", "keys" to "toutes les clés", "values" to "toutes les valeurs"), txt("key", "Clé", hint = "meteo.temperature", showIf = "what" to setOf("value")), txt("dict", "Dictionnaire")) {
        when (o("what")) { "keys" -> Values.map(v("dict"))?.keys?.toList() ?: emptyList<Any?>(); "values" -> Values.map(v("dict"))?.values?.toList() ?: emptyList<Any?>(); else -> Values.path(v("dict"), need("key", "La clé")) }
    }
    def("put", "Définir une valeur du dictionnaire", Cat.DATA, "data_object", "Mettre {value} pour {key} dans {dict}", txt("value", "Valeur"), txt("key", "Clé"), txt("dict", "Dictionnaire")) { LinkedHashMap(Values.map(v("dict")) ?: emptyMap()).also { it[need("key", "La clé")] = v("value") } }

    // Dates
    def("date", "Date", Cat.PLACE, "calendar_month", "Date {d}", txt("d", "Date", "{{sys:now}}", hint = "25/12/2027 18:30")) { Values.date(v("d")) ?: throw IllegalArgumentException("Date non reconnue : « ${s("d")} »") }
    def("fmtdate", "Formater une date", Cat.PLACE, "calendar_month", "Formater {d} en {fmt}", txt("d", "Date", "{{sys:now}}"), opt("fmt", "Format", "FULL" to "vendredi 1 janvier 2027", "LONG" to "1 janvier 2027", "SHORT" to "01/01/2027", "time" to "14:05", "both" to "1 janvier 2027 à 14:05", "iso" to "ISO 8601", "unix" to "horodatage Unix", "cu" to "format personnalisé"), txt("cu", "Format", "yyyy-MM-dd", showIf = "fmt" to setOf("cu"))) {
        val d = Values.date(v("d")) ?: throw IllegalArgumentException("Date non reconnue"); val l = Values.LOCALE
        when (val f = o("fmt")) { "time" -> d.format(DateTimeFormatter.ofPattern("HH:mm", l)); "both" -> Values.text(d); "iso" -> d.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME); "unix" -> d.toEpochSecond().toDouble(); "cu" -> d.format(DateTimeFormatter.ofPattern(s("cu"), l)); else -> d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.valueOf(f)).withLocale(l)) }
    }
    def("adjdate", "Ajuster une date", Cat.PLACE, "calendar_month", "{op} {n} {unit} à {d}", opt("op", "Opération", "add" to "Ajouter", "sub" to "Retirer"), num("n", "Nombre", "1"), opt("unit", "Unité", "MINUTES" to "minutes", "HOURS" to "heures", "DAYS" to "jours", "WEEKS" to "semaines", "MONTHS" to "mois", "YEARS" to "années", "SECONDS" to "secondes"), txt("d", "Date", "{{sys:now}}"), opt("snap", "Puis aller au", "no" to "ne rien changer", "day" to "début du jour", "week" to "début de la semaine", "month" to "début du mois")) {
        var d = (Values.date(v("d")) ?: throw IllegalArgumentException("Date non reconnue")).plus(n("n").toLong() * (if (o("op") == "sub") -1 else 1), ChronoUnit.valueOf(o("unit")))
        if (o("snap") != "no") { d = d.truncatedTo(ChronoUnit.DAYS); if (o("snap") == "week") d = d.with(java.time.DayOfWeek.MONDAY); if (o("snap") == "month") d = d.withDayOfMonth(1) }
        d
    }
    def("datediff", "Durée entre deux dates", Cat.PLACE, "timer", "Durée de {a} à {b} en {unit}", txt("a", "Début", "{{sys:now}}"), txt("b", "Fin"), opt("unit", "Unité", "DAYS" to "jours", "HOURS" to "heures", "MINUTES" to "minutes", "SECONDS" to "secondes", "WEEKS" to "semaines", "MONTHS" to "mois", "YEARS" to "années", "text" to "texte")) {
        val x = Values.date(v("a")); val y = Values.date(v("b")); if (x == null || y == null) throw IllegalArgumentException("Date non reconnue")
        when (val u = o("unit")) {
            "text" -> { val p = Period.between(x.toLocalDate(), y.toLocalDate()); val m = Duration.between(x, y).abs(); if (m.toDays() == 0L) "${m.toHours()} h ${m.toMinutes() % 60} min" else listOf(p.years to "an(s)", p.months to "mois", p.days to "jour(s)").filter { it.first != 0 }.joinToString(" ") { "${Math.abs(it.first)} ${it.second}" } }
            "MONTHS", "YEARS" -> ChronoUnit.valueOf(u).between(x, y).toDouble()
            else -> Duration.between(x, y).toMillis() / ChronoUnit.valueOf(u).duration.toMillis().toDouble()
        }
    }
}

object Units {
    class U(val key: String, val label: String, val kind: String, val f: Double)
    val all = listOf(U("km", "kilomètres", "l", 1000.0), U("m", "mètres", "l", 1.0), U("cm", "centimètres", "l", .01), U("mi", "miles", "l", 1609.344), U("ft", "pieds", "l", .3048), U("in", "pouces", "l", .0254),
        U("kg", "kilogrammes", "w", 1000.0), U("g", "grammes", "w", 1.0), U("lb", "livres", "w", 453.59237), U("oz", "onces", "w", 28.349523125),
        U("c", "degrés Celsius", "t", 1.0), U("f", "degrés Fahrenheit", "t", 1.0), U("k", "kelvins", "t", 1.0),
        U("lt", "litres", "v", 1.0), U("ml", "millilitres", "v", .001), U("gal", "gallons US", "v", 3.785411784), U("cup", "tasses US", "v", .2365882365),
        U("kmh", "km/h", "s", 1.0), U("mph", "miles/h", "s", 1.609344), U("ms", "m/s", "s", 3.6), U("kn", "nœuds", "s", 1.852),
        U("s", "secondes", "d", 1.0), U("min", "minutes", "d", 60.0), U("h", "heures", "d", 3600.0), U("d", "jours", "d", 86400.0),
        U("o", "octets", "b", 1.0), U("ko", "kilooctets", "b", 1e3), U("mo", "mégaoctets", "b", 1e6), U("go", "gigaoctets", "b", 1e9),
        U("m2", "mètres carrés", "a", 1.0), U("ha", "hectares", "a", 1e4), U("ac", "acres", "a", 4046.8564224), U("kcal", "kilocalories", "e", 4.184), U("kj", "kilojoules", "e", 1.0))

    fun convert(n: Double, from: String, to: String): Double {
        val a = all.first { it.key == from }; val b = all.first { it.key == to }
        if (a.kind != b.kind) throw IllegalArgumentException("Impossible de convertir des ${a.label} en ${b.label}")
        if (a.kind == "t") { val k = when (from) { "c" -> n + 273.15; "f" -> (n - 32) / 1.8 + 273.15; else -> n }; return when (to) { "c" -> k - 273.15; "f" -> (k - 273.15) * 1.8 + 32; else -> k } }
        return n * a.f / b.f
    }
}
