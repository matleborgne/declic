package app.declic

import android.content.Intent
import android.content.pm.PackageManager
import app.declic.actions.Registry
import app.declic.auto.Front
import app.declic.sys.Goal
import app.declic.sys.Panels
import app.declic.sys.Prompts
import app.declic.ui.PromptActivity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

/** Passage par les écrans du système, sans aucun droit spécial. */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [36])
class GuideTest {
    private val c get() = RuntimeEnvironment.getApplication()
    private var on: Boolean? = false
    private fun goal(want: Boolean? = true) = Goal("activer le Wi-Fi", Intent("android.settings.WIFI_SETTINGS"), "com.android.settings", setOf("com.android.settings.Settings\$WifiSettingsActivity"), true, want, emptyList(), Panels.Kind.SWITCH) { on }
    private fun later(ms: Long) = ShadowLooper.idleMainLooper(ms, java.util.concurrent.TimeUnit.MILLISECONDS)
    private fun open(g: Goal): Pair<Prompts.Spec, org.robolectric.android.controller.ActivityController<PromptActivity>> { val s = Prompts.Spec("guide", goal = g); Prompts.pending[99] = s; return s to Robolectric.buildActivity(PromptActivity::class.java, Intent().putExtra("id", 99)).setup() }

    @Test fun reprendQuandLEtatChange() {
        val (s, a) = open(goal()); assertEquals("android.settings.WIFI_SETTINGS", shadowOf(a.get()).nextStartedActivity.action)
        a.pause(); later(5000); assertFalse(s.result.isDone); on = true; later(1000); assertEquals(true, s.result.getNow(null)); assertTrue(a.get().isFinishing)
    }
    @Test fun retourSansGeste() {
        val (s, a) = open(goal()); a.pause(); later(1000); a.resume(); later(3500); assertFalse(s.result.isDone); assertTrue(ShadowDialog.getLatestDialog().isShowing)
        on = true; later(1000); assertEquals(true, s.result.getNow(null))
    }
    @Test fun etatIllisible() { on = null; val (s, a) = open(goal()); a.pause(); later(4000); assertFalse(s.result.isDone); a.resume(); later(3500); assertEquals(true, s.result.getNow(null)) }

    @Test fun etats() {
        assertEquals(true, Panels.want("on", null)); assertEquals(false, Panels.want("off", true)); assertEquals(false, Panels.want("toggle", true)); assertNull(Panels.want("toggle", null))
        assertTrue(Panels.wifiShare("wlan0") && Panels.wifiShare("ap_br_swlan0")); assertFalse(Panels.wifiShare("rndis0") || Panels.wifiShare("bt-pan"))
        on = null; val g = goal(); assertFalse(g.reached()); g.seen = true; assertTrue(g.reached()); on = false; assertFalse(goal(null).reached())
    }
    /** Le passage par les Paramètres ne doit pas relancer l'automatisation de l'app où l'on revient. */
    @Test fun pasDeBoucle() {
        val t = { System.currentTimeMillis() }; Front.seen(c, "app.a", "A", t()); Front.guideStart("com.android.settings"); Front.seen(c, "com.android.settings", "S", t()); assertEquals("app.a", Front.current)
        Front.guideEnd(); Front.seen(c, "com.android.settings", "S", t()); assertEquals("app.a", Front.current); Front.seen(c, "com.android.settings", "S", t() + 5000); assertEquals("com.android.settings", Front.current)
    }
    @Test fun aucunDroitSpecial() {
        val p = c.packageManager.getPackageInfo(c.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions!!.toList()
        assertTrue(p.none { "shizuku" in it.lowercase() || it.endsWith("WRITE_SECURE_SETTINGS") }); for (id in listOf("hotspot", "datasim", "data", "wifi", "bluetooth", "airplane", "nfc", "gps", "saver", "dark", "kill")) assertTrue(id, Registry[id]!!.guided)
    }
}
