package app.declic.ui

import android.app.Activity
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import app.declic.R
import app.declic.core.Shortcut
import app.declic.sys.Store

/** Icônes sur l'écran d'accueil. */
object Pins {
    fun intent(c: Context, id: String) = Intent(c, RunActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra("id", id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)

    /** Icône adaptative : fond plein, symbole dans la zone toujours visible. */
    fun bitmap(c: Context, s: Shortcut): Bitmap {
        val n = 432; val b = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); val cv = Canvas(b); cv.drawColor(tileColor(s.color)); c.icon(s.icon, Color.WHITE).apply { setBounds(n * 31 / 100, n * 31 / 100, n * 69 / 100, n * 69 / 100); draw(cv) }; return b
    }
    private fun info(c: Context, s: Shortcut) = ShortcutInfo.Builder(c, s.id).setShortLabel(s.name.ifBlank { "Raccourci" }).setIcon(Icon.createWithAdaptiveBitmap(bitmap(c, s))).setIntent(intent(c, s.id)).build()

    fun pin(a: Activity, s: Shortcut) { val m = a.getSystemService(ShortcutManager::class.java); if (!m.isRequestPinShortcutSupported || !m.requestPinShortcut(info(a, s), null)) a.toast("Votre écran d'accueil n'accepte pas l'ajout direct. Utilisez le widget Déclic.") }
    /** Met à jour les icônes déjà posées et les raccourcis affichés en appui long sur l'app. */
    fun refresh(c: Context) { try { val m = c.getSystemService(ShortcutManager::class.java); val l = Store.all(c); m.updateShortcuts(l.filter { s -> m.pinnedShortcuts.any { it.id == s.id } }.map { info(c, it) }); m.dynamicShortcuts = l.take(4).map { info(c, it) } } catch (_: Exception) {} }
    fun removed(c: Context, id: String) { try { c.getSystemService(ShortcutManager::class.java).disableShortcuts(listOf(id), "Ce raccourci a été supprimé") } catch (_: Exception) {} }
}

/** Widget redimensionnable : tous les raccourcis, ou ceux d'un dossier. */
class GridWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) { ids.forEach { m.updateAppWidget(it, views(c, it)) } }
    override fun onDeleted(c: Context, ids: IntArray) { Store.prefs(c).edit().also { e -> ids.forEach { e.remove("w_$it") } }.apply() }
    companion object {
        fun views(c: Context, id: Int): RemoteViews {
            val f = Store.prefs(c).getString("w_$id", "")!!; val l = Store.all(c).filter { f.isEmpty() || it.folder == f }.take(40); val b = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(1)
            l.forEach { s -> b.addItem(s.id.hashCode().toLong(), RemoteViews(c.packageName, R.layout.widget_item).apply { setTextViewText(R.id.name, s.name); setImageViewIcon(R.id.icon, Icon.createWithResource(c, c.iconRes(s.icon)).setTint(Color.WHITE)); setInt(R.id.bg, "setColorFilter", tileColor(s.color)); setOnClickFillInIntent(R.id.tile, Intent().putExtra("id", s.id)) }) }
            return RemoteViews(c.packageName, R.layout.widget).apply { setRemoteAdapter(R.id.grid, b.build()); setEmptyView(R.id.grid, R.id.empty); setPendingIntentTemplate(R.id.grid, PendingIntent.getActivity(c, 10, Intent(c, RunActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)) }
        }
        fun refresh(c: Context) { try { val m = AppWidgetManager.getInstance(c); m.getAppWidgetIds(ComponentName(c, GridWidget::class.java)).forEach { m.updateAppWidget(it, views(c, it)) } } catch (_: Exception) {}; Pins.refresh(c); Tiles.refresh(c) }
    }
}

class WidgetConfig : Screen() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); setResult(RESULT_CANCELED); val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0); var ok = false
        fun pick(f: String) { ok = true; Store.prefs(this).edit().putString("w_$id", f).apply(); AppWidgetManager.getInstance(this).updateAppWidget(id, GridWidget.views(this, id)); setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)); finish() }
        val fs = Store.all(this).map { it.folder }.filter { it.isNotEmpty() }.distinct(); if (fs.isEmpty()) { pick(""); return }
        Sheet(this, "Raccourcis à afficher", onClose = { if (!ok) finish() }) { addView(card { addView(item("Tous", null, iconView("widgets", getColor(R.color.text2))) { pick("") }); fs.forEach { f -> addView(line()); addView(item(f, null, iconView("folder", getColor(R.color.text2))) { pick(f) }) } }) }.show()
    }
}

/** Six emplacements dans les Réglages rapides, chacun lié à un raccourci. */
object Tiles {
    val classes = listOf(Tile1::class.java, Tile2::class.java, Tile3::class.java, Tile4::class.java, Tile5::class.java, Tile6::class.java)
    fun get(c: Context, n: Int): Shortcut? = Store.prefs(c).getString("tile_$n", null)?.let { Store.get(c, it) }
    fun refresh(c: Context) = classes.forEach { try { TileService.requestListeningState(c, ComponentName(c, it)) } catch (_: Exception) {} }
    fun assign(a: Activity, s: Shortcut) {
        val n = classes.indices.firstOrNull { Store.prefs(a).getString("tile_$it", null) == s.id } ?: classes.indices.firstOrNull { get(a, it) == null } ?: run { a.toast("Les six tuiles sont déjà utilisées. Libérez-en une dans les Réglages de Déclic."); return }
        Store.prefs(a).edit().putString("tile_$n", s.id).apply(); refresh(a)
        if (Build.VERSION.SDK_INT >= 33) a.getSystemService(android.app.StatusBarManager::class.java).requestAddTileService(ComponentName(a, classes[n]), s.name, Icon.createWithResource(a, a.iconRes(s.icon)), a.mainExecutor) {}
        else a.toast("Ajoutez la tuile « Déclic ${n + 1} » depuis l'édition des Réglages rapides")
    }
}

abstract class SlotTile(private val n: Int) : TileService() {
    override fun onStartListening() { val s = Tiles.get(this, n); qsTile?.apply { label = s?.name ?: "Déclic ${n + 1}"; icon = Icon.createWithResource(this@SlotTile, iconRes(s?.icon ?: "bolt")); state = if (s == null) Tile.STATE_UNAVAILABLE else Tile.STATE_INACTIVE; updateTile() } }
    override fun onClick() {
        val s = Tiles.get(this, n) ?: return; val i = Pins.intent(this, s.id)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 20 + n, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)) else @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated") startActivityAndCollapse(i)
    }
}
class Tile1 : SlotTile(0); class Tile2 : SlotTile(1); class Tile3 : SlotTile(2); class Tile4 : SlotTile(3); class Tile5 : SlotTile(4); class Tile6 : SlotTile(5)
