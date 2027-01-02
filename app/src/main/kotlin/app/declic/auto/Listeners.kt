package app.declic.auto

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import app.declic.actions.Files
import app.declic.actions.Sys
import app.declic.core.FileVal
import app.declic.core.Packed
import app.declic.sys.Goal
import app.declic.sys.Panels
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** Facultatif : touche l'écran à la place de la personne. Rien n'est lu hors d'une action qui le demande. */
class A11y : AccessibilityService() {
    override fun onServiceConnected() { me = this; Front.stop() }
    override fun onUnbind(i: android.content.Intent?): Boolean { me = null; Core.sync(this); return super.onUnbind(i) }
    override fun onInterrupt() {}

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        expected?.let { if (e.packageName?.toString() == it.pkg && e.className?.toString() in it.screens) screen = e.windowId }
        Front.seen(this, e.packageName?.toString() ?: return, e.className?.toString() ?: "", System.currentTimeMillis())
    }

    private fun roots(): List<AccessibilityNodeInfo> = windows.mapNotNull { it.root }.ifEmpty { listOfNotNull(rootInActiveWindow) }
    private fun walk(n: AccessibilityNodeInfo, f: (AccessibilityNodeInfo) -> Boolean): Boolean { if (f(n)) return true; for (i in 0 until n.childCount) { val c = n.getChild(i) ?: continue; if (walk(c, f)) return true }; return false }

    /** Touche le premier élément dont le texte correspond, en préférant une correspondance exacte. */
    fun tap(text: String, pkg: String? = null): Boolean {
        val exact = ArrayList<AccessibilityNodeInfo>(); val part = ArrayList<AccessibilityNodeInfo>()
        roots().filter { pkg == null || it.packageName?.toString() == pkg }.forEach { r -> walk(r) { n -> val t = listOfNotNull(n.text, n.contentDescription).map { it.toString().trim() }; if (n.isVisibleToUser) { if (t.any { it.equals(text, true) }) exact.add(n) else if (t.any { it.contains(text, true) }) part.add(n) }; false } }
        for (n in exact + part) { var x: AccessibilityNodeInfo? = n; while (x != null) { if (x.isClickable && x.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true; x = x.parent } }
        return false
    }

    private fun find(n: AccessibilityNodeInfo, f: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? { var r: AccessibilityNodeInfo? = null; walk(n) { if (f(it)) { r = it; true } else false }; return r }
    private fun click(n: AccessibilityNodeInfo): Boolean { var x: AccessibilityNodeInfo? = n; while (x != null) { if (x.isClickable && x.isEnabled && x.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true; x = x.parent }; return false }

    /** Interrupteur de la ligne qui porte ce texte, ou à défaut le premier de l'écran. */
    private fun switch(root: AccessibilityNodeInfo, labels: List<String>): AccessibilityNodeInfo? {
        if (labels.isEmpty()) return find(root) { it.isCheckable && it.isVisibleToUser }
        // Un titre de section peut porter le même nom : on remonte depuis chaque texte tant qu'un seul interrupteur est en vue, sinon on passe au suivant.
        for (t in rows(root, labels)) { var x: AccessibilityNodeInfo? = t; var k = 0; while (x != null && k++ < 5) { val l = ArrayList<AccessibilityNodeInfo>(); walk(x) { if (it.isCheckable) l.add(it); l.size > 1 }; if (l.size == 1) return l[0]; if (l.size > 1) break; x = x.parent } }
        return null
    }
    private fun rows(root: AccessibilityNodeInfo, labels: List<String>): List<AccessibilityNodeInfo> { val ok = { n: AccessibilityNodeInfo -> n.isVisibleToUser && labels.any { same(n.text, it) || same(n.contentDescription, it) } }; return labels.flatMap { root.findAccessibilityNodeInfosByText(it) }.filter(ok).ifEmpty { ArrayList<AccessibilityNodeInfo>().also { l -> walk(root) { if (ok(it)) l.add(it); false } } } }

    // L'écran ouvert par le raccourci en cours, reconnu à son nom : si la personne va ailleurs dans les Paramètres, Déclic n'y touche à rien.
    @Volatile private var screen = -1

    private fun confirm(r: AccessibilityNodeInfo) = r.findAccessibilityNodeInfosByViewId("android:id/button1").firstOrNull { it.isVisibleToUser }

    /** Touche l'interrupteur visé, puis confirme si Android pose une question. Ne regarde que l'écran des Paramètres ouvert pour cela. */
    @Synchronized fun drive(g: Goal, live: () -> Boolean) {
        // Un seul à la fois : deux réglages se suivent parfois avant que le premier ait fini de rendre les droits élargis ci-dessous.
        // Dans une liste, Android juge l'interrupteur « sans importance » et le cache. Et sans les événements de contenu, il redonne l'ancien écran.
        val more = AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS; val events = AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or AccessibilityEvent.TYPE_WINDOWS_CHANGED
        serviceInfo?.let { it.flags = it.flags or more; it.eventTypes = it.eventTypes or events; serviceInfo = it }
        try { search(g, live) } finally { serviceInfo?.let { it.flags = it.flags and more.inv(); it.eventTypes = it.eventTypes and events.inv(); serviceInfo = it } }
    }

    private fun search(g: Goal, live: () -> Boolean) {
        var end = Long.MAX_VALUE; var clicks = 0; var clicked = 0L; var shown = 0L; var scrolls = 0; var told = false; var opened = 0L
        // Android cache certains écrans ou interrupteurs (le Wi-Fi, par exemple) aux apps qui ne sont pas des outils d'accessibilité. C'est voulu : la personne fait alors le geste.
        fun tell() { if (!told) { told = true; mainExecutor.execute { android.widget.Toast.makeText(this, "Android vous réserve ce geste : ${g.title}.", android.widget.Toast.LENGTH_LONG).show() } } }
        while (live() && !g.reached() && SystemClock.elapsedRealtime() < end) {
            Thread.sleep(250); val now = SystemClock.elapsedRealtime(); if (Build.VERSION.SDK_INT >= 33) clearCache(); val r = windows.firstNotNullOfOrNull { w -> w.root?.takeIf { it.packageName?.toString() == g.pkg } } ?: run { if (screen != -1) { if (opened == 0L) opened = now; if (now - opened > 5000) tell() }; null } ?: continue; if (shown == 0L) { shown = now; end = now + 40_000 }
            if (r.windowId != screen) {
                // Seule autre fenêtre acceptée : la question qu'Android pose juste après le geste.
                if (clicks in 1..2 && now - clicked in 300..8000) confirm(r)?.let { clicks++; clicked = now; click(it) }; continue
            }
            if (g.kind == Panels.Kind.DIALOG) { if (clicks < 2 && now - clicked > 3000) confirm(r)?.let { clicks++; clicked = now; click(it) }; continue }
            val n = when (g.kind) { Panels.Kind.DIALOG -> null; Panels.Kind.BUTTON -> rows(r, g.labels).firstOrNull(); Panels.Kind.SWITCH -> switch(r, g.labels) }
            if (n == null) {
                if (now - shown > (if (g.labels.isEmpty()) 2500 else 9000)) tell()
                if (g.labels.isNotEmpty() && now - shown > 1500 && scrolls < 12) { scrolls++; find(r) { it.isScrollable }?.performAction(if (scrolls <= 6) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD); Thread.sleep(400) }; continue
            }
            if (g.kind == Panels.Kind.SWITCH) {
                @Suppress("DEPRECATION") val on = n.isChecked
                if (if (g.want == null) clicks > 0 else on == g.want) { if (now - clicked > 800 && g.state() == null) g.seen = true; continue }
            }
            if (clicks < 1 || (clicks < 2 && now - clicked > 4000)) { clicked = now; clicks++; click(n) }
        }
    }

    fun screenText(): String { val l = LinkedHashSet<String>(); (rootInActiveWindow?.let { listOf(it) } ?: roots()).forEach { r -> walk(r) { n -> if (n.isVisibleToUser && !n.isPassword) (n.text ?: n.contentDescription)?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { l.add(it) }; false } }; return l.joinToString("\n") }

    fun shot(c: Context): FileVal {
        val f = CompletableFuture<Bitmap>()
        takeScreenshot(Display.DEFAULT_DISPLAY, { it.run() }, object : TakeScreenshotCallback {
            override fun onSuccess(r: ScreenshotResult) { f.complete(Bitmap.wrapHardwareBuffer(r.hardwareBuffer, r.colorSpace)!!.copy(Bitmap.Config.ARGB_8888, false)); r.hardwareBuffer.close() }
            override fun onFailure(e: Int) { f.completeExceptionally(IllegalStateException(if (e == 3) "Attendez une seconde entre deux captures" else "Capture refusée par cet écran")) }
        })
        val b = try { f.get(5, TimeUnit.SECONDS) } catch (e: java.util.concurrent.ExecutionException) { throw e.cause!! }
        return java.io.ByteArrayOutputStream().let { b.compress(Bitmap.CompressFormat.PNG, 100, it); Files.write(c, "capture.png", it.toByteArray()) }
    }

    companion object {
        @Volatile private var me: A11y? = null
        val on get() = me != null
        @Volatile var expected: Goal? = null; set(g) { me?.screen = -1; field = g }
        private fun norm(s: CharSequence) = s.toString().replace('\u2011', '-').replace('\u00A0', ' ').replace('\u202F', ' ').replace('’', '\'').trim()
        fun same(a: CharSequence?, b: CharSequence) = a != null && norm(a).equals(norm(b), true)
        fun need(): A11y = me ?: throw IllegalStateException("Activez le service d'accessibilité de Déclic")
    }
}

class NotifListener : NotificationListenerService() {
    private val seen = LinkedHashMap<String, Int>()
    override fun onNotificationPosted(n: StatusBarNotification) {
        if (n.packageName == packageName || n.isOngoing) return
        val x = n.notification.extras; val title = x.getCharSequence("android.title")?.toString() ?: ""; val text = (x.getCharSequence("android.bigText") ?: x.getCharSequence("android.text"))?.toString() ?: ""
        if (n.notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY != 0) return
        val sig = (title + "\u0000" + text).hashCode(); if (seen.put(n.key, sig) == sig) return; if (seen.size > 200) seen.remove(seen.keys.first())
        Core.on(this, "notif", linkedMapOf("app" to Sys.appName(this, n.packageName), "titre" to title, "texte" to text)) { p -> Packed.id(p["app"]).let { it.isEmpty() || it == "*" || it == n.packageName } && "$title\n$text".contains(p["text"]?.trim() ?: "", true) }
    }
}
