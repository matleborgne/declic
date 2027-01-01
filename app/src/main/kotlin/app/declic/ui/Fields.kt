package app.declic.ui

import android.app.Activity
import android.app.TimePickerDialog
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.nfc.NfcAdapter
import android.text.Editable
import android.text.InputType
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import app.declic.R
import app.declic.actions.Def
import app.declic.actions.Geo
import app.declic.actions.PT
import app.declic.actions.Param
import app.declic.actions.Registry
import app.declic.actions.Sys
import app.declic.auto.Triggers
import app.declic.core.Packed
import app.declic.core.Run
import app.declic.core.Shortcut
import app.declic.core.Values
import app.declic.sys.Access
import app.declic.sys.Store

/** Noms lisibles des variables et des valeurs. */
object Names {
    val SYSTEM = linkedMapOf("sys:input" to "Entrée du raccourci", "sys:item" to "Élément répété", "sys:index" to "Index de répétition", "sys:now" to "Date actuelle", "sys:clipboard" to "Presse-papiers", "sys:ask" to "Demander à chaque fois")

    fun token(ref: String, s: Shortcut): String {
        val b = ref.substringBefore('|'); val p = ref.substringAfter('|', "")
        val n = SYSTEM[b] ?: when { b.startsWith("var:") -> b.drop(4); b.startsWith("out:") -> s.actions.firstOrNull { it.id == b.drop(4) }?.let { output(it.type) } ?: "Résultat supprimé"; else -> b }
        return if (p.isEmpty()) n else "$n › $p"
    }
    fun output(type: String) = when (type) { "text" -> "Texte"; "http" -> "Contenu de l'URL"; "ask" -> "Entrée fournie"; "choose" -> "Élément choisi"; "calc" -> "Résultat du calcul"; "weather" -> "Météo"; "if" -> "Résultat de Si"; "repeat", "each" -> "Résultats de la répétition"; "menu" -> "Résultat du menu"; "item" -> "Élément de la liste"; "ai" -> "Réponse de l'IA"; "battery" -> "Batterie"; "count" -> "Nombre"; "where" -> "Position"; "run" -> "Résultat du raccourci"; "clipget" -> "Presse-papiers"; else -> Registry[type]?.title?.replace(Regex("^(Obtenir (le |la |les |l'|l’|un |une |des )?|Créer (un |une )|Prendre une )"), "")?.replaceFirstChar { it.uppercase() } ?: type }

    fun plain(t: String, s: Shortcut) = Run.TOKEN.replace(t) { token(it.groupValues[1], s) }

    fun value(c: Context, p: Param, v: String, s: Shortcut): String = when (p.type) {
        PT.CHOICE -> p.options.firstOrNull { it.first == v }?.second ?: p.label
        PT.BOOL -> if (v == "1") "oui" else "non"
        PT.APP, PT.BT, PT.SIM, PT.NFC -> Packed.label(v)
        PT.PLACE -> Packed.label(v)
        PT.SHORTCUT -> Store.get(c, Packed.id(v))?.name ?: Packed.label(v)
        PT.DAYS -> days(v)
        PT.LIST -> Packed.list(v).joinToString { plain(it, s) }
        PT.DICT -> Packed.dict(v).joinToString { plain(it.first, s) + " : " + plain(it.second, s) }
        else -> plain(v, s)
    }
    private val D = listOf("lun.", "mar.", "mer.", "jeu.", "ven.", "sam.", "dim.")
    fun days(v: String) = when (v.toList().sorted().joinToString("")) { "1234567" -> "tous les jours"; "12345" -> "en semaine"; "67" -> "le week-end"; "" -> "aucun jour"; else -> v.toList().sorted().joinToString(" ") { D[it - '1'] } }

    /** Phrase de l'action, chaque paramètre devenant une étiquette à toucher. */
    fun phrase(c: Context, d: Def, p: Map<String, String>, s: Shortcut, tap: (Param) -> Unit): CharSequence {
        val b = SpannableStringBuilder(); var i = 0
        for (m in Regex("\\{(\\w+)\\}").findAll(d.phrase)) {
            b.append(d.phrase, i, m.range.first); i = m.range.last + 1; val x = d.params.first { it.key == m.groupValues[1] }
            if (!x.visible(p)) continue
            val v = p[x.key] ?: ""; val empty = v.isEmpty() || (x.type == PT.LIST || x.type == PT.DICT) && v == "[]"; var t = if (empty) x.label else value(c, x, v, s).replace('\n', ' ').ifBlank { x.label }; if (t.length > 30) t = t.take(29) + "…"
            val st = b.length; b.append("\u200B$t"); b.setSpan(Chip(t, c.getColor(R.color.chip), c.getColor(if (empty) R.color.text3 else R.color.accent_text), c.dp(7)), st, b.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            b.setSpan(object : android.text.style.ClickableSpan() { override fun onClick(w: View) = tap(x); override fun updateDrawState(q: android.text.TextPaint) {} }, st, b.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); b.append("\u200B")
        }
        b.append(d.phrase.substring(i)); val r = b.toString(); if (r.isNotEmpty() && r[0].isLowerCase()) b.replace(0, 1, r[0].uppercase())
        return b
    }
}

/** Champ de texte où {{référence}} s'affiche comme une étiquette insécable. */
class TokenEdit(c: Context, private val s: Shortcut) : EditText(c) {
    private var busy = false
    init { addTextChangedListener(object : TextWatcher { override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, n: Int) {}; override fun onTextChanged(t: CharSequence?, a: Int, b: Int, n: Int) {}; override fun afterTextChanged(e: Editable) { if (!busy) { busy = true; mark(e); busy = false } } }) }
    private fun mark(e: Editable) {
        // Une étiquette entamée par un effacement disparaît en entier.
        e.getSpans(0, e.length, Chip::class.java).forEach { sp -> val a = e.getSpanStart(sp); val b = e.getSpanEnd(sp); if (a < 0 || !Run.TOKEN.matches(e.subSequence(a, b))) { e.removeSpan(sp); if (a in 0 until b && e.subSequence(a, b).startsWith("{{")) e.delete(a, b) } }
        for (m in Run.TOKEN.findAll(e.toString())) if (e.getSpans(m.range.first, m.range.last + 1, Chip::class.java).isEmpty()) e.setSpan(Chip(Names.token(m.groupValues[1], s), context.getColor(R.color.chip), context.getColor(R.color.accent_text), context.dp(7)), m.range.first, m.range.last + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    fun insert(ref: String) { val a = minOf(selectionStart, selectionEnd).coerceAtLeast(0); val b = maxOf(selectionStart, selectionEnd).coerceAtLeast(0); text.replace(a, b, "{{$ref}}") }
}

/** Ouvre le bon éditeur pour chaque type de paramètre. `before` : position de l'action, pour ne proposer que les résultats déjà connus. */
class ParamEditor(private val a: Activity, private val s: Shortcut, private val before: Int) {
    private fun vars(): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>(); val prev = s.actions.take(maxOf(0, before)); val seen = HashMap<String, Int>()
        prev.filter { it.type == "setvar" || it.type == "appendvar" }.mapNotNull { it.p["name"]?.trim()?.ifEmpty { null } }.distinct().forEach { out.add("var:$it" to it) }
        prev.asReversed().filter { it.type !in NO_OUTPUT && !app.declic.core.Flow.isStructural(it.type) }.forEach { val n = Names.output(it.type); val k = seen.merge(n, 1, Int::plus)!!; out.add("out:${it.id}" to if (k > 1) "$n ($k avant)" else n) }
        if (prev.isEmpty()) return Names.SYSTEM.toList(); val loop = app.declic.core.Flow.depths(s.actions).getOrElse(before) { 0 } > 0
        return out + Names.SYSTEM.toList().filter { loop || it.first !in setOf("sys:item", "sys:index") }
    }

    fun edit(p: Param, cur: String, done: (String) -> Unit) { when (p.type) {
        PT.TEXT, PT.NUMBER, PT.KEY -> text(p.label, cur, p.hint, p.type == PT.NUMBER, done)
        PT.CHOICE -> pick(p.label, p.options.map { Triple(it.first, it.second, null) }, cur, done)
        PT.BOOL -> done(if (cur == "1") "0" else "1")
        PT.VAR -> variable(cur, done)
        PT.LIST -> list(p.label, cur, done); PT.DICT -> dict(p.label, cur, done)
        PT.APP -> app(done)
        PT.SHORTCUT -> pick(p.label, Store.all(a).filter { it.id != s.id }.map { Triple("${it.id}|${it.name}", it.name, a.badge(it.icon, tileColor(it.color))) }, cur, done)
        PT.SIM -> sim(done); PT.BT -> bt(done)
        PT.TIME -> { val t = Triggers.parseTime(cur) ?: java.time.LocalTime.of(8, 0); TimePickerDialog(a, { _, h, m -> done("%02d:%02d".format(h, m)) }, t.hour, t.minute, true).show() }
        PT.DAYS -> days(cur, done); PT.PLACE -> place(cur, done); PT.NFC -> nfc(done)
    } }

    private fun chips(v: List<Pair<String, String>>, tap: (String) -> Unit) = HorizontalScrollView(a).apply {
        isHorizontalScrollBarEnabled = false; addView(a.row { v.forEach { (r, n) -> addView(a.label(n, 14f, R.color.accent_text).apply { background = a.ripple(round(a.getColor(R.color.chip), a.dp(18)), a.dp(18)); gravity = Gravity.CENTER; minHeight = a.dp(38); pad(13, 6, 13, 6); maxLines = 1; isClickable = true; isFocusable = true; accessibilityDelegate = asButton; setOnClickListener { tap(r) } }, lp(W, W, r = a.dp(7))) } })
    }

    private fun text(title: String, cur: String, hint: String, number: Boolean, done: (String) -> Unit) { Sheet(a, title) { sh ->
        val e = TokenEdit(a, s).apply { styleField(hint.ifEmpty { if (number) "Nombre" else "Texte" }, if (number) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, false); if (number) keyListener = object : android.text.method.NumberKeyListener() { override fun getInputType() = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED; override fun getAcceptedChars() = "0123456789.,-".toCharArray(); override fun filter(src: CharSequence, st: Int, en: Int, d: Spanned, ds: Int, de: Int): CharSequence? = if (src.startsWith("{{")) null else super.filter(src, st, en, d, ds, de) } else { maxLines = 9; gravity = Gravity.TOP }; setText(cur); setSelection(length()) }
        addView(e, lp(M, W, b = a.dp(10))); addView(chips(vars()) { e.insert(it) }, lp(M, W, b = a.dp(12))); addView(a.button("OK") { sh.close(); done(e.text.toString()) }, lp(M, W)); sh.dialog.setOnShowListener { e.focusAndShow() }
    }.show() }

    private fun variable(cur: String, done: (String) -> Unit) { Sheet(a, "Nom de la variable") { sh ->
        val e = a.field(cur, "Total", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES); addView(e, lp(M, W, b = a.dp(10))); val k = s.actions.filter { it.type == "setvar" || it.type == "appendvar" }.mapNotNull { it.p["name"]?.ifBlank { null } }.distinct()
        if (k.isNotEmpty()) addView(chips(k.map { it to it }) { sh.close(); done(it) }, lp(M, W, b = a.dp(12))); addView(a.button("OK") { sh.close(); done(e.text.toString().replace(Regex("[{}|]"), "").trim()) }, lp(M, W)); sh.dialog.setOnShowListener { e.focusAndShow() }
    }.show() }

    private fun pick(title: String, l: List<Triple<String, String, View?>>, cur: String, done: (String) -> Unit) { Sheet(a, title) { sh ->
        if (l.isEmpty()) addView(a.label("Rien à choisir pour le moment.", 16f, R.color.text2).apply { pad(4, 0, 4, 16) })
        addView(MaxScroll(a, (a.resources.displayMetrics.heightPixels * .62).toInt()).apply { addView(a.card { l.forEachIndexed { i, (v, n, ic) -> if (i > 0) addView(a.line()); addView(a.item(n, null, ic, if (v == cur) a.iconView("check", a.getColor(R.color.accent_text)) else null) { sh.close(); done(v) }.also { if (v == cur) it.isSelected = true }) } }) })
    }.show() }

    private fun list(title: String, cur: String, done: (String) -> Unit) { val l = Packed.list(cur).toMutableList(); rows(title, { l.size }, { i -> a.item(Names.plain(l[i], s).ifBlank { "(vide)" }) to { again: () -> Unit -> text("Élément", l[i], "", false) { l[i] = it; again() } } }, { l.removeAt(it) }, { again -> text("Nouvel élément", "", "", false) { l.add(it); again() } }) { done(Packed.list(l)) } }
    private fun dict(title: String, cur: String, done: (String) -> Unit) { val l = Packed.dict(cur).toMutableList(); rows(title, { l.size }, { i -> a.item(Names.plain(l[i].first, s).ifBlank { "(clé vide)" }, Names.plain(l[i].second, s).ifBlank { "(vide)" }) to { again: () -> Unit -> pair(l[i]) { l[i] = it; again() } } }, { l.removeAt(it) }, { again -> pair("" to "") { l.add(it); again() } }) { done(Packed.dict(l)) } }
    private fun pair(c: Pair<String, String>, done: (Pair<String, String>) -> Unit) { Sheet(a, "Clé et valeur") { sh ->
        val k = TokenEdit(a, s).apply { styleField("Clé", InputType.TYPE_CLASS_TEXT, false); setText(c.first) }; val v = TokenEdit(a, s).apply { styleField("Valeur", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, false); maxLines = 5; setText(c.second) }; addView(k, lp(M, W, b = a.dp(8))); addView(v, lp(M, W, b = a.dp(10)))
        addView(chips(vars()) { r -> (if (k.hasFocus()) k else v).insert(r) }, lp(M, W, b = a.dp(12))); addView(a.button("OK") { sh.close(); done(k.text.toString() to v.text.toString()) }, lp(M, W)); sh.dialog.setOnShowListener { (if (c.first.isEmpty()) k else v).focusAndShow() }
    }.show() }

    private fun rows(title: String, n: () -> Int, row: (Int) -> Pair<LinearLayout, (() -> Unit) -> Unit>, del: (Int) -> Unit, add: (() -> Unit) -> Unit, done: () -> Unit) { Sheet(a, title, onClose = done) { sh ->
        val box = a.card {}; fun fill() { box.removeAllViews(); for (i in 0 until n()) { if (i > 0) box.addView(a.line()); val (v, tap) = row(i); v.background = a.ripple(null, 0); v.setOnClickListener { tap { fill() } }; v.addView(a.iconButton("close", "Supprimer") { del(i); fill() }); box.addView(v) }; if (n() == 0) box.addView(a.item("Aucun élément")) }
        fill(); addView(MaxScroll(a, (a.resources.displayMetrics.heightPixels * .5).toInt()).apply { addView(box) }, lp(M, W, b = a.dp(12))); addView(a.row { addView(a.button("Ajouter", false) { add { fill() } }, lp(0, W, 1f, r = a.dp(5))); addView(a.button("OK") { sh.close() }, lp(0, W, 1f, l = a.dp(5))) })
    }.show() }

    private fun app(done: (String) -> Unit) { Sheet(a, "Choisir une app", tall = true) { sh ->
        val search = a.field("", "Rechercher"); addView(search, lp(M, W, b = a.dp(10))); val lv = ListView(a).apply { divider = null; background = round(a.getColor(R.color.card), a.dp(16)); clipToOutline = true }; addView(lv, lp(M, 0, 1f))
        class App(val pkg: String, val name: String, val info: android.content.pm.ResolveInfo); var all = emptyList<App>(); var shown = all; val pm = a.packageManager
        val ad = object : BaseAdapter() {
            override fun getCount() = shown.size; override fun getItem(i: Int) = shown[i]; override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, v: View?, g: ViewGroup?): View { val r = v ?: a.item(" ", null, ImageView(a).apply { layoutParams = lp(a.dp(34), a.dp(34)) }); ((r as LinearLayout).getChildAt(0) as ImageView).setImageDrawable(shown[i].info.loadIcon(pm)); ((r.getChildAt(1) as LinearLayout).getChildAt(0) as TextView).text = shown[i].name; return r }
        }
        lv.adapter = ad; lv.setOnItemClickListener { _, _, i, _ -> sh.close(); done("${shown[i].pkg}|${shown[i].name}") }
        fun f() { val q = fold(search.text.toString()); shown = if (q.isEmpty()) all else all.filter { fold(it.name).contains(q) }; ad.notifyDataSetChanged() }; search.onText { f() }
        Thread { val l = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).map { App(it.activityInfo.packageName, it.loadLabel(pm).toString(), it) }.distinctBy { it.pkg }.sortedBy { fold(it.name) }; a.runOnUiThread { all = l; f() } }.start()
    }.show() }

    private fun need(x: Access, f: () -> Unit) { if (x.granted(a)) f() else a.confirm(x.label, "${x.why}. Autorisez cet accès, puis touchez de nouveau ce champ.", "Autoriser") { x.request(a) } }
    private fun sim(done: (String) -> Unit) = need(Access.PHONE) { pick("SIM pour les données", Sys.sims(a).map { Triple("${it.first}|${it.second}", it.second, a.iconView("sim_card", a.getColor(R.color.text2))) }, "", done) }
    @android.annotation.SuppressLint("MissingPermission") private fun bt(done: (String) -> Unit) = need(Access.BLUETOOTH) { pick("Appareil Bluetooth", listOf(Triple("*|un appareil Bluetooth", "N'importe lequel", a.iconView("bluetooth", a.getColor(R.color.text2)))) + (a.getSystemService(BluetoothManager::class.java).adapter?.bondedDevices ?: emptySet()).map { Triple("${it.address}|${it.alias ?: it.name ?: it.address}", it.alias ?: it.name ?: it.address, a.iconView("bluetooth", a.getColor(R.color.text2))) }, "", done) }

    private fun days(cur: String, done: (String) -> Unit) { Sheet(a, "Jours") { sh ->
        val on = cur.toHashSet(); val r = a.row {}; val n = listOf("L", "M", "M", "J", "V", "S", "D"); val full = listOf("Lundi", "Mardi", "Mercredi", "Jeudi", "Vendredi", "Samedi", "Dimanche")
        fun draw() { r.removeAllViews(); n.forEachIndexed { i, t -> val k = '1' + i; val sel = k in on; r.addView(a.label(t, 16f, if (sel) R.color.on_accent else R.color.text, true).apply { gravity = Gravity.CENTER; background = a.ripple(round(a.getColor(if (sel) R.color.accent else R.color.card), a.dp(22)), a.dp(22)); contentDescription = full[i]; isSelected = sel; setOnClickListener { if (!on.remove(k)) on.add(k); draw() } }, lp(0, a.dp(44), 1f, l = a.dp(3), r = a.dp(3))) } }
        draw(); addView(r, lp(M, W, b = a.dp(16))); addView(a.button("OK") { sh.close(); done(on.sorted().joinToString("")) }, lp(M, W))
    }.show() }

    private fun place(cur: String, done: (String) -> Unit) { Sheet(a, "Lieu") { sh ->
        val o = Triggers.place(cur); var at: Pair<Double, Double>? = o?.let { it.lat to it.lon }; val name = a.field(Packed.label(cur).takeIf { cur.contains('|') } ?: "", "Nom (Maison, Bureau…)", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES); val addr = a.field("", "Adresse ou latitude, longitude"); val info = a.label(if (at == null) "Cherchez une adresse ou utilisez votre position." else "%.5f, %.5f".format(java.util.Locale.ROOT, at!!.first, at!!.second), 14f, R.color.text2).apply { pad(4, 8, 4, 8) }; var radius = o?.radius?.toInt() ?: 150
        fun find(f: () -> Map<String, Any?>) { info.text = "Recherche…"; Thread { try { val m = f(); val la = Values.number(m["latitude"])!!; val lo = Values.number(m["longitude"])!!; a.runOnUiThread { at = la to lo; info.text = Values.text(m["adresse"]).ifBlank { "%.5f, %.5f".format(java.util.Locale.ROOT, la, lo) } } } catch (e: Exception) { a.runOnUiThread { info.text = e.message } } }.start() }
        addView(name, lp(M, W, b = a.dp(8))); addView(addr, lp(M, W, b = a.dp(8)))
        addView(a.row { addView(a.button("Chercher", false) { val q = addr.text.toString(); find { Geo.point(a, q).let { mapOf("latitude" to it.latitude, "longitude" to it.longitude, "adresse" to q) } } }, lp(0, W, 1f, r = a.dp(5))); addView(a.button("Ma position", false) { need(Access.LOCATION) { find { Geo.map(Geo.here(a), null) } } }, lp(0, W, 1f, l = a.dp(5))) }); addView(info)
        val rl = a.label("Rayon : $radius m", 15f); addView(rl.apply { pad(4, 4, 4, 0) }); addView(android.widget.SeekBar(a).apply { max = 19; progress = (radius - 50) / 50; contentDescription = "Rayon"; setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener { override fun onProgressChanged(b: android.widget.SeekBar?, v: Int, u: Boolean) { radius = 50 + v * 50; rl.text = "Rayon : $radius m" }; override fun onStartTrackingTouch(b: android.widget.SeekBar?) {}; override fun onStopTrackingTouch(b: android.widget.SeekBar?) {} }) }, lp(M, a.dp(44), b = a.dp(8)))
        addView(a.button("OK") { val p = at; if (p == null) info.text = "Choisissez d'abord un lieu." else { sh.close(); done("${p.first},${p.second},$radius|${name.text.toString().trim().replace("|", "").ifEmpty { "ce lieu" }}") } }, lp(M, W))
    }.show() }

    private fun nfc(done: (String) -> Unit) { val n = NfcAdapter.getDefaultAdapter(a); if (n == null) { a.toast("Ce téléphone n'a pas de NFC"); return }; if (!n.isEnabled) { a.toast("Activez le NFC"); try { a.startActivity(Intent(android.provider.Settings.ACTION_NFC_SETTINGS)) } catch (_: Exception) {}; return }
        var sh: Sheet? = null; sh = Sheet(a, "Approchez l'étiquette", onClose = { n.disableReaderMode(a) }) { addView(a.label("Tenez l'étiquette NFC contre le dos du téléphone.", 16f, R.color.text2).apply { pad(4, 0, 4, 24) }) }.show()
        n.enableReaderMode(a, { t -> val id = NfcActivity.hex(t.id); a.runOnUiThread { sh?.close(); a.input("Nom de l'étiquette", "", "Table de nuit") { done("$id|${it.replace("|", "").ifEmpty { "NFC ${id.takeLast(4)}" }}") } } }, NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK, null)
    }

    companion object { val NO_OUTPUT = setOf("comment", "nothing", "wait", "stop", "alert", "notify", "volume", "ringer", "dnd", "brightness", "rotation", "timeout", "torch", "vibrate", "dark", "saver", "nightlight", "aod", "a11yset", "fontsize", "setting", "lock", "global", "tap", "power", "wallpaper", "hotspot", "datasim", "data", "wifi", "bluetooth", "airplane", "nfc", "gps", "wireguard", "settings", "open", "kill", "intent", "media", "speak", "sound", "alarm", "timer", "sms", "call", "email", "share", "caladd", "url", "search", "route", "clipset", "store_del") }
}

fun fold(s: String): String = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").replace('’', '\'').trim()
fun EditText.onText(f: () -> Unit) = addTextChangedListener(object : TextWatcher { override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, n: Int) {}; override fun onTextChanged(t: CharSequence?, a: Int, b: Int, n: Int) {}; override fun afterTextChanged(e: Editable) = f() })
