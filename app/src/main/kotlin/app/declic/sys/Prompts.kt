package app.declic.sys

import android.app.Activity
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.Settings
import app.declic.R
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
    class Spec(val kind: String, val title: String = "", val text: String = "", val value: Any? = null, val options: List<String> = emptyList(), val multi: Boolean = false, val intent: Intent? = null) { val result = CompletableFuture<Any?>() }

    val pending = ConcurrentHashMap<Int, Spec>()
    private val ids = AtomicInteger(1)
    val visible = AtomicInteger(0)

    /** Android interdit d'ouvrir un écran depuis l'arrière-plan sans l'accès « par-dessus les autres apps ». */
    fun canLaunch(c: Context) = visible.get() > 0 || Settings.canDrawOverlays(c)

    private fun run(c: Context, s: Spec): Any? {
        val id = ids.getAndIncrement(); pending[id] = s
        val i = Intent(c, PromptActivity::class.java).putExtra("id", id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        val nm = c.getSystemService(NotificationManager::class.java); var posted = false
        try {
            if (canLaunch(c)) c.startActivity(i) else {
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
