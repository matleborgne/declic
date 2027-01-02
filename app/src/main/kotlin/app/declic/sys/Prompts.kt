package app.declic.sys

import android.app.Activity
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import app.declic.R
import app.declic.auto.A11y
import app.declic.auto.Front
import app.declic.core.CancelSignal
import app.declic.ui.PromptActivity
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger

/** Questions posées à l'utilisateur pendant l'exécution. Chaque appel bloque le fil du raccourci jusqu'à la réponse. */
object Prompts {
    class Spec(val kind: String, val title: String = "", val text: String = "", val value: Any? = null, val options: List<String> = emptyList(), val multi: Boolean = false, val intent: Intent? = null, val goal: Goal? = null) { val result = CompletableFuture<Any?>() }

    val pending = ConcurrentHashMap<Int, Spec>()
    private val ids = AtomicInteger(1)
    val visible = AtomicInteger(0)

    /** Android interdit d'ouvrir un écran depuis l'arrière-plan sans l'accès « par-dessus les autres apps ». */
    fun canLaunch(c: Context) = visible.get() > 0 || Settings.canDrawOverlays(c)

    /** Écrans de lancement encore ouverts : après un passage par les Paramètres, ils repassent devant en un instant. */
    val launchers = AtomicInteger(0)
    val guiding = AtomicInteger(0)
    private val turn = Any() // un seul écran du système à la fois, même si deux raccourcis tournent
    private fun awaitLaunch(c: Context) { if (launchers.get() > 0) for (k in 1..20) { if (canLaunch(c)) return; Thread.sleep(100) } }

    /** Ouvre un écran du système et attend le résultat. Le service d'accessibilité, s'il est actif, fait le geste. */
    fun guide(c: Context, g: Goal) = synchronized(turn) {
        if (g.reached()) return@synchronized
        val s = Spec("guide", "Un geste à faire : ${g.title}", goal = g)
        guiding.incrementAndGet(); Front.guideStart(g.pkg); A11y.expected = g
        // Si Déclic vient d'être relancé, Android met un moment à rebrancher le service.
        if (g.auto && Access.A11Y.granted(c)) Thread({ try { while (!s.result.isDone && !A11y.on) Thread.sleep(200); if (!s.result.isDone) A11y.need().drive(g) { !s.result.isDone } } catch (e: Exception) { Log.w("Declic", "Geste automatique impossible : ${e.message}") } }, "geste").start()
        try { run(c, s) } finally { A11y.expected = null; Front.guideEnd(); guiding.decrementAndGet() }
    }

    /** La personne lance autre chose : on renonce au geste resté en plan, sinon le nouveau raccourci l'attendrait sans rien montrer. */
    fun abandon() = pending.values.filter { it.goal != null }.forEach { it.result.completeExceptionally(CancelSignal()) }

    private fun run(c: Context, s: Spec): Any? {
        val id = ids.getAndIncrement(); pending[id] = s
        val i = Intent(c, PromptActivity::class.java).putExtra("id", id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        val nm = c.getSystemService(NotificationManager::class.java); var posted = false
        try {
            awaitLaunch(c)
            // Écran verrouillé : toucher la notification demande d'abord le déverrouillage.
            if (canLaunch(c) && !(s.goal != null && c.getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked)) c.startActivity(i) else {
                posted = true
                nm.notify(id + 5000, Notification.Builder(c, DeclicApp.CH_ASK).setSmallIcon(R.drawable.ic_bolt).setContentTitle(s.title.ifBlank { "Un raccourci attend votre réponse" }).setContentText(s.text.ifBlank { "Touchez pour répondre" }).setAutoCancel(true)
                    .setContentIntent(PendingIntent.getActivity(c, id, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build())
            }
            return s.result.get(10, TimeUnit.MINUTES)
        } catch (e: ExecutionException) { throw e.cause ?: e } catch (_: TimeoutException) { throw CancelSignal() } finally { pending.remove(id); if (posted) nm.cancel(id + 5000) }
    }

    fun ask(c: Context, prompt: String, kind: String, def: String): Any? = run(c, Spec("ask:$kind", prompt.ifBlank { "Entrez une valeur" }, value = def))
    fun alert(c: Context, title: String, text: String, cancel: Boolean) { run(c, Spec("alert", title, text, multi = cancel)) }
    fun show(c: Context, title: String, v: Any?) { run(c, Spec("show", title, value = v)) }
    @Suppress("UNCHECKED_CAST") fun choose(c: Context, prompt: String, l: List<String>, multi: Boolean): List<Int> = run(c, Spec("choose", prompt.ifBlank { "Choisissez" }, options = l, multi = multi)) as List<Int>
    fun activity(c: Context, i: Intent): Intent = run(c, Spec("activity", "Touchez pour continuer", intent = i)) as Intent
    fun clip(c: Context): Any? = if (canLaunch(c)) run(c, Spec("clip")) else null

    /** À appeler depuis onStart / onStop de chaque écran. */
    fun shown(a: Activity, on: Boolean) { if (on) visible.incrementAndGet() else visible.decrementAndGet() }
}
