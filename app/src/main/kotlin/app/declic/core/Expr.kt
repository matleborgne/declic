package app.declic.core

/** Évalue une expression : + - × ÷ % ^, parenthèses et fonctions. Virgule ou point décimal ; arguments séparés par « ; ». */
class Expr private constructor(private val s: String) {
    private var i = 0

    companion object {
        fun eval(text: String): Double {
            val t = text.replace('×', '*').replace('÷', '/').replace('−', '-').replace('\u00a0', ' ').replace('\u202f', ' ')
                .replace(Regex("(\\d) +(?=\\d{3}(\\D|$))"), "$1").trim()
            if (t.isEmpty()) throw IllegalArgumentException("Le calcul est vide")
            val e = Expr(t); val r = e.sum(); e.ws()
            if (e.i < e.s.length) e.bad()
            return r
        }
    }

    private fun bad(): Nothing = throw IllegalArgumentException("Calcul incompris près de « ${s.drop(i).take(10)} »")
    private fun ws() { while (i < s.length && s[i] == ' ') i++ }
    private fun eat(c: Char): Boolean { ws(); if (i < s.length && s[i] == c) { i++; return true }; return false }

    private fun sum(): Double {
        var x = product()
        while (true) x = if (eat('+')) x + product() else if (eat('-')) x - product() else return x
    }

    private fun product(): Double {
        var x = unary()
        while (true) x = if (eat('*')) x * unary()
        else if (eat('/')) { val d = unary(); if (d == 0.0) throw IllegalArgumentException("Division par zéro"); x / d }
        else if (eat('%')) { val d = unary(); if (d == 0.0) throw IllegalArgumentException("Division par zéro"); x % d }
        else return x
    }

    private fun unary(): Double = if (eat('-')) -unary() else if (eat('+')) unary() else power()

    private fun power(): Double { val b = atom(); return if (eat('^')) Math.pow(b, unary()) else b }

    private fun atom(): Double {
        ws()
        if (eat('(')) { val x = sum(); if (!eat(')')) bad(); return x }
        if (i >= s.length) throw IllegalArgumentException("Le calcul est incomplet")
        val st = i
        if (s[i].isDigit() || s[i] == '.') {
            while (i < s.length && (s[i].isDigit() || ((s[i] == '.' || s[i] == ',') && i + 1 < s.length && s[i + 1].isDigit()))) i++
            if (i == st) bad()
            return s.substring(st, i).replace(',', '.').toDoubleOrNull() ?: run { i = st; bad() }
        }
        while (i < s.length && s[i].isLetter()) i++
        val name = s.substring(st, i).lowercase()
        if (name == "pi" || name == "π") return Math.PI
        if (name == "e") return Math.E
        if (name.isEmpty() || !eat('(')) { i = st; bad() }
        val a = ArrayList<Double>()
        do a.add(sum()) while (eat(';') || eat(','))
        if (!eat(')')) bad()
        return when (name) {
            "sqrt", "racine" -> Math.sqrt(a[0]); "abs" -> Math.abs(a[0])
            "sin" -> Math.sin(a[0]); "cos" -> Math.cos(a[0]); "tan" -> Math.tan(a[0])
            "ln" -> Math.log(a[0]); "log" -> Math.log10(a[0]); "exp" -> Math.exp(a[0])
            "round", "arrondi" -> Math.round(a[0]).toDouble(); "floor" -> Math.floor(a[0]); "ceil" -> Math.ceil(a[0])
            "min" -> a.min(); "max" -> a.max()
            else -> throw IllegalArgumentException("Fonction inconnue : $name")
        }
    }
}
