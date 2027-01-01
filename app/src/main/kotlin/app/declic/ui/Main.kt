package app.declic.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import app.declic.R
import app.declic.actions.readMax
import app.declic.auto.Core
import app.declic.auto.Outcome
import app.declic.auto.Runner
import app.declic.auto.Triggers
import app.declic.core.Shortcut
import app.declic.core.newId
import app.declic.sys.Access
import app.declic.sys.Gallery
import app.declic.sys.Shell
import app.declic.sys.Store
import rikka.shizuku.Shizuku

class MainActivity : Screen() {
    private var tab = 0; private var query = ""; private var folder = ""; private lateinit var body: FrameLayout; private lateinit var nav: LinearLayout
    private val grant = Shizuku.OnRequestPermissionResultListener { _, r -> if (r == 0) unlock(); runOnUiThread { draw() } }
    private val alive = Shizuku.OnBinderReceivedListener { runOnUiThread { if (tab == 3) draw() } }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); tab = b?.getInt("tab") ?: intent.getIntExtra("tab", 0); body = FrameLayout(this); nav = row { setBackgroundColor(getColor(R.color.card)); insets(top = false) }
        setContentView(col { setBackgroundColor(getColor(R.color.bg)); addView(body, lp(M, 0, 1f)); addView(nav, lp(M, W)) }); Shizuku.addRequestPermissionResultListener(grant); Shizuku.addBinderReceivedListenerSticky(alive)
    }
    override fun onDestroy() { Shizuku.removeRequestPermissionResultListener(grant); Shizuku.removeBinderReceivedListener(alive); super.onDestroy() }
    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); o.putInt("tab", tab) }
    override fun onResume() { super.onResume(); draw(); Core.sync(this) }
    override fun onRequestPermissionsResult(r: Int, p: Array<String>, g: IntArray) { super.onRequestPermissionsResult(r, p, g); draw() }
    @Deprecated("") override fun onBackPressed() { if (tab != 0) { tab = 0; draw() } else super.onBackPressed() }

    /** Une fois autorisé, Shizuku accorde à l'app le droit durable d'écrire les réglages sécurisés. */
    private fun unlock() = Thread { try { Shell.exec("pm grant $packageName android.permission.WRITE_SECURE_SETTINGS") } catch (_: Exception) {} }.start()

    private fun draw() {
        nav.removeAllViews(); listOf("widgets" to "Raccourcis", "schedule" to "Automatisations", "auto_awesome" to "Galerie", "settings" to "Réglages").forEachIndexed { i, (ic, t) -> val on = i == tab; val c = if (on) R.color.accent_text else R.color.text2
            nav.addView(col { gravity = Gravity.CENTER; pad(2, 8, 2, 8); addView(FrameLayout(context).apply { if (on) background = round(getColor(R.color.chip), dp(16)); addView(iconView(ic, getColor(c)), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)) }, lp(dp(56), dp(32))); addView(label(t, 12f, c, on, 1).apply { pad(0, 3, 0, 0); gravity = Gravity.CENTER; setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, (if (resources.configuration.screenWidthDp < 400) 11f else 12f) * minOf(1.1f, resources.configuration.fontScale)) }, lp(M, W)); background = ripple(null, 0); isSelected = on; contentDescription = t; accessibilityDelegate = asButton; setOnClickListener { if (tab != i) { tab = i; draw() } } }, lp(0, W, 1f)) }
        val y = (body.getChildAt(0) as? ScrollView)?.takeIf { it.tag == tab }?.scrollY ?: 0; body.removeAllViews()
        val sv = ScrollView(this).apply { tag = tab; clipToPadding = false; scrollBarStyle = View.SCROLLBARS_OUTSIDE_OVERLAY; pad(16, 0, 16, 24); insets(bottom = false); addView(col { when (tab) { 0 -> library(); 1 -> autos(); 2 -> gallery(); else -> settings() } }) }; body.addView(sv, M, M); sv.requestApplyInsets(); sv.post { sv.scrollTo(0, y) }
    }
    private fun LinearLayout.title(t: String, vararg b: View) = addView(row { addView(label(t, 30f, bold = true).apply { isAccessibilityHeading = true }, lp(0, W, 1f)); b.forEach { addView(it) }; pad(4, 16, 0, 12) })

    private fun LinearLayout.library() {
        val all = Store.all(context).toList(); title("Raccourcis", iconButton("add", "Nouveau raccourci", getColor(R.color.accent_text)) { startActivity(Intent(context, EditorActivity::class.java)) })
        val q = field(query, "Rechercher"); val grid = col {}; val fs = all.map { it.folder }.filter { it.isNotEmpty() }.distinct(); if (folder !in fs) folder = ""
        if (all.size > 6 || query.isNotEmpty()) addView(q, lp(M, W, b = dp(12)))
        if (fs.isNotEmpty()) addView(android.widget.HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(row { (listOf("") + fs).forEach { f -> val on = f == folder; addView(label(f.ifEmpty { "Tous" }, 14.5f, if (on) R.color.on_accent else R.color.text, true).apply { background = ripple(round(getColor(if (on) R.color.accent else R.color.card), dp(18)), dp(18)); gravity = Gravity.CENTER; minHeight = dp(40); pad(15, 6, 15, 6); isSelected = on; setOnClickListener { folder = f; draw() } }, lp(W, W, r = dp(7))) } }) }, lp(M, W, b = dp(12)))
        fun fill() {
            grid.removeAllViews(); val l = all.filter { (folder.isEmpty() || it.folder == folder) && fold(it.name).contains(fold(query)) }; val n = if (resources.configuration.screenWidthDp >= 840) 4 else if (resources.configuration.screenWidthDp >= 600) 3 else 2
            if (l.isEmpty()) grid.addView(col { gravity = Gravity.CENTER; pad(16, 48, 16, 16); addView(label(if (all.isEmpty()) "Aucun raccourci pour le moment" else "Aucun résultat", 17f, R.color.text2)); if (all.isEmpty()) addView(button("Parcourir la galerie", false) { tab = 2; draw() }, lp(W, W, t = dp(16))) })
            l.chunked(n).forEach { r -> grid.addView(row { for (k in 0 until n) { val s = r.getOrNull(k); addView(if (s == null) View(context) else tile(s), lp(0, if (s == null) 1 else dp(112), 1f, l = if (k == 0) 0 else dp(5), r = if (k == n - 1) 0 else dp(5))) } }, lp(M, W, b = dp(10))) }
        }
        q.onText { query = q.text.toString(); fill() }; fill(); addView(grid)
    }

    private fun tile(s: Shortcut) = FrameLayout(this).apply {
        background = ripple(round(tileColor(s.color), dp(20)), dp(20)); contentDescription = "Exécuter ${s.name}"; accessibilityDelegate = asButton; val on = Runner.active.containsKey(s.id)
        addView(iconView(if (on) "stop_circle" else s.icon, -1), FrameLayout.LayoutParams(dp(30), dp(30), Gravity.TOP or Gravity.START).apply { setMargins(dp(14), dp(14), 0, 0) })
        addView(iconButton("more_vert", "Options de ${s.name}", -1) { options(s) }, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(5), dp(3), 0) })
        addView(label(s.name, 16f, R.color.text, true, 2).apply { setTextColor(-1) }, FrameLayout.LayoutParams(M, W, Gravity.BOTTOM).apply { setMargins(dp(14), 0, dp(14), dp(12)) })
        setOnClickListener { if (Runner.active.containsKey(s.id)) Runner.active[s.id]?.cancel() else if (s.actions.isEmpty()) edit(s) else { Runner.start(context, s, null) { o -> if (o is Outcome.Failed) Sheet(context, "« ${s.name} » s'est arrêté") { sh -> addView(label(o.message, 16f, R.color.text2).apply { pad(4, 0, 4, 18) }); addView(row { addView(button("Fermer", false) { sh.close() }, lp(0, W, 1f, r = dp(5))); addView(button("Modifier") { sh.close(); edit(s, o.actionId) }, lp(0, W, 1f, l = dp(5))) }) }.let { if (!isFinishing && !isDestroyed) it.show() } ; if (tab == 0) draw() }; draw() } }
        setOnLongClickListener { options(s); true }
    }
    private fun edit(s: Shortcut, err: String? = null) = startActivity(Intent(this, EditorActivity::class.java).putExtra("id", s.id).putExtra("error", err))

    private fun options(s: Shortcut) = menu(s.name, Triple("edit", "Modifier") { edit(s) }, Triple("home", "Ajouter à l'écran d'accueil") { Pins.pin(this, s) }, Triple("toggle_on", "Ajouter aux Réglages rapides") { Tiles.assign(this, s) },
        Triple("arrow_upward", "Placer en premier") { Store.all(this).let { l -> l.removeAll { it.id == s.id }; l.add(0, s) }; Store.save(this); draw() }, Triple("content_copy", "Dupliquer") { Store.put(this, s.duplicate("${s.name} (copie)")); draw() }, Triple("file_upload", "Exporter") { export(listOf(s), "${s.name}.declic.json") },
        Triple("delete", "Supprimer") { confirm("Supprimer « ${s.name} » ?", "Ses automatisations seront supprimées aussi. Cette action est définitive.", "Supprimer", true) { Store.remove(this, s.id); Pins.removed(this, s.id); draw() } })

    private fun LinearLayout.autos() {
        title("Automatisations", iconButton("add", "Nouvelle automatisation", getColor(R.color.accent_text)) { pickTrigger { d -> startActivity(Intent(context, EditorActivity::class.java).putExtra("trigger", d.id)) } }); val off = Store.prefs(context).getBoolean("paused", false)
        addView(card { addView(item("Automatisations actives", if (off) "Tout est en pause" else "Coupez ici pour tout mettre en pause", trail = toggle(!off, "Automatisations actives") { v -> Store.prefs(context).edit().putBoolean("paused", !v).apply(); Core.sync(context); draw() })) }, lp(M, W, b = dp(14)))
        val l = Store.all(context).flatMap { s -> s.triggers.map { s to it } }; if (l.isEmpty()) { addView(label("Lancez un raccourci tout seul : en montant en voiture, en ouvrant une app, à une heure, en arrivant quelque part…", 16f, R.color.text2).apply { pad(8, 20, 8, 20); gravity = Gravity.CENTER }); return }
        addView(card { l.forEachIndexed { i, (s, t) -> if (i > 0) addView(line()); val d = Triggers.all[t.type] ?: return@forEachIndexed; val miss = d.needs.any { !it.granted(context) }
            addView(item(Names.phrase(context, d, t.p, s) {}.toString().replace("\u200B", ""), s.name + if (miss && t.enabled) " · autorisation manquante" else "", badge(d.icon, d.cat.color.toInt()), toggle(t.enabled, "Activer") { v -> t.enabled = v; Store.save(context); draw() }) { edit(s) }) } })
    }

    private fun LinearLayout.gallery() {
        title("Galerie"); addView(card { Gallery.items.forEachIndexed { i, g -> if (i > 0) addView(line()); val s = g.make(); addView(item(s.name, g.about, badge(s.icon, tileColor(s.color), 38), iconView("add", getColor(R.color.accent_text))) { val n = g.make(); Store.put(context, n); edit(n) }) } })
    }

    private fun LinearLayout.settings() {
        title("Réglages"); addView(section("Autorisations")); val st = Shell.state(context)
        addView(card {
            val sub = when (st) { Shell.State.READY -> "Prêt"; Shell.State.DENIED -> "Lancé, à autoriser pour Déclic"; Shell.State.STOPPED -> "Installé mais arrêté : ouvrez Shizuku et démarrez-le"; Shell.State.ABSENT -> "Non installé. Facultatif : partage de connexion, SIM de données, Wi-Fi, Bluetooth, mode avion" }
            (listOf(Access.SHIZUKU) + Access.entries.filter { it != Access.SHIZUKU && it.perms.none { p -> p.startsWith("com.wireguard") } }).forEachIndexed { i, x -> if (i > 0) addView(line()); val ok = x.granted(context); addView(item(x.label, if (x == Access.SHIZUKU) sub else x.why, trail = if (ok) iconView("check", getColor(R.color.accent_text)) else label("Autoriser", 14f, R.color.accent_text, true)) { if (!ok) x.request(this@MainActivity) }.apply { contentDescription = "${x.label}. ${if (ok) "Autorisé" else "Non autorisé"}" }) }
        })
        addView(label("Réglage grisé ? Ouvrez la fiche de l'app Déclic, menu ⋮, puis « Autoriser les paramètres restreints ».", 13.5f, R.color.text2).apply { pad(6, 10, 6, 0); setOnClickListener { startActivity(Access.details(context)) } })
        addView(section("Réglages rapides")); addView(card { Tiles.classes.indices.forEach { n -> if (n > 0) addView(line()); val s = Tiles.get(context, n); addView(item("Tuile ${n + 1}", s?.name ?: "Libre", iconView(s?.icon ?: "toggle_on", getColor(R.color.text2))) { menu("Tuile ${n + 1}", *(Store.all(context).map { x -> Triple(x.icon, x.name) { Store.prefs(context).edit().putString("tile_$n", x.id).apply(); Tiles.refresh(context); draw() } } + Triple("block", "Libérer") { Store.prefs(context).edit().remove("tile_$n").apply(); Tiles.refresh(context); draw() }).take(14).toTypedArray()) }) } })
        addView(section("Modèle d'IA")); val p = Store.prefs(context); addView(card {
            fun pref(k: String, t: String, h: String, secret: Boolean = false) = addView(item(t, p.getString(k, "")!!.let { if (it.isEmpty()) h else if (secret) "••••••••" else it }) { input(t, p.getString(k, "")!!, h) { p.edit().putString(k, it).apply(); draw() } })
            pref("ai_url", "Adresse du service", "https://…/v1 (format OpenAI ; Ollama accepté)"); addView(line()); pref("ai_key", "Clé d'API", "Facultative pour un modèle local", true); addView(line()); pref("ai_model", "Modèle", "Nom du modèle")
        })
        addView(section("Sauvegarde")); addView(card { addView(item("Exporter tous les raccourcis", null, iconView("file_upload", getColor(R.color.text2))) { export(Store.all(context), "raccourcis.declic.json") }); addView(line()); addView(item("Importer", "Fichier exporté par Déclic", iconView("file_download", getColor(R.color.text2))) { this@MainActivity.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 2) }) })
        addView(label("Déclic ${packageManager.getPackageInfo(packageName, 0).versionName}. Aucune publicité, aucun suivi, aucun service Google.", 13f, R.color.text2).apply { pad(6, 22, 6, 0) })
    }

    private var exporting: List<Shortcut> = emptyList()
    private fun export(l: List<Shortcut>, name: String) { exporting = l.toList(); startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE, name), 1) }
    @Deprecated("") override fun onActivityResult(rq: Int, rc: Int, d: Intent?) {
        val u: Uri = d?.data ?: return; if (rc != RESULT_OK) return
        try {
            if (rq == 1) { contentResolver.openOutputStream(u, "wt")!!.use { it.write(Store.encode(exporting).toByteArray()) }; toast("Export terminé") }
            else { val l = Store.decode(String(contentResolver.openInputStream(u)!!.use { it.readMax(20_000_000) })); if (l.isEmpty()) throw IllegalStateException(); val ids = Store.all(this).map { it.id }.toSet()
                confirm("Importer ${if (l.size == 1) "« ${l[0].name} »" else "${l.size} raccourcis"} ?", "N'importez que des raccourcis de confiance : ils peuvent envoyer des messages ou changer des réglages. Leurs automatisations arrivent désactivées.", "Importer") { l.forEach { s -> s.triggers.forEach { it.enabled = false }; val x = if (s.id in ids) Shortcut.from(s.json().put("id", newId())) else s; Store.all(this).add(x) }; Store.save(this); draw() } }
        } catch (_: Exception) { toast(if (rq == 1) "L'export a échoué" else "Ce fichier n'est pas un export de Déclic") }
    }
}
