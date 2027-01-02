package app.declic.ui

import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.CheckBox
import android.widget.ImageView
import app.declic.R
import app.declic.actions.Files
import app.declic.actions.Images
import app.declic.actions.Sys
import app.declic.auto.Core
import app.declic.auto.Runner
import app.declic.core.CancelSignal
import app.declic.core.FileVal
import app.declic.core.Shortcut
import app.declic.core.Values
import app.declic.sys.Prompts
import app.declic.sys.Store
import java.time.ZonedDateTime

/** Fenêtre transparente qui affiche la question d'un raccourci par-dessus l'app en cours. */
class PromptActivity : Screen() {
    private var spec: Prompts.Spec? = null; private var sheet: Sheet? = null; private var clipRead = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val s = Prompts.pending[intent.getIntExtra("id", 0)]; spec = s; if (s == null || s.result.isDone) { finish(); return }
        when {
            s.kind == "activity" -> if (b == null) try { startActivityForResult(s.intent!!, 1) } catch (_: Exception) { fail("Aucune app installée ne peut faire cela") }
            s.kind == "clip" -> {}
            s.goal != null -> { if (b == null) openGoal(s.goal); main.postDelayed(watch, 300) }
            s.kind == "ask:date" -> { val d = Values.date(s.value) ?: ZonedDateTime.now(); val p = DatePickerDialog(this, { _, y, m, j -> val dd = d.withYear(y).withDayOfMonth(1).withMonth(m + 1).withDayOfMonth(j); val t = TimePickerDialog(this, { _, h, mn -> done(dd.withHour(h).withMinute(mn).withSecond(0).withNano(0)) }, d.hour, d.minute, true); t.setOnCancelListener { cancel() }; t.show() }, d.year, d.monthValue - 1, d.dayOfMonth); p.setTitle(s.title); p.setOnCancelListener { cancel() }; p.show() }
            s.kind == "ask:time" -> { val d = Values.date(s.value) ?: ZonedDateTime.now(); val p = TimePickerDialog(this, { _, h, m -> done(d.withHour(h).withMinute(m).withSecond(0).withNano(0)) }, d.hour, d.minute, true); p.setTitle(s.title); p.setOnCancelListener { cancel() }; p.show() }
            else -> sheet = build(s).show()
        }
    }

    // Passage par un écran des Paramètres : on referme dès que l'état voulu est atteint.
    private val main = android.os.Handler(android.os.Looper.getMainLooper()); private var left = false; private var backAt = 0L
    private val watch = object : Runnable { override fun run() {
        val g = spec?.goal ?: return; if (isFinishing || isDestroyed) return
        if (spec?.result?.isDone == true) { closeSettings(); main.postDelayed({ end() }, 300); return }
        if (g.reached()) { main.postDelayed({ closeSettings() }, 300); main.postDelayed({ done(true) }, 600); return }
        if (backAt != 0L && sheet == null && android.os.SystemClock.elapsedRealtime() - backAt > 2500) { if (g.want == null || g.state() == null) { done(true); return }; unfinished(g) }
        main.postDelayed(this, 300)
    } }
    // Certaines pages en ouvrent une autre à leur place : revenir ici referme tout ce qui a été ouvert par-dessus.
    private fun closeSettings() { finishActivity(2); if (left && backAt == 0L) try { startActivity(Intent(this, PromptActivity::class.java).putExtras(intent).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)) } catch (_: Exception) {} }
    private fun openGoal(g: app.declic.sys.Goal) {
        left = false; backAt = 0
        try { startActivityForResult(android.content.Intent(g.intent), 2); if (!g.auto || !app.declic.sys.Access.A11Y.granted(this)) toast("Il vous reste à ${g.title}. Le raccourci continuera tout seul.") } catch (_: Exception) { fail("Cet écran des Paramètres ne s'ouvre pas sur ce téléphone") }
    }
    private fun unfinished(g: app.declic.sys.Goal) { var act = false
        sheet = Sheet(this, "Il reste à ${g.title}", onClose = { if (!act) cancel() }) { s -> addView(row { addView(button("Continuer sans", false) { act = true; s.close(); done(true) }, lp(0, W, 1f, r = dp(5))); addView(button("Rouvrir") { act = true; s.close(); sheet = null; openGoal(g) }, lp(0, W, 1f, l = dp(5))) }) }.show()
    }
    override fun onPause() { super.onPause(); if (spec?.goal != null) { left = true; backAt = 0 } }
    override fun onResume() { super.onResume(); if (spec?.goal != null && left && backAt == 0L) backAt = android.os.SystemClock.elapsedRealtime() }

    override fun onWindowFocusChanged(f: Boolean) { super.onWindowFocusChanged(f); if (f && spec?.kind == "clip" && !clipRead) { clipRead = true; window.decorView.post { done(Sys.read(this)) } } }

    private fun build(s: Prompts.Spec) = Sheet(this, s.title, onClose = { cancel() }) {
        when {
            s.kind.startsWith("ask") -> {
                val t = when (s.kind.substringAfter(':')) { "number" -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED; "url" -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI; else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES }
                val e = field(Values.text(s.value), "", t); if (s.kind == "ask:number") e.keyListener = android.text.method.DigitsKeyListener.getInstance("0123456789,.-")
                fun ok() { val v = e.text.toString(); if (s.kind == "ask:number") { val n = Values.parseNumber(v); if (n == null) { e.error = "Entrez un nombre"; return }; done(n) } else done(v) }
                e.imeOptions = EditorInfo.IME_ACTION_DONE; e.setOnEditorActionListener { _, _, _ -> ok(); true }; e.selectAll()
                addView(e, lp(M, W, b = dp(14))); addView(row { addView(button("Annuler", false) { cancel() }, lp(0, W, 1f, r = dp(5))); addView(button("OK") { ok() }, lp(0, W, 1f, l = dp(5))) }); it.dialog.setOnShowListener { e.focusAndShow() }
            }
            s.kind == "alert" -> { if (s.text.isNotBlank()) addView(MaxScroll(context, dp(360)).apply { addView(label(s.text, 16f, R.color.text2).apply { pad(4, 0, 4, 18); setTextIsSelectable(true) }) }); addView(row { if (s.multi) addView(button("Annuler", false) { cancel() }, lp(0, W, 1f, r = dp(10))); addView(button("OK") { done(true) }, lp(0, W, 1f)) }) }
            s.kind == "show" -> {
                val l = Values.list(s.value); val box = col { l.ifEmpty { listOf("(vide)") }.take(200).forEach { v -> if (v is FileVal && v.mime.startsWith("image/")) try { addView(ImageView(context).apply { setImageBitmap(Images.load(context, v)); adjustViewBounds = true; maxHeight = dp(360); contentDescription = v.name }, lp(M, W, b = dp(8))) } catch (_: Exception) { addView(label(v.name)) } else addView(label(if (v is Map<*, *>) v.entries.joinToString("\n") { "${it.key} : ${Values.text(it.value)}" } else Values.text(v), if (l.size == 1 && Values.text(v).length < 24) 28f else 17f).apply { setTextIsSelectable(true); pad(0, 6, 0, 6) }) } }
                addView(MaxScroll(context, dp(440)).apply { background = round(getColor(R.color.card), dp(16)); addView(box.apply { pad(16, 12, 16, 12) }) }, lp(M, W, b = dp(14)))
                addView(row { addView(button("Copier", false) { Sys.setClip(context, l.singleOrNull() ?: Values.text(s.value)); toast("Copié") }, lp(0, W, 1f, r = dp(5))); addView(button("OK") { done(true) }, lp(0, W, 1f, l = dp(5))) })
            }
            else -> {
                val checks = ArrayList<CheckBox>(); val list = card { s.options.forEachIndexed { i, o -> if (i > 0) addView(line()); if (s.multi) addView(row { val c = CheckBox(context).apply { text = o; textSize = 16f; setTextColor(getColor(R.color.text)); minHeight = dp(54); setPadding(dp(8), 0, dp(8), 0) }; checks.add(c); addView(c, lp(0, W, 1f, l = dp(8))) }) else addView(item(o) { done(listOf(i)) }) } }
                addView(MaxScroll(context, (resources.displayMetrics.heightPixels * .6).toInt()).apply { addView(list) })
                addView(row { addView(button("Annuler", false) { cancel() }, lp(0, W, 1f)); if (s.multi) addView(button("OK") { done(checks.indices.filter { checks[it].isChecked }) }, lp(0, W, 1f, l = dp(10))) }, lp(M, W, t = dp(14)))
            }
        }
    }

    @Deprecated("") override fun onActivityResult(rq: Int, rc: Int, d: Intent?) { if (rq == 2) return; if (rc == RESULT_OK) { d?.data?.let { u -> if (d.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION != 0) try { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {} }; done(d ?: Intent()) } else cancel() }
    private fun done(v: Any?) { spec?.result?.complete(v); end() }
    private fun cancel() { spec?.result?.completeExceptionally(CancelSignal()); end() }
    private fun fail(m: String) { spec?.result?.completeExceptionally(IllegalStateException(m)); end() }
    private fun end() { finish(); overridePendingTransition(0, 0) }
    override fun onDestroy() { main.removeCallbacks(watch); sheet?.close(); if (isFinishing) spec?.result?.completeExceptionally(CancelSignal()); super.onDestroy() }
}

/** Point d'entrée des icônes d'accueil, widgets et tuiles. Reste ouverte le temps que le raccourci puisse ouvrir un écran. */
class RunActivity : Screen() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); Prompts.launchers.incrementAndGet(); window.addFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        val s = Store.get(this, intent.getStringExtra("id") ?: ""); if (b != null) { finish(); return }
        if (s == null) { toast("Ce raccourci n'existe plus"); finish(); return }
        Prompts.abandon(); launch(this, s, null)
    }
    override fun onDestroy() { Prompts.launchers.decrementAndGet(); super.onDestroy() }
    companion object {
        fun launch(a: Activity, s: Shortcut, input: Any?) {
            val h = android.os.Handler(a.mainLooper); val close = { if (!a.isFinishing) { a.finish(); a.overridePendingTransition(0, 0) } }
            // Un passage par les Paramètres prend le temps qu'il faut : on reste prêt à ouvrir l'écran suivant.
            val end = object : Runnable { override fun run() { if (Prompts.guiding.get() > 0) h.postDelayed(this, 3000) else close() } }
            h.postDelayed(end, 8000)
            Runner.start(a, s, input, onDone = { o -> h.removeCallbacks(end); if (o is app.declic.auto.Outcome.Failed) { Runner.error(a.applicationContext, s, o); a.toast(o.message) }; close() })
        }
    }
}

/** Reçoit un contenu partagé et le donne au raccourci choisi. */
class ShareActivity : Screen() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); val i = intent
        @Suppress("DEPRECATION") val files: List<Uri> = if (i.action == Intent.ACTION_SEND_MULTIPLE) i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM) ?: emptyList() else listOfNotNull(i.getParcelableExtra(Intent.EXTRA_STREAM))
        // Une autre app ne doit pas pouvoir nous faire lire nos propres fichiers privés.
        val safe = files.filter { it.scheme == "content" && it.authority != "$packageName.fichiers" }.map { Files.fromUri(this, it) }
        val input: Any? = if (safe.size > 1) safe else safe.firstOrNull() ?: i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() ?: i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
        val l = Store.all(this).filter { it.inShare }; var chosen = false
        if (l.isEmpty()) { toast("Aucun raccourci n'accepte le partage. Activez l'option dans un raccourci."); finish(); return }
        Sheet(this, "Exécuter avec ce contenu", onClose = { if (!chosen) finish() }) { s -> addView(MaxScroll(context, dp(440)).apply { addView(card { l.forEachIndexed { k, x -> if (k > 0) addView(line()); addView(item(x.name, null, badge(x.icon, tileColor(x.color)))  { chosen = true; s.close(); RunActivity.launch(this@ShareActivity, x, input) }) } }) }) }.show()
    }
}

/** Liens declic://run?name=…&input=… Ils viennent d'une autre app : l'exécution est toujours confirmée. */
class LinkActivity : Screen() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); val u = intent.data; val q = u?.getQueryParameter("name") ?: u?.getQueryParameter("id"); val s = q?.let { Store.find(this, it) }; var go = false
        if (u?.host != "run" || s == null) { toast("Raccourci introuvable"); finish(); return }
        Sheet(this, "Exécuter « ${s.name} » ?", onClose = { if (!go) finish() }) { sh -> addView(label("Une autre app demande à lancer ce raccourci.", 16f, R.color.text2).apply { pad(4, 0, 4, 18) }); addView(row { addView(button("Annuler", false) { sh.close() }, lp(0, W, 1f, r = dp(5))); addView(button("Exécuter") { go = true; sh.close(); RunActivity.launch(this@LinkActivity, s, u.getQueryParameter("input")) }, lp(0, W, 1f, l = dp(5))) }) }.show()
    }
}

/** Étiquettes NFC : reconnues par leur numéro, aucune écriture nécessaire. */
class NfcActivity : Screen() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); val id = tagId(intent)
        if (b == null && id != null) { val hit = Core.triggers(this, "nfc").filter { app.declic.core.Packed.id(it.second.p["tag"]) == id }; hit.forEach { Core.fire(this, it.first, it.second) }; if (hit.isEmpty()) toast("Cette étiquette n'est liée à aucun raccourci") }
        window.decorView.postDelayed({ finish() }, 1500)
    }
    companion object { fun tagId(i: Intent): String? { @Suppress("DEPRECATION") val t = i.getParcelableExtra<Tag>(NfcAdapter.EXTRA_TAG) ?: return null; return hex(t.id) }; fun hex(b: ByteArray) = b.joinToString("") { "%02X".format(it) } }
}
