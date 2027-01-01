package app.declic

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.declic.core.Flow
import app.declic.core.Trigger
import app.declic.sys.Gallery
import app.declic.sys.Store
import app.declic.ui.EditorActivity
import app.declic.ui.MainActivity
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.io.File

/** Ouvre les vrais écrans et enregistre des images dans build/captures. */
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [36], qualifiers = "fr-w411dp-h891dp-xhdpi")
class ScreensTest {
    private val c get() = RuntimeEnvironment.getApplication() as Application
    @Before fun reset() { Store.reload(); File(c.filesDir, "raccourcis.json").delete() }
    private fun shot(v: View, n: String) { ShadowLooper.idleMainLooper(); val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b)); File("build/captures").mkdirs(); File("build/captures/$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) } }
    private fun shot(a: Activity, n: String) = shot(a.window.decorView, n)
    private fun all(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
    private fun find(v: View, t: String) = all(v).first { (it is TextView && it.text.toString() == t) || it.contentDescription?.toString() == t }
    private fun click(v: View, t: String) { var x: View? = find(v, t); while (x != null && !x.hasOnClickListeners()) x = x.parent as? View; x!!.performClick(); ShadowLooper.idleMainLooper() }
    private fun dialog() = ShadowDialog.getLatestDialog().window!!.decorView
    private fun main() = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    private fun editor(id: String) = Robolectric.buildActivity(EditorActivity::class.java, Intent().putExtra("id", id)).setup()

    @Test fun onglets() { val a = main(); shot(a, "1-bibliotheque"); for ((i, t) in listOf("Automatisations", "Galerie", "Réglages").withIndex()) { click(a.window.decorView, t); shot(a, "${i + 2}-${t.lowercase()}") } }
    @Test @Config(qualifiers = "+night") fun nuit() { val a = main(); shot(a, "1n-bibliotheque"); shot(editor(Store.all(c)[2].id).get(), "5n-voiture") }
    @Test fun editeurs() { shot(editor(Store.all(c)[0].id).get(), "5-reunion"); val s = Gallery.items.first { it.make().name == "Code QR d'un texte" }.make(); Store.put(c, s); shot(editor(s.id).get(), "6-qr"); val w = Gallery.items.first { it.make().name == "Météo du matin" }.make(); Store.put(c, w); shot(editor(w.id).get(), "7-meteo") }
    @Test fun ajoutAction() { val s = Store.all(c)[0]; val n = s.actions.size; val e = editor(s.id); val a = e.get(); click(a.window.decorView, "Ajouter une action"); shot(dialog(), "8-catalogue"); click(dialog(), "Si"); ShadowLooper.idleMainLooper(); e.pause(); val r = Store.get(c, s.id)!!; assertEquals(n + 3, r.actions.size); assertTrue(Flow.valid(r.actions)) }
    @Test fun nomEtIcone() { val a = editor(Store.all(c)[0].id).get(); click(a.window.decorView, "Mode réunion. Modifier le nom et l'icône"); shot(dialog(), "9-details") }
    @Test fun choixDeclencheur() { val a = main(); click(a.window.decorView, "Automatisations"); click(a.window.decorView, "Nouvelle automatisation"); shot(dialog(), "10-declencheurs") }
    @Test fun texteAvecVariable() { val w = Gallery.items.first { it.make().name == "Météo du matin" }.make(); Store.put(c, w); val a = editor(w.id).get(); val i = w.actions.indexOfFirst { it.type == "text" }; app.declic.ui.ParamEditor(a, w, i).edit(app.declic.actions.Registry["text"]!!.params[0], w.actions[i].p["text"]!!) {}; shot(dialog(), "11-texte") }
    @Test fun automatisationActive() { Store.all(c)[2].triggers[0].enabled = true; Store.all(c)[1].triggers.add(Trigger("time", linkedMapOf("at" to "18:00", "days" to "12345"))); Store.save(c); ShadowLooper.idleMainLooper(); val a = main(); click(a.window.decorView, "Automatisations"); shot(a, "12-actives"); assertTrue(Store.prefs(c).getLong("next", 0) > System.currentTimeMillis()) }
    @Test fun grandTexte() { RuntimeEnvironment.setFontScale(1.6f); val a = main(); shot(a, "13-grand-texte"); shot(editor(Store.all(c)[0].id).get(), "14-grand-texte") }
}
