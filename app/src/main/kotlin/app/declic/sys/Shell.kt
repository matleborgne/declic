package app.declic.sys

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.Uri
import android.os.IBinder
import android.os.Parcel
import android.provider.Settings
import rikka.shizuku.Shizuku
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** Accès aux commandes réservées au système, par l'intermédiaire de Shizuku (droits du débogage Android). */
object Shell {
    enum class State { ABSENT, STOPPED, DENIED, READY }

    class Out(val code: Int, val text: String)

    fun state(c: Context): State = when {
        try { Shizuku.pingBinder() } catch (_: Throwable) { false } -> if (ready()) State.READY else State.DENIED
        installed(c) -> State.STOPPED
        else -> State.ABSENT
    }

    fun ready(): Boolean = try { Shizuku.pingBinder() && !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED } catch (_: Throwable) { false }

    private fun installed(c: Context) = try { c.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0); true } catch (_: Exception) { false }

    fun request(a: Activity) {
        when (state(a)) {
            State.DENIED -> Shizuku.requestPermission(7)
            State.STOPPED -> a.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")?.let { a.startActivity(it) }
            State.ABSENT -> try { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/"))) } catch (_: Exception) {}
            State.READY -> {}
        }
    }

    private var binder: CompletableFuture<IBinder>? = null

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(n: ComponentName?, b: IBinder?) { synchronized(Shell) { if (b != null) (binder ?: CompletableFuture<IBinder>().also { binder = it }).complete(b) } }
        override fun onServiceDisconnected(n: ComponentName?) { synchronized(Shell) { binder = null } }
    }

    private fun connect(): IBinder {
        if (!ready()) throw IllegalStateException("Cette action a besoin de Shizuku. Lancez Shizuku et autorisez Déclic, puis réessayez.")
        val f = synchronized(this) {
            binder?.takeIf { !it.isDone || (it.getNow(null)?.pingBinder() == true) } ?: CompletableFuture<IBinder>().also {
                binder = it
                val c = DeclicApp.app
                val v = c.packageManager.getPackageInfo(c.packageName, 0).longVersionCode.toInt()
                Shizuku.bindUserService(Shizuku.UserServiceArgs(ComponentName(c, ShellService::class.java)).daemon(false).processNameSuffix("shell").version(v), conn)
            }
        }
        return try { f.get(12, TimeUnit.SECONDS) } catch (e: java.util.concurrent.TimeoutException) { synchronized(this) { binder = null }; throw IllegalStateException("Shizuku ne répond pas") }
    }

    private fun call(code: Int, fill: (Parcel) -> Unit): Out {
        val b = connect(); val d = Parcel.obtain(); val r = Parcel.obtain()
        try { fill(d); b.transact(code, d, r, 0); return Out(r.readInt(), r.readString() ?: "") } finally { d.recycle(); r.recycle() }
    }

    fun exec(cmd: String): Out = call(ShellService.EXEC) { it.writeString(cmd) }

    /** Exécute et transforme tout échec en message clair. */
    fun must(cmd: String): String = exec(cmd).let { if (it.code != 0) throw IllegalStateException(it.text.trim().lines().firstOrNull { l -> l.isNotBlank() }?.take(200) ?: "La commande a échoué (${it.code})"); it.text.trim() }

    private fun checked(o: Out, what: String) { if (o.code != 0) throw IllegalStateException("$what : ${o.text.ifBlank { "échec" }}") }
    fun hotspot(on: Boolean) = checked(call(ShellService.TETHER) { it.writeInt(if (on) 1 else 0) }, "Partage de connexion")
    fun dataSim(subId: Int) = checked(call(ShellService.DATA_SIM) { it.writeInt(subId) }, "SIM de données")

    /** Écrit un réglage sécurisé : directement si l'app en a reçu le droit, sinon via Shizuku. */
    fun setting(c: Context, table: String, key: String, value: String) {
        if (c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED && table != "system") {
            val ok = try { if (table == "global") Settings.Global.putString(c.contentResolver, key, value) else Settings.Secure.putString(c.contentResolver, key, value) } catch (_: Exception) { false }
            if (ok) return
        }
        must("settings put $table ${q(key)} ${q(value)}")
    }

    fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"
}
