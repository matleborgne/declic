package app.declic.sys

import android.content.Context
import android.content.ContextWrapper
import android.net.TetheringManager
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.function.Supplier
import kotlin.system.exitProcess

/**
 * Tourne dans un processus séparé lancé par Shizuku, avec les droits « shell ».
 * Les API internes appelées ici sont celles qu'utilisent les Paramètres d'Android.
 */
class ShellService() : Binder() {
    private var base: Context? = null
    @Suppress("unused") constructor(c: Context) : this() { base = c }

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        val (c, t) = when (code) {
            EXEC -> attempt { exec(data.readString() ?: "") }
            TETHER -> { val on = data.readInt() == 1; attempt { tether(on) } }
            DATA_SIM -> { val id = data.readInt(); attempt { dataSim(id) } }
            DESTROY -> exitProcess(0)
            else -> return super.onTransact(code, data, reply, flags)
        }
        reply?.writeInt(c); reply?.writeString(t.take(200_000))
        return true
    }

    private fun attempt(f: () -> Pair<Int, String>): Pair<Int, String> = try { f() } catch (e: Throwable) {
        val r = generateSequence(e) { it.cause }.last(); 1 to (r.message ?: r.javaClass.simpleName)
    }

    private fun exec(cmd: String): Pair<Int, String> {
        val p = ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start()
        p.outputStream.close()
        val out = CompletableFuture.supplyAsync { p.inputStream.bufferedReader().readText() }
        if (!p.waitFor(30, TimeUnit.SECONDS)) { p.destroyForcibly(); return 124 to "La commande n'a pas répondu en 30 secondes" }
        return p.exitValue() to out.get(5, TimeUnit.SECONDS)
    }

    private class ShellContext(c: Context) : ContextWrapper(c) {
        override fun getPackageName() = "com.android.shell"
        override fun getOpPackageName() = "com.android.shell"
        override fun getAttributionTag(): String? = null
        override fun getApplicationContext(): Context = this
    }

    private fun context(): Context = ShellContext(base ?: systemContext().also { base = it })

    /** Anciennes versions de Shizuku, sans contexte fourni. Android exige ici le fil principal. */
    private fun systemContext(): Context {
        val f = CompletableFuture<Context>()
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            try { val at = Class.forName("android.app.ActivityThread"); f.complete(at.getMethod("getSystemContext").invoke(at.getMethod("systemMain").invoke(null)) as Context) } catch (e: Throwable) { f.completeExceptionally(e) }
        }
        return f.get(10, TimeUnit.SECONDS)
    }

    private fun service(name: String): IBinder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, name) as? IBinder
        ?: throw IllegalStateException("Service $name absent")

    /** TetheringManager existe depuis Android 11 ; il n'est public que depuis Android 16. */
    @android.annotation.SuppressLint("NewApi") private fun tether(on: Boolean): Pair<Int, String> {
        val cls = TetheringManager::class.java
        val ctor = cls.getDeclaredConstructor(Context::class.java, Supplier::class.java).apply { isAccessible = true }
        val tm = ctor.newInstance(context(), Supplier { service("tethering") })
        if (!on) { cls.getMethod("stopTethering", Int::class.javaPrimitiveType).invoke(tm, WIFI); return 0 to "" }
        val b = Class.forName("android.net.TetheringManager\$TetheringRequest\$Builder")
        val builder = b.getConstructor(Int::class.javaPrimitiveType).newInstance(WIFI)
        try { b.getMethod("setShouldShowEntitlementUi", Boolean::class.javaPrimitiveType).invoke(builder, false) } catch (_: ReflectiveOperationException) {}
        val req = b.getMethod("build").invoke(builder)
        val done = CompletableFuture<Int>()
        val cb = object : TetheringManager.StartTetheringCallback {
            override fun onTetheringStarted() { done.complete(0) }
            override fun onTetheringFailed(error: Int) { done.complete(if (error == 18) 0 else if (error == 0) -1 else error) }
        }
        cls.getMethod("startTethering", Class.forName("android.net.TetheringManager\$TetheringRequest"), Executor::class.java, TetheringManager.StartTetheringCallback::class.java)
            .invoke(tm, req, Executor { it.run() }, cb)
        val r = done.get(20, TimeUnit.SECONDS)
        return if (r == 0) 0 to "" else 1 to when (r) { 11 -> "l'opérateur n'a pas pu vérifier le droit au partage"; 3 -> "non disponible sur cet appareil"; 14 -> "droits insuffisants"; else -> "erreur Android $r" }
    }

    /** Comme le sélecteur de SIM des Paramètres : change la SIM de données puis active ses données. */
    private fun dataSim(subId: Int): Pair<Int, String> {
        val sub = Class.forName("com.android.internal.telephony.ISub\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, service("isub"))
        val iSub = Class.forName("com.android.internal.telephony.ISub")
        iSub.getMethod("setDefaultDataSubId", Int::class.javaPrimitiveType).invoke(sub, subId)
        val phone = Class.forName("com.android.internal.telephony.ITelephony\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, service("phone"))
        val iTel = Class.forName("com.android.internal.telephony.ITelephony")
        val int = Int::class.javaPrimitiveType; val bool = Boolean::class.javaPrimitiveType
        try { iTel.getMethod("setDataEnabledForReason", int, int, bool, String::class.java).invoke(phone, subId, 0, true, "com.android.shell") } catch (_: NoSuchMethodException) {
            iTel.getMethod("setDataEnabledForReason", int, int, bool).invoke(phone, subId, 0, true)
        }
        val now = iSub.getMethod("getDefaultDataSubId").invoke(sub) as Int
        return if (now == subId) 0 to "" else 1 to "Android n'a pas changé la SIM"
    }

    companion object { const val EXEC = 1; const val TETHER = 2; const val DATA_SIM = 3; const val DESTROY = 16777115; private const val WIFI = 0 }
}
