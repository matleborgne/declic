package app.declic.auto

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Bitmap
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import app.declic.actions.Files
import app.declic.actions.Sys
import app.declic.core.FileVal
import app.declic.core.Packed
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** Détecte l'app au premier plan et exécute les gestes système. Rien n'est lu hors d'une action qui le demande. */
class A11y : AccessibilityService() {
    @Volatile var current: String? = null

    override fun onServiceConnected() { me = this }
    override fun onUnbind(i: android.content.Intent?): Boolean { me = null; return super.onUnbind(i) }
    override fun onInterrupt() {}

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val p = e.packageName?.toString() ?: return; val cls = e.className?.toString() ?: ""
        // Volet de notifications, clavier et fenêtres de Déclic ne comptent pas comme un changement d'app.
        if (p == "com.android.systemui" || p == "android" || (p == packageName && !cls.endsWith("MainActivity") && !cls.endsWith("EditorActivity")) || isKeyboard(p)) return
        val was = current; if (was == p) return; current = p
        if (was != null) Core.on(this, "app", Sys.appName(this, was)) { it["ev"] == "off" && Packed.id(it["app"]) == was }
        Core.on(this, "app", Sys.appName(this, p)) { it["ev"] != "off" && Packed.id(it["app"]) == p }
    }

    private var keyboards: Set<String> = emptySet(); private var keyboardsAt = 0L
    private fun isKeyboard(p: String): Boolean {
        val n = android.os.SystemClock.elapsedRealtime(); if (n - keyboardsAt > 60_000 || keyboards.isEmpty()) { keyboardsAt = n; keyboards = getSystemService(InputMethodManager::class.java).enabledInputMethodList.map { it.packageName }.toSet() }
        return p in keyboards
    }

    private fun roots(): List<AccessibilityNodeInfo> = windows.mapNotNull { it.root }.ifEmpty { listOfNotNull(rootInActiveWindow) }
    private fun walk(n: AccessibilityNodeInfo, f: (AccessibilityNodeInfo) -> Boolean): Boolean { if (f(n)) return true; for (i in 0 until n.childCount) { val c = n.getChild(i) ?: continue; if (walk(c, f)) return true }; return false }

    /** Touche le premier élément dont le texte correspond, en préférant une correspondance exacte. */
    fun tap(text: String): Boolean {
        val exact = ArrayList<AccessibilityNodeInfo>(); val part = ArrayList<AccessibilityNodeInfo>()
        roots().forEach { r -> walk(r) { n -> val t = listOfNotNull(n.text, n.contentDescription).map { it.toString().trim() }; if (n.isVisibleToUser) { if (t.any { it.equals(text, true) }) exact.add(n) else if (t.any { it.contains(text, true) }) part.add(n) }; false } }
        for (n in exact + part) { var x: AccessibilityNodeInfo? = n; while (x != null) { if (x.isClickable && x.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true; x = x.parent } }
        return false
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
