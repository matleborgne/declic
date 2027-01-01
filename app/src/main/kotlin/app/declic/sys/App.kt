package app.declic.sys

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.util.AtomicFile
import app.declic.auto.Core
import app.declic.core.Shortcut
import app.declic.core.Values
import app.declic.core.objects
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class DeclicApp : Application() {
    override fun onCreate() {
        super.onCreate()
        app = this
        // Le service Shizuku charge aussi nos classes, mais dans un processus sans Application.
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_BG, "Automatisations actives", NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) })
        nm.createNotificationChannel(NotificationChannel(CH_MSG, "Messages des raccourcis", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_ASK, "Questions et confirmations", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_ERR, "Erreurs", NotificationManager.IMPORTANCE_DEFAULT))
        Core.sync(this)
    }

    companion object {
        lateinit var app: DeclicApp
        const val CH_BG = "bg"; const val CH_MSG = "msg"; const val CH_ASK = "ask"; const val CH_ERR = "err"
    }
}

/** Raccourcis et préférences, en JSON dans le stockage privé de l'app. */
object Store {
    private var cache: MutableList<Shortcut>? = null
    private fun file(c: Context) = AtomicFile(File(c.filesDir, "raccourcis.json"))

    @Synchronized fun all(c: Context): MutableList<Shortcut> = cache ?: load(c).also { cache = it }

    private fun load(c: Context): MutableList<Shortcut> {
        val f = file(c)
        if (!f.baseFile.exists()) return Gallery.starters().toMutableList()
        return try { decode(String(f.readFully())).toMutableList() } catch (e: Exception) {
            f.baseFile.copyTo(File(c.filesDir, "raccourcis-illisible-${System.currentTimeMillis()}.json"), true); ArrayList()
        }
    }

    fun encode(l: List<Shortcut>): String = JSONObject().put("format", 1).put("shortcuts", JSONArray(l.map { it.json() })).toString(1)

    fun decode(s: String): List<Shortcut> {
        val t = s.trim()
        if (t.startsWith("[")) return JSONArray(t).objects().map { Shortcut.from(it) }
        val o = JSONObject(t)
        return if (o.has("shortcuts")) o.getJSONArray("shortcuts").objects().map { Shortcut.from(it) } else listOf(Shortcut.from(o))
    }

    fun get(c: Context, id: String): Shortcut? = all(c).firstOrNull { it.id == id }
    fun find(c: Context, nameOrId: String): Shortcut? = get(c, nameOrId) ?: all(c).firstOrNull { it.name.equals(nameOrId.trim(), true) }

    @Synchronized fun put(c: Context, s: Shortcut) { val l = all(c); val i = l.indexOfFirst { it.id == s.id }; if (i >= 0) l[i] = s else l.add(s); save(c) }
    @Synchronized fun remove(c: Context, id: String) { all(c).removeAll { it.id == id }; save(c) }

    @Synchronized fun save(c: Context) {
        val f = file(c); val o = f.startWrite()
        try { o.write(encode(all(c)).toByteArray()); f.finishWrite(o) } catch (e: Exception) { f.failWrite(o); throw e }
        Core.sync(c); app.declic.ui.GridWidget.refresh(c)
    }

    fun reload() { cache = null }

    fun prefs(c: Context) = c.getSharedPreferences("prefs", Context.MODE_PRIVATE)!!

    // Contenus gardés entre deux exécutions (« Stocker un contenu »)
    private fun data(c: Context) = c.getSharedPreferences("contenus", Context.MODE_PRIVATE)
    fun kvGet(c: Context, k: String): Any? = data(c).getString(k, null)?.let { Values.fromJson(JSONArray(it).opt(0)) }
    fun kvSet(c: Context, k: String, v: Any?) = data(c).edit().putString(k, JSONArray().put(Values.toJson(v)).toString()).apply()
    fun kvDel(c: Context, k: String) = data(c).edit().remove(k).apply()
}
