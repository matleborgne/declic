package app.declic.auto

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import app.declic.actions.Args
import app.declic.actions.Registry
import app.declic.actions.Sys
import app.declic.core.Action
import app.declic.core.ActionError
import app.declic.core.CancelSignal
import app.declic.core.Host
import app.declic.core.Run
import app.declic.core.Shortcut
import app.declic.sys.DeclicApp
import app.declic.sys.Prompts
import java.util.concurrent.ConcurrentHashMap

sealed class Outcome { class Done(val value: Any?) : Outcome(); object Cancelled : Outcome(); class Failed(val actionId: String?, val message: String) : Outcome() }

object Runner {
    val active = ConcurrentHashMap<String, Run>()
    private val main = Handler(Looper.getMainLooper())

    private class AndroidHost(val c: Context) : Host {
        override fun exec(a: Action, run: Run): Any? = (Registry[a.type]?.run ?: throw IllegalStateException("Action inconnue : ${a.type}. Elle vient peut-être d'une version plus récente.")).invoke(Args(c, run, a))
        override fun menu(prompt: String, options: List<String>): Int? = if (options.isEmpty()) null else Prompts.choose(c, prompt, options, false).firstOrNull()
        override fun ask(prompt: String): Any? = Prompts.ask(c, prompt, "text", "")
        override fun clipboard(): Any? = Sys.clip(c)
    }

    fun nested(c: Context, s: Shortcut, input: Any?, parent: Run): Any? {
        if (parent.depth >= 20) throw IllegalStateException("Trop de raccourcis imbriqués")
        val r = Run(AndroidHost(c), s, input, parent.depth + 1, parent)
        try { return r.execute() } catch (e: ActionError) { throw IllegalStateException("« ${s.name} » : ${e.message}") }
    }

    /** Lance un raccourci en arrière-plan. Un raccourci déjà en cours n'est pas relancé. */
    fun start(ctx: Context, s: Shortcut, input: Any? = null, onStep: ((String) -> Unit)? = null, onDone: ((Outcome) -> Unit)? = null) {
        val c = ctx.applicationContext; val r = Run(AndroidHost(c), Shortcut.from(s.json()), input)
        if (active.putIfAbsent(s.id, r) != null) { main.post { onDone?.invoke(Outcome.Failed(null, "Ce raccourci est déjà en cours")) }; return }
        r.onStep = onStep?.let { f -> { id -> main.post { f(id) } } }
        Core.sync(c)
        Thread({
            val wl = c.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "declic:run"); wl.acquire(30 * 60_000L)
            val o = try { Outcome.Done(r.execute()) } catch (_: CancelSignal) { Outcome.Cancelled } catch (e: ActionError) { Outcome.Failed(e.actionId, e.message ?: "Erreur") } catch (e: Throwable) { Outcome.Failed(null, e.message ?: e.javaClass.simpleName) }
            if (wl.isHeld) wl.release()
            active.remove(s.id)
            if (o is Outcome.Failed && onDone == null) error(c, s, o)
            main.post { onDone?.invoke(o); Core.sync(c) }
        }, "raccourci-${s.id}").start()
    }

    fun error(c: Context, s: Shortcut, o: Outcome.Failed) {
        val title = o.actionId?.let { id -> s.actions.firstOrNull { it.id == id } }?.let { Registry[it.type]?.title }
        val i = Intent(c, app.declic.ui.EditorActivity::class.java).putExtra("id", s.id).putExtra("error", o.actionId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        Sys.notify(c, "« ${s.name} » s'est arrêté", (if (title != null) "$title : " else "") + o.message, true, DeclicApp.CH_ERR, PendingIntent.getActivity(c, s.id.hashCode(), i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    }
    fun stopAll() = active.values.forEach { it.cancel() }
}
