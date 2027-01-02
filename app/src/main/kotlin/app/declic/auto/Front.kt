package app.declic.auto

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import android.view.inputmethod.InputMethodManager
import app.declic.actions.Sys
import app.declic.core.Packed
import app.declic.sys.Access

/** App au premier plan, connue par l'accès à l'utilisation des apps ou, s'il est activé, par le service d'accessibilité. */
object Front {
    @Volatile var current: String? = null; private set

    private var keyboards: Set<String> = emptySet(); private var keyboardsAt = 0L
    private fun isKeyboard(c: Context, p: String): Boolean {
        val n = SystemClock.elapsedRealtime(); if (n - keyboardsAt > 60_000 || keyboards.isEmpty()) { keyboardsAt = n; keyboards = c.getSystemService(InputMethodManager::class.java).enabledInputMethodList.map { it.packageName }.toSet() }
        return p in keyboards
    }

    // Un écran des Paramètres ouvert par un raccourci n'est pas un changement d'app : sans cela, le retour à l'app relancerait le raccourci.
    private var guidePkg: String? = null; private var guideFrom = 0L; private var guideTo = 0L
    @Synchronized fun guideStart(pkg: String) { guidePkg = pkg; guideFrom = System.currentTimeMillis(); guideTo = Long.MAX_VALUE }
    @Synchronized fun guideEnd() { guideTo = System.currentTimeMillis() + 1500 }

    @Synchronized fun seen(c: Context, p: String, cls: String, at: Long) {
        // Volet de notifications, clavier et fenêtres de Déclic ne comptent pas comme un changement d'app.
        if (p == "com.android.systemui" || p == "android" || (p == c.packageName && !cls.endsWith("MainActivity") && !cls.endsWith("EditorActivity")) || isKeyboard(c, p)) return
        if (p == guidePkg && at in guideFrom..guideTo) return
        val was = current; if (was == p) return; current = p
        if (was != null) Core.on(c, "app", Sys.appName(c, was)) { it["ev"] == "off" && Packed.id(it["app"]) == was }
        Core.on(c, "app", Sys.appName(c, p)) { it["ev"] != "off" && Packed.id(it["app"]) == p }
    }

    private var h: Handler? = null; private var last = 0L

    /** Lit les ouvertures d'apps chaque seconde, écran allumé, et seulement si une automatisation en a besoin. */
    @Synchronized fun watch(c: Context) {
        val need = Core.triggers(c, "app").isNotEmpty() && !A11y.on && Access.usage(c) && c.getSystemService(PowerManager::class.java).isInteractive
        if (!need) { stop(); return }; if (h != null) return
        last = System.currentTimeMillis(); val x = Handler(HandlerThread("apps").apply { start() }.looper); h = x
        x.post(object : Runnable { override fun run() { if (h !== x) return; if (A11y.on) { stop(); return }; try { poll(c) } catch (_: Exception) {}; x.postDelayed(this, 1000) } })
    }
    @Synchronized fun stop() { h?.looper?.quitSafely(); h = null }

    private fun poll(c: Context) {
        val now = System.currentTimeMillis(); val q = c.getSystemService(UsageStatsManager::class.java).queryEvents(maxOf(last + 1, now - 15_000), now + 1) ?: return; val e = UsageEvents.Event()
        while (q.getNextEvent(e)) { if (e.timeStamp <= last) continue; last = e.timeStamp; if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) seen(c, e.packageName ?: continue, e.className ?: "", e.timeStamp) }
    }

    /** Dernière app ouverte, pour l'action « Obtenir l'app à l'écran » hors automatisation. */
    fun now(c: Context): String? {
        if (A11y.on || h != null) current?.let { return it }
        if (!Access.usage(c)) throw IllegalStateException("Autorisez l'accès à l'utilisation des apps")
        val t = System.currentTimeMillis(); val q = c.getSystemService(UsageStatsManager::class.java).queryEvents(t - 3_600_000, t) ?: return null; val e = UsageEvents.Event(); var p: String? = null
        while (q.getNextEvent(e)) if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED && e.packageName != c.packageName && e.packageName != "com.android.systemui") p = e.packageName
        return p
    }
}
