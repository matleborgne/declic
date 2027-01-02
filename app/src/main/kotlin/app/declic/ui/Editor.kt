package app.declic.ui

import android.os.Bundle
import android.text.InputType
import android.text.method.LinkMovementMethod
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.declic.R
import app.declic.actions.Cat
import app.declic.actions.Def
import app.declic.actions.PT
import app.declic.actions.Param
import app.declic.actions.Registry
import app.declic.auto.Outcome
import app.declic.auto.Runner
import app.declic.auto.Triggers
import app.declic.core.Action
import app.declic.core.Flow
import app.declic.core.Shortcut
import app.declic.core.Trigger
import app.declic.core.Values
import app.declic.sys.Access
import app.declic.sys.Store
import org.json.JSONObject

class EditorActivity : Screen() {
    private lateinit var s: Shortcut; private var isNew = false; private val undo = ArrayList<String>()
    private lateinit var head: LinearLayout; private lateinit var list: LinearLayout; private lateinit var sc: ScrollView; private lateinit var extra: LinearLayout
    private val open = HashSet<String>(); private var bad: String? = null; private var active: String? = null; private val cards = HashMap<String, View>()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); val saved = b?.getString("json")
        s = if (saved != null) Shortcut.from(JSONObject(saved)) else intent.getStringExtra("id")?.let { Store.get(this, it) }?.let { Shortcut.from(it.json()) } ?: Shortcut(color = (PALETTE.indices).random()).also { isNew = true; intent.getStringExtra("trigger")?.let { t -> it.name = "Nouvelle automatisation"; it.triggers.add(Trigger(t).also { x -> Triggers.all[t]?.defaults(x.p) }) } }
        bad = intent.getStringExtra("error"); head = row { pad(6, 6, 6, 6) }; extra = col {}; list = col {}
        sc = ScrollView(this).apply { clipToPadding = false; scrollBarStyle = View.SCROLLBARS_OUTSIDE_OVERLAY; pad(12, 0, 12, 24); addView(col { addView(extra); addView(list) }) }
        setContentView(col { setBackgroundColor(getColor(R.color.bg)); insets(); addView(head); addView(sc, lp(M, 0, 1f)); addView(FrameLayout(context).apply { pad(12, 8, 12, 10); addView(button("Ajouter une action") { add(s.actions.size) }.also { it.id = R.id.empty }) }, lp(M, W)) })
        draw(); bad?.let { id -> list.post { cards[id]?.let { sc.smoothScrollTo(0, it.top) } } }
    }
    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); o.putString("json", s.json().toString()) }
    override fun onResume() { super.onResume(); drawExtra() }
    override fun onPause() { super.onPause(); save() }
    override fun onRequestPermissionsResult(r: Int, p: Array<String>, g: IntArray) { super.onRequestPermissionsResult(r, p, g); drawExtra() }

    private fun save() { if (isNew && s.actions.isEmpty() && s.triggers.isEmpty()) return; if (Store.get(this, s.id)?.json()?.toString() == s.json().toString()) return; if (!isNew && Store.get(this, s.id) == null) return; isNew = false; Store.put(this, Shortcut.from(s.json())) }
    private fun change(f: () -> Unit) { undo.add(s.json().toString()); if (undo.size > 60) undo.removeAt(0); f(); bad = null; draw() }
    private fun draw() { drawHead(); drawExtra(); drawList() }

    private fun drawHead() {
        head.removeAllViews(); head.addView(iconButton("arrow_back", "Retour", getColor(R.color.text)) { finish() })
        head.addView(row { addView(badge(s.icon, tileColor(s.color), 32)); addView(label(s.name, 17f, bold = true, lines = 1), lp(0, W, 1f, l = dp(10))); addView(iconView("expand_more", getColor(R.color.text2), 20)); minimumHeight = dp(48); pad(6, 4, 6, 4); background = ripple(null, dp(12)); contentDescription = "${s.name}. Modifier le nom et l'icône"; setOnClickListener { details() } }, lp(0, W, 1f))
        if (undo.isNotEmpty()) head.addView(iconButton("undo", "Annuler la modification") { s = Shortcut.from(JSONObject(undo.removeAt(undo.size - 1))); draw() })
        val run = Runner.active.containsKey(s.id); head.addView(iconButton(if (run) "stop_circle" else "play_arrow", if (run) "Arrêter" else "Exécuter", getColor(R.color.accent_text)) { if (run) Runner.active[s.id]?.cancel() else play() })
    }

    private fun play() {
        if (s.actions.isEmpty()) { toast("Ajoutez d'abord une action"); return }
        save(); bad = null; Runner.start(this, s, null, { id -> if (active != id) { val o = active; active = id; cards[o]?.let { mark(it, o!!) }; cards[id]?.let { mark(it, id) } } }) { o -> active = null; if (o is Outcome.Failed) { bad = o.actionId; Sheet(this, "Le raccourci s'est arrêté") { sh -> addView(label(o.message, 16f, R.color.text2).apply { pad(4, 0, 4, 18); setTextIsSelectable(true) }); addView(button("OK") { sh.close() }, lp(M, W)) }.show(); bad?.let { id -> cards[id]?.let { sc.smoothScrollTo(0, it.top) } } } else if (o is Outcome.Done) toast(Values.text(o.value).let { if (it.isBlank()) "Terminé" else "Terminé : ${it.take(80)}" }); drawHead(); drawList() }
        drawHead()
    }

    private fun guided() = s.actions.any { Registry[it.type]?.guided == true }
    private fun needs(): List<Access> = (s.actions.flatMap { Registry[it.type]?.needs ?: emptyList() } + s.triggers.flatMap { Triggers.all[it.type]?.needs ?: emptyList() } + (if (s.triggers.isNotEmpty()) listOf(Access.NOTIFY, Access.BATTERY) + (if (guided()) listOf(Access.OVERLAY) else emptyList()) else emptyList())).distinct().filter { !it.granted(this) }

    private fun drawExtra() {
        extra.removeAllViews(); val n = needs()
        if (n.isNotEmpty()) extra.addView(col { background = round(getColor(R.color.warn_bg), dp(16)); pad(14, 12, 8, 6); addView(label("À autoriser pour que ce raccourci fonctionne", 14.5f, R.color.warn_text, true)); n.forEach { x -> addView(row { minimumHeight = dp(52); pad(0, 6, 0, 6); addView(col { addView(label(x.label, 15f, R.color.warn_text)); addView(label(x.why, 13f, R.color.warn_text)) }, lp(0, W, 1f)); addView(label("Autoriser", 15f, R.color.warn_text, true).apply { pad(12, 12, 10, 12); background = ripple(null, dp(10)); accessibilityDelegate = asButton; contentDescription = "Autoriser : ${x.label}"; setOnClickListener { x.request(this@EditorActivity) } }) }) }; if (n.any { it.restricted }) addView(label("Si Android grise un réglage : fiche de l'app Déclic, menu ⋮, « Autoriser les paramètres restreints ».", 13f, R.color.warn_text).apply { pad(0, 4, 6, 8) }) }, lp(M, W, b = dp(6)))
        if (guided() && !Access.A11Y.granted(this)) extra.addView(card { val n = s.actions.count { Registry[it.type]?.guided == true }; addView(item(if (n == 1) "Une action demandera un geste" else "$n actions demanderont un geste", "Déclic ouvre l'écran des Paramètres, vous touchez l'interrupteur, et le raccourci continue. Aucun accès sensible.", iconView("touch_app", getColor(R.color.accent_text))) { confirm("Laisser Déclic faire le geste ?", "Le service d'accessibilité de Déclic touche l'interrupteur à votre place. C'est un accès puissant : il permet de lire et de toucher tout l'écran, et GrapheneOS déconseille de l'accorder sans nécessité.", "Ouvrir le réglage") { Access.A11Y.request(this@EditorActivity) } }) }, lp(M, W, t = dp(4), b = dp(2)))
        extra.addView(section("Lancer automatiquement")); extra.addView(card {
            s.triggers.toList().forEach { t -> val d = Triggers.all[t.type] ?: return@forEach; addView(row { pad(12, 8, 8, 8); addView(badge(d.icon, d.cat.color.toInt(), 30)); addView(phrase(d, t.p, -1), lp(0, W, 1f, l = dp(12), r = dp(6))); addView(toggle(t.enabled, d.title) { v -> change { t.enabled = v } }) }); hidden(d, t.p, -1)?.let { addView(it) }
                addView(row { pad(54, 0, 8, 6); addView(label(if (t.confirm) "Demander avant d'exécuter" else "Exécuter immédiatement", 14f, R.color.accent_text).apply { pad(0, 10, 12, 10); background = ripple(null, dp(8)); accessibilityDelegate = asButton; setOnClickListener { change { t.confirm = !t.confirm } } }, lp(0, W, 1f)); addView(iconButton("delete", "Supprimer l'automatisation") { change { s.triggers.remove(t) } }) }); addView(line()) }
            addView(item("Ajouter une automatisation", if (s.triggers.isEmpty()) "Voiture, app ouverte, lieu, heure, Wi-Fi…" else null, iconView("add", getColor(R.color.accent_text))) { pickTrigger { d -> change { s.triggers.add(Trigger(d.id).also { d.defaults(it.p) }) } } })
        }); extra.addView(section("Actions"))
    }

    private fun phrase(d: Def, p: MutableMap<String, String>, at: Int) = label("", 16f).apply { text = Names.phrase(context, d, p, s) { x -> edit(x, p, at) }; movementMethod = LinkMovementMethod.getInstance(); setLineSpacing(dp(7).toFloat(), 1f); highlightColor = 0; pad(0, 5, 0, 5) }
    private fun edit(x: Param, p: MutableMap<String, String>, at: Int) = ParamEditor(this, s, at).edit(x, p[x.key] ?: "") { v -> if (v != (p[x.key] ?: "")) change { p[x.key] = v } }

    /** Paramètres absents de la phrase, affichés en lignes. */
    private fun hidden(d: Def, p: MutableMap<String, String>, at: Int): View? {
        val l = d.params.filter { it.visible(p) && !d.phrase.contains("{${it.key}}") }; if (l.isEmpty()) return null
        return col { l.forEach { x -> addView(row { minimumHeight = dp(46); pad(54, 2, 12, 2); addView(label(x.label, 15f, R.color.text2), lp(0, W, 1f)); if (x.type == PT.BOOL) addView(toggle(p[x.key] == "1", x.label) { v -> change { p[x.key] = if (v) "1" else "0" } }) else { addView(label(p[x.key]?.takeIf { it.isNotEmpty() && it != "[]" }?.let { Names.value(context, x, it, s) } ?: "—", 15f, R.color.accent_text, lines = 1).apply { gravity = Gravity.END; maxWidth = dp(190) }); background = ripple(null, 0); setOnClickListener { edit(x, p, at) } } }) } }
    }

    private fun mark(v: View, id: String) { v.background = round(getColor(R.color.card), dp(16), if (id == bad) getColor(R.color.danger) else if (id == active) getColor(R.color.accent) else 0, dp(2)) }

    private fun drawList() {
        list.removeAllViews(); cards.clear(); val dep = Flow.depths(s.actions)
        if (s.actions.isEmpty()) list.addView(label("Les actions s'exécutent de haut en bas. Ajoutez la première pour commencer.", 15f, R.color.text2).apply { gravity = Gravity.CENTER; pad(24, 28, 24, 28) })
        s.actions.forEachIndexed { i, a -> list.addView(cardOf(a, i), lp(M, W, l = dp(minOf(dep[i], 5) * 14), b = dp(8))) }
    }

    private fun cardOf(a: Action, i: Int): View {
        val d: Def? = Registry[a.type]; val end = a.type in Flow.CLOSE; val body = d != null && (a.type == "text" || a.type == "comment")
        return col {
            clipToOutline = true; mark(this, a.id); cards[a.id] = this
            addView(row {
                pad(12, if (end) 2 else 8, 2, if (end) 2 else 8)
                if (d == null) addView(label("Action inconnue : ${a.type}", 16f, R.color.danger), lp(0, W, 1f)) else { addView(badge(d.icon, d.cat.color.toInt(), if (end) 24 else 30)); addView(if (body || end || a.type == "else") label(if (end || a.type == "else") d.phrase else d.title, 16f, if (end) R.color.text2 else R.color.text, !end) else phrase(d, a.p, i), lp(0, W, 1f, l = dp(12), r = dp(2))) }
                addView(iconButton("more_vert", "Options de l'action") { options(a, i) }); addView(iconButton("drag_indicator", "Déplacer. Options : monter, descendre", getColor(R.color.text3)) { options(a, i) }.apply { layoutParams = lp(dp(36), dp(44)); setOnTouchListener(Drag(a)) })
            })
            if (body) addView(label(a.p["text"]?.takeIf { it.isNotEmpty() }?.let { tokens(it) } ?: "Touchez pour écrire", 16f, if (a.p["text"].isNullOrEmpty()) R.color.text3 else R.color.text, lines = 8).apply { background = ripple(round(getColor(R.color.bg), dp(10)), dp(10)); pad(12, 10, 12, 10); setOnClickListener { edit(d!!.params[0], a.p, i) } }, lp(M, W, l = dp(12), r = dp(12), b = dp(12)))
            else if (d != null) hidden(d, a.p, i)?.let { h -> val o = a.id in open; addView(label(if (o) "Masquer les options" else "Plus d'options", 14f, R.color.accent_text).apply { pad(54, 4, 12, 12); background = ripple(null, 0); accessibilityDelegate = asButton; setOnClickListener { if (!open.remove(a.id)) open.add(a.id); drawList() } }, lp(M, W)); if (o) addView(h, lp(M, W, b = dp(6))) }
            if (a.type == "if" || a.type == "menu") addView(label(if (a.type == "if") "Ajouter « Sinon si »" else "Ajouter une option", 14f, R.color.accent_text).apply { pad(54, 4, 12, 12); background = ripple(null, 0); accessibilityDelegate = asButton; setOnClickListener { change { val k = s.actions.indexOfFirst { it.group == a.group && it.type == (if (a.type == "if") "else" else "endmenu") }.let { if (it < 0) s.actions.indexOfFirst { x -> x.group == a.group && x.type == "endif" } else it }; s.actions.add(k, Action(if (a.type == "if") "elif" else "case", group = a.group).also { if (a.type == "if") it.p["op"] = "eq" else it.p["title"] = "Option" }) } } }, lp(M, W))
        }
    }
    private fun tokens(t: String): CharSequence = android.text.SpannableStringBuilder(t).also { b -> app.declic.core.Run.TOKEN.findAll(t).forEach { m -> b.setSpan(Chip(Names.token(m.groupValues[1], s), getColor(R.color.chip), getColor(R.color.accent_text), dp(7)), m.range.first, m.range.last + 1, 33) } }

    private fun options(a: Action, i: Int) {
        val o = ArrayList<Triple<String, String, () -> Unit>>(); val title = Registry[a.type]?.title
        fun move(k: Int) = s.actions.toMutableList().also { it.add(k, it.removeAt(i)) }.takeIf { Flow.valid(it) }
        o.add(Triple("add", "Insérer une action après") { add(i + 1) }); if (!Flow.isStructural(a.type)) o.add(Triple("content_copy", "Dupliquer") { change { Flow.duplicate(s.actions, a) } })
        if (i > 0) move(i - 1)?.let { m -> o.add(Triple("arrow_upward", "Monter") { change { s.actions.clear(); s.actions.addAll(m) } }) }; if (i < s.actions.size - 1) move(i + 1)?.let { m -> o.add(Triple("arrow_downward", "Descendre") { change { s.actions.clear(); s.actions.addAll(m) } }) }
        if (a.type !in Flow.CLOSE) o.add(Triple("delete", if (a.type in Flow.OPEN) "Supprimer le bloc, garder son contenu" else "Supprimer") { change { if (a.type == "elif" || a.type == "else") s.actions.remove(a) else Flow.remove(s.actions, a) } })
        menu(title, *o.toTypedArray())
    }

    /** Déplacement par la poignée : la position visée n'est acceptée que si les blocs restent bien formés. */
    private inner class Drag(val a: Action) : View.OnTouchListener {
        private var y0 = 0f; private var moving = false; private var target = -1; private val bar = View(this@EditorActivity).apply { background = round(getColor(R.color.accent), dp(2)) }
        override fun onTouch(h: View, e: MotionEvent): Boolean {
            val card = cards[a.id] ?: return false; val i = s.actions.indexOf(a)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { y0 = e.rawY; moving = false; target = i; h.parent.requestDisallowInterceptTouchEvent(true); return true }
                MotionEvent.ACTION_MOVE -> {
                    val dy = e.rawY - y0; if (!moving && Math.abs(dy) < dp(6)) return true; if (!moving) { moving = true; card.elevation = dp(8).toFloat(); card.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS) }
                    card.translationY = dy; val p = IntArray(2); sc.getLocationOnScreen(p); if (e.rawY < p[1] + dp(70)) { sc.scrollBy(0, -dp(10)) } else if (e.rawY > p[1] + sc.height - dp(70)) sc.scrollBy(0, dp(10))
                    val mid = card.top + card.translationY + card.height / 2; var k = 0; for (j in s.actions.indices) if (j != i) { val v = cards[s.actions[j].id]!!; if (v.top + v.height / 2 < mid) k++ }
                    if (Flow.valid(s.actions.toMutableList().also { it.add(k, it.removeAt(i)) })) { target = k; s.actions.filter { it !== a }.forEachIndexed { j, x -> val v = cards[x.id]!!; v.translationY = (if (i < k && s.actions.indexOf(x) in (i + 1)..k) -(card.height + dp(8)) else if (i > k && j >= k && s.actions.indexOf(x) < i) card.height + dp(8) else 0).toFloat() } }; return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { if (!moving) { if (e.actionMasked == MotionEvent.ACTION_UP) h.performClick() } else if (target != i && e.actionMasked == MotionEvent.ACTION_UP) change { s.actions.add(target, s.actions.removeAt(i)) } else drawList(); return true }
            }
            return false
        }
    }

    private fun add(at: Int) { pickAction { d -> change { val n = Flow.create(d.id); n.forEach { x -> Registry[x.type]?.defaults(x.p) }; val first = n[0]; prefill(first, at); s.actions.addAll(at, n); if (at == s.actions.size - n.size) sc.post { sc.fullScroll(View.FOCUS_DOWN) } } } }

    /** Comme dans Raccourcis, une nouvelle action reprend le résultat de la précédente. */
    private fun prefill(a: Action, at: Int) {
        val prev = s.actions.getOrNull(at - 1) ?: return; if (prev.type in ParamEditor.NO_OUTPUT || Flow.isStructural(prev.type) || prev.type in Flow.OPEN) return
        val k = mapOf("show" to "text", "each" to "list", "choose" to "list", "get" to "dict", "count" to "x", "item" to "list", "combine" to "list", "filter" to "list", "setvar" to "value", "clipset" to "x", "share" to "x", "speak" to "text", "save" to "x", "image" to "img", "pdf" to "x", "parse" to "text", "if" to "a", "replace" to "text", "split" to "text", "qrread" to "img", "collage" to "imgs", "round" to "n", "fmtdate" to "d", "notify" to "text", "store_set" to "value", "unzip" to "x", "zip" to "x")[a.type] ?: return
        a.p[k] = "{{out:${prev.id}}}"
    }

    private fun details() { var name = s.name; var icon = s.icon; var color = s.color; var folder = s.folder; var share = s.inShare
        Sheet(this, "Nom et icône", tall = true, onClose = { if (name != s.name || icon != s.icon || color != s.color || folder != s.folder || share != s.inShare) change { s.name = name.trim().ifEmpty { "Sans nom" }; s.icon = icon; s.color = color; s.folder = folder; s.inShare = share } }) { sh ->
            val e = field(name, "Nom", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES); e.onText { name = e.text.toString() }; addView(e, lp(M, W, b = dp(12)))
            val fl = item("Dossier", folder.ifEmpty { "Aucun" }, iconView("folder", getColor(R.color.text2))) {}; fl.background = ripple(null, 0); fl.setOnClickListener { val fs = Store.all(context).map { it.folder }.filter { it.isNotEmpty() }.distinct(); val set = { f: String -> folder = f; ((fl.getChildAt(1) as LinearLayout).getChildAt(1) as TextView).text = f.ifEmpty { "Aucun" } }
                menu("Dossier", Triple("block", "Aucun") { set("") }, *fs.map { f -> Triple("folder", f) { set(f) } }.toTypedArray(), Triple("add", "Nouveau dossier") { input("Nouveau dossier", "", "Nom") { if (it.isNotEmpty()) set(it) } }) }
            addView(card { addView(fl); addView(line()); addView(item("Afficher dans la feuille de partage", "Le contenu partagé devient l'entrée du raccourci", iconView("share", getColor(R.color.text2)), toggle(share, "Feuille de partage") { share = it })) }, lp(M, W, b = dp(14)))
            val grid = Wrap(context, dp(8)); val cols = Wrap(context, dp(8)); fun draw() {
                cols.removeAllViews(); PALETTE.indices.forEach { k -> cols.addView(FrameLayout(context).apply { background = round(tileColor(k), dp(22)); if (k == Math.floorMod(color, PALETTE.size)) addView(iconView("check", -1), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)); minimumWidth = dp(44); minimumHeight = dp(44); contentDescription = "Couleur ${k + 1}"; isSelected = k == color; setOnClickListener { color = k; draw() } }) }
                grid.removeAllViews(); ICONS.forEach { n -> grid.addView(FrameLayout(context).apply { val on = n == icon; background = ripple(round(if (on) tileColor(color) else getColor(R.color.card), dp(12)), dp(12)); addView(iconView(n, if (on) -1 else getColor(R.color.text2)), FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER)); minimumWidth = dp(48); minimumHeight = dp(48); contentDescription = "Icône ${n.replace('_', ' ')}"; isSelected = on; setOnClickListener { icon = n; draw() } }) }
            }; draw(); addView(ScrollView(context).apply { addView(col { addView(cols, lp(M, W, b = dp(14))); addView(grid, lp(M, W)) }) }, lp(M, 0, 1f, b = dp(10))); addView(button("OK") { sh.close() }, lp(M, W))
        }.show()
    }
}

/** Catalogue d'actions avec recherche et catégories. */
fun Screen.pickAction(done: (Def) -> Unit) = pickDef("Ajouter une action", Registry.all.values.filter { !Flow.isStructural(it.id) }, listOf("if", "setvar", "text", "ask", "notify", "http", "open", "ringer", "hotspot", "datasim"), done)
fun Screen.pickTrigger(done: (Def) -> Unit) = pickDef("Lancer quand…", Triggers.all.values.toList(), emptyList(), done)

private fun Screen.pickDef(title: String, all: List<Def>, suggested: List<String>, done: (Def) -> Unit) { Sheet(this, title, tall = true) { sh ->
    val q = field("", "Rechercher"); addView(q, lp(M, W, b = dp(10))); var cat: Cat? = null; val cats = all.map { it.cat }.distinct(); val bar = row {}; val box = col {}; val sv = ScrollView(context).apply { addView(box) }
    fun rows(l: List<Def>) = card { l.forEachIndexed { i, d -> if (i > 0) addView(line()); addView(item(d.title, null, badge(d.icon, d.cat.color.toInt(), 32), if (d.guided && !app.declic.auto.A11y.on) label("1 geste", 12f, R.color.text2).apply { background = round(getColor(R.color.bg), dp(8)); pad(8, 3, 8, 3) } else null) { sh.close(); done(d) }) } }
    fun fill() { box.removeAllViews(); val t = fold(q.text.toString()); if (t.isNotEmpty()) { val w = t.split(' '); val r = all.filter { d -> val h = fold("${d.title} ${d.keywords} ${d.cat.label}"); w.all { h.contains(it) } }.sortedBy { if (fold(it.title).startsWith(t)) 0 else if (fold(it.title).contains(t)) 1 else 2 }; if (r.isEmpty()) box.addView(label("Aucune action ne correspond.", 16f, R.color.text2).apply { pad(4, 20, 4, 20) }) else box.addView(rows(r)) } else if (cat != null) box.addView(rows(all.filter { it.cat == cat })) else { if (suggested.isNotEmpty()) { box.addView(section("Suggestions")); box.addView(rows(suggested.mapNotNull { x -> all.firstOrNull { it.id == x } })) }; cats.forEach { c -> if (cats.size > 1) box.addView(section(c.label)); box.addView(rows(all.filter { it.cat == c })) } }; sv.scrollTo(0, 0) }
    fun tabs() { bar.removeAllViews(); (listOf<Cat?>(null) + cats).forEach { c -> val on = c == cat; bar.addView(label(c?.label ?: "Tout", 14.5f, if (on) R.color.on_accent else R.color.text, true).apply { background = ripple(round(getColor(if (on) R.color.accent else R.color.card), dp(18)), dp(18)); gravity = Gravity.CENTER; minHeight = dp(38); pad(14, 6, 14, 6); isSelected = on; accessibilityDelegate = asButton; setOnClickListener { cat = c; tabs(); fill() } }, lp(W, W, r = dp(7))) } }
    if (cats.size > 1) { tabs(); addView(android.widget.HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(bar) }, lp(M, W, b = dp(4))) }; q.onText { fill() }; fill(); addView(sv, lp(M, 0, 1f))
}.show() }
