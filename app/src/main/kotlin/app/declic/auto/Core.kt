package app.declic.auto

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.hardware.input.InputManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.BatteryManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.MediaStore
import android.util.Log
import app.declic.R
import app.declic.actions.Files
import app.declic.actions.Sys
import app.declic.core.Packed
import app.declic.core.Shortcut
import app.declic.core.Trigger
import app.declic.sys.Access
import app.declic.sys.DeclicApp
import app.declic.sys.Store
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Répartit les événements du système vers les raccourcis concernés. */
object Core {
    private const val TAG = "Declic"
    private val main = Handler(Looper.getMainLooper())
    private val lastFire = HashMap<String, Long>()

    fun triggers(c: Context, vararg types: String): List<Pair<Shortcut, Trigger>> = Store.all(c).toList().flatMap { s -> s.triggers.filter { it.enabled && (types.isEmpty() || it.type in types) }.map { s to it } }

    private fun paused(c: Context) = Store.prefs(c).getBoolean("paused", false)

    /** Aligne le service, les alarmes et les lieux surveillés sur les automatisations actives. */
    fun sync(c: Context) = main.post {
        val a = c.applicationContext; val t = if (paused(a)) emptyList() else triggers(a); val live = t.any { it.second.type !in setOf("time", "sun", "alarm", "nfc", "sms", "boot", "place") } || Runner.active.isNotEmpty()
        val i = Intent(a, CoreService::class.java)
        // Arrêt différé : Android plante une app qui arrête un service avant qu'il soit passé au premier plan.
        main.removeCallbacks(stopper)
        try { if (live) a.startForegroundService(i) else main.postDelayed(stopper, 3000) } catch (e: Exception) { Log.w(TAG, "Service non démarré : ${e.message}") }
        schedule(a); places(a)
    }

    private val stopper = Runnable { CoreService.me?.stopSelf() }

    fun fire(c: Context, s: Shortcut, t: Trigger, input: Any? = null) {
        if (paused(c)) return
        val now = android.os.SystemClock.elapsedRealtime()
        synchronized(lastFire) { if (now - (lastFire[t.id] ?: -10000) < 1500) return; lastFire[t.id] = now }
        if (t.confirm) {
            val run = PendingIntent.getBroadcast(c, t.id.hashCode(), Intent(c, EventReceiver::class.java).setAction("run").putExtra("id", s.id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            pendingInput[s.id] = input
            val n = Notification.Builder(c, DeclicApp.CH_ASK).setSmallIcon(R.drawable.ic_bolt).setContentTitle("Exécuter « ${s.name} » ?").setContentText(Triggers.all[t.type]?.title).setContentIntent(run).setAutoCancel(true)
                .addAction(Notification.Action.Builder(null, "Exécuter", run).build()).build()
            c.getSystemService(NotificationManager::class.java).notify(s.id.hashCode(), n)
        } else Runner.start(c, s, input)
    }
    val pendingInput = HashMap<String, Any?>()

    fun on(c: Context, type: String, input: Any? = null, match: (Map<String, String>) -> Boolean) { triggers(c, type).filter { match(it.second.p) }.forEach { fire(c, it.first, it.second, input) } }
    fun state(c: Context, type: String, on: Boolean) = on(c, type) { (it["ev"] ?: "on") == if (on) "on" else "off" }

    // Heures : une seule alarme Android, réglée sur la prochaine échéance.
    @android.annotation.SuppressLint("MissingPermission") private fun pos(c: Context): Pair<Double, Double>? {
        val p = Store.prefs(c)
        try { if (Access.LOCATION.granted(c)) { val lm = c.getSystemService(LocationManager::class.java); lm.allProviders.mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }?.let { p.edit().putFloat("lat", it.latitude.toFloat()).putFloat("lon", it.longitude.toFloat()).apply() } } } catch (_: Exception) {}
        return if (p.contains("lat")) p.getFloat("lat", 0f).toDouble() to p.getFloat("lon", 0f).toDouble() else null
    }

    private fun alarmIntent(c: Context) = PendingIntent.getBroadcast(c, 1, Intent(c, EventReceiver::class.java).setAction("time"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun schedule(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java); val now = ZonedDateTime.now(); val p = Store.prefs(c); val ts = if (paused(c)) emptyList() else triggers(c, "time", "sun", "alarm"); val pos = if (ts.any { it.second.type == "sun" }) pos(c) else null
        // Une échéance en cours de traitement ne doit pas être perdue si l'app redémarre à ce moment-là.
        val pending = p.getLong("next", 0); if (pending in 1..System.currentTimeMillis() && ts.isNotEmpty()) { if (System.currentTimeMillis() - pending < 10 * 60_000) { due(c); return } }
        val times = ts.mapNotNull { (_, t) -> if (t.type == "alarm") am.nextAlarmClock?.triggerTime else Triggers.next(t, now, pos)?.toInstant()?.toEpochMilli() }
        val next = times.minOrNull(); p.edit().putLong("next", next ?: 0).apply()
        if (next == null) { am.cancel(alarmIntent(c)); return }
        try { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, alarmIntent(c)) } catch (_: SecurityException) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, alarmIntent(c)) }
    }

    fun due(c: Context) {
        val p = Store.prefs(c); val at = p.getLong("next", 0); if (at == 0L || at > System.currentTimeMillis() + 1000) { schedule(c); return }
        p.edit().putLong("next", 0).apply(); val before = Instant.ofEpochMilli(at - 1).atZone(ZoneId.systemDefault()); val ps = pos(c)
        triggers(c, "time", "sun").forEach { (s, t) -> if (Triggers.next(t, before, ps)?.toInstant()?.toEpochMilli() == at) fire(c, s, t) }
        if (p.getLong("alarmAt", 0) == at) triggers(c, "alarm").forEach { fire(c, it.first, it.second) }
        c.getSystemService(AlarmManager::class.java).nextAlarmClock?.let { p.edit().putLong("alarmAt", it.triggerTime).apply() }
        main.postDelayed({ schedule(c) }, 1500)
    }
    fun rememberAlarm(c: Context) { c.getSystemService(AlarmManager::class.java).nextAlarmClock.let { Store.prefs(c).edit().putLong("alarmAt", it?.triggerTime ?: 0).apply() } }

    // Lieux : géorepérage intégré à Android, sans services Google.
    private val watched = HashMap<String, String>()
    @android.annotation.SuppressLint("MissingPermission")
    fun places(c: Context, force: Boolean = false) {
        val lm = c.getSystemService(LocationManager::class.java); val want = if (paused(c) || !Access.LOCATION.granted(c)) emptyMap() else triggers(c, "place").filter { Triggers.place(it.second.p["place"]) != null }.associate { it.second.id to (it.second.p["place"] ?: "") }
        if (force) watched.clear()
        fun pi(id: String) = PendingIntent.getBroadcast(c, id.hashCode(), Intent(c, EventReceiver::class.java).setAction("place").setData(Uri.parse("declic-lieu:$id")), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        (watched.keys - want.keys).forEach { lm.removeProximityAlert(pi(it)); watched.remove(it); Store.prefs(c).edit().remove("in_$it").apply() }
        want.forEach { (id, v) -> if (watched[id] != v) { val p = Triggers.place(v)!!; try { lm.removeProximityAlert(pi(id)); lm.addProximityAlert(p.lat, p.lon, p.radius, -1, pi(id)); watched[id] = v } catch (e: Exception) { Log.w(TAG, "Lieu non surveillé : ${e.message}") } } }
    }

    fun place(c: Context, id: String, entering: Boolean) {
        val (s, t) = triggers(c, "place").firstOrNull { it.second.id == id } ?: return; val p = Store.prefs(c)
        val known = p.contains("in_$id"); val was = p.getBoolean("in_$id", false); p.edit().putBoolean("in_$id", entering).apply()
        // Le premier signal indique seulement où l'on se trouve au moment de l'enregistrement.
        if (!known || was == entering || (t.p["ev"] != "out") != entering) return
        if (Triggers.inWindow(LocalTime.now(), Triggers.parseTime(t.p["from"]), Triggers.parseTime(t.p["to"]))) fire(c, s, t)
    }
}

/** Reçoit alarmes, démarrage, SMS, lieux et confirmations, même si l'app était arrêtée. */
class EventReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        when (i.action) {
            "time" -> Core.due(c)
            "run" -> { val id = i.getStringExtra("id") ?: return; c.getSystemService(NotificationManager::class.java).cancel(id.hashCode()); Store.get(c, id)?.let { Runner.start(c, it, Core.pendingInput.remove(id)) } }
            "stop" -> Runner.stopAll()
            "place" -> { val id = i.data?.schemeSpecificPart ?: return; if (i.hasExtra(LocationManager.KEY_PROXIMITY_ENTERING)) Core.place(c, id, i.getBooleanExtra(LocationManager.KEY_PROXIMITY_ENTERING, false)) }
            Intent.ACTION_BOOT_COMPLETED -> { Files.clean(c); Core.rememberAlarm(c); Core.places(c, true); Core.sync(c); Core.on(c, "boot") { true } }
            Intent.ACTION_MY_PACKAGE_REPLACED -> { Core.rememberAlarm(c); Core.places(c, true); Core.sync(c) }
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> { Store.prefs(c).edit().putLong("next", 0).apply(); Core.schedule(c) }
            AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED -> {
                // Quand une alarme sonne, Android annonce aussitôt la suivante : on traite d'abord celle qui vient d'arriver à échéance.
                val at = Store.prefs(c).getLong("alarmAt", 0); if (at == 0L || at > System.currentTimeMillis()) { Core.rememberAlarm(c); Core.schedule(c) }
            }
        }
    }
}

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != android.provider.Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val m = android.provider.Telephony.Sms.Intents.getMessagesFromIntent(i) ?: return; if (m.isEmpty()) return
        val from = m[0].displayOriginatingAddress ?: ""; val text = m.joinToString("") { it.displayMessageBody ?: "" }
        Core.on(c, "sms", linkedMapOf("expediteur" to from, "texte" to text)) { p -> sameNumber(p["from"], from) && text.contains(p["text"] ?: "", true) }
    }
    companion object {
        /** Compare les neuf derniers chiffres : 06 12… et +33 6 12… désignent la même ligne. */
        fun sameNumber(want: String?, got: String): Boolean {
            if (want.isNullOrBlank()) return true; val a = want.filter { it.isDigit() }; val b = got.filter { it.isDigit() }
            return if (a.length < 6 || b.length < 6) want.trim().equals(got.trim(), true) else a.takeLast(9) == b.takeLast(9)
        }
    }
}

class CoreService : Service() {
    private var level = -1; private var plugged: Boolean? = null; private var saver = false; private var dnd = false; private var keyboard = false; private var car: Boolean? = null; private var headset: Boolean? = null; private var lastShot = 0L
    private val ssids = HashMap<Network, String>()
    private val h = Handler(Looper.getMainLooper())

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        foreground(); Front.watch(this); return START_STICKY
    }

    private fun foreground() {
        val running = Runner.active.values.map { it.shortcut.name }; val n = Core.triggers(this).size
        val b = Notification.Builder(this, DeclicApp.CH_BG).setSmallIcon(R.drawable.ic_bolt).setOngoing(true).setShowWhen(false).setContentTitle(if (running.isNotEmpty()) "En cours : ${running.joinToString()}" else if (n == 1) "1 automatisation active" else "$n automatisations actives")
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, app.declic.ui.MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        if (running.isNotEmpty()) b.addAction(Notification.Action.Builder(null, "Arrêter", PendingIntent.getBroadcast(this, 2, Intent(this, EventReceiver::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)).build())
        try { if (android.os.Build.VERSION.SDK_INT >= 34) startForeground(1, b.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(1, b.build()) } catch (e: Exception) { Log.w("Declic", "Premier plan refusé : ${e.message}"); stopSelf() }
    }

    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1); val p = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
                    val b = level; level = l; if (b != l) Core.on(c, "battery", l.toDouble()) { Triggers.batteryHit(it["op"], it["n"]?.toDoubleOrNull()?.toInt() ?: 20, b, l) }
                    val w = plugged; plugged = p; if (w != null && w != p) Core.state(c, "charger", p)
                }
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> { val s = c.getSystemService(PowerManager::class.java).isPowerSaveMode; if (s != saver) { saver = s; Core.state(c, "saver", s) } }
                Intent.ACTION_AIRPLANE_MODE_CHANGED -> Core.state(c, "airplane", i.getBooleanExtra("state", false))
                NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED -> { val d = dndOn(); if (d != dnd) { dnd = d; Core.state(c, "dnd", d) } }
                Intent.ACTION_SCREEN_ON -> { Front.watch(c); Core.on(c, "screen") { it["ev"] == "on" } }
                Intent.ACTION_SCREEN_OFF -> { Front.stop(); Core.on(c, "screen") { it["ev"] == "off" } }
                Intent.ACTION_USER_PRESENT -> Core.on(c, "screen") { (it["ev"] ?: "unlock") == "unlock" }
                Intent.ACTION_HEADSET_PLUG -> { val on = i.getIntExtra("state", 0) == 1; val w = headset; headset = on; if (!isInitialStickyBroadcast && w != on) Core.state(c, "headset", on) }
                BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val d = (if (android.os.Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) else @Suppress("DEPRECATION") i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)) ?: return
                    val on = i.action == BluetoothDevice.ACTION_ACL_CONNECTED; val ev = if (on) "on" else "off"; val name = try { d.name } catch (_: SecurityException) { null } ?: d.address
                    Core.on(c, "bt", name) { (it["ev"] ?: "on") == ev && Packed.id(it["dev"]).let { x -> x.isEmpty() || x == "*" || x.equals(d.address, true) } }
                }
                CAR_UPDATED -> readCar()
            }
        }
    }

    private fun dndOn() = getSystemService(NotificationManager::class.java).currentInterruptionFilter.let { it != NotificationManager.INTERRUPTION_FILTER_ALL && it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN }

    /** Android Auto publie son état par ce fournisseur (même mécanisme que la bibliothèque CarConnection). */
    private fun readCar() { Thread {
        val v = try { contentResolver.query(Uri.parse("content://androidx.car.app.connection"), arrayOf("CarConnectionState"), null, null, null)?.use { if (it.moveToFirst()) it.getInt(0) else 0 } ?: 0 } catch (_: Exception) { 0 }
        h.post { val on = v != 0; val w = car; car = on; if (w != null && w != on) Core.state(this, "car", on) }
    }.start() }

    private val net = object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
        override fun onCapabilitiesChanged(n: Network, k: NetworkCapabilities) { h.post { val s = Sys.ssid(k) ?: ""; val w = ssids.put(n, s); if (primedNet && (w == null || (w.isEmpty() && s.isNotEmpty()))) wifi(s, "on", w != null) } }
        override fun onLost(n: Network) { h.post { val s = ssids.remove(n) ?: return@post; wifi(s, "off", false) } }
    }
    private var primedNet = false
    private fun wifi(s: String, ev: String, nameOnly: Boolean) = Core.on(this, "wifi", s) { p -> val w = p["ssid"]?.trim().orEmpty(); (p["ev"] ?: "on") == ev && (if (w.isEmpty()) !nameOnly else w == s) }

    private val input = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(id: Int) = check(); override fun onInputDeviceRemoved(id: Int) = check(); override fun onInputDeviceChanged(id: Int) = check()
        private fun check() { val k = hasKeyboard(); if (k != keyboard) { keyboard = k; Core.state(this@CoreService, "keyboard", k) } }
    }
    private fun hasKeyboard() = getSystemService(InputManager::class.java).let { m -> m.inputDeviceIds.any { id -> m.getInputDevice(id)?.let { !it.isVirtual && it.isExternal && it.keyboardType == android.view.InputDevice.KEYBOARD_TYPE_ALPHABETIC } == true } }

    private val shots = object : ContentObserver(h) {
        override fun onChange(self: Boolean, u: Uri?) {
            if (Core.triggers(this@CoreService, "shot").isEmpty() || !Access.IMAGES.granted(this@CoreService)) return
            h.postDelayed({ try { Files.recent(this@CoreService, 1, "shot").firstOrNull()?.let { f -> val id = Uri.parse(f.uri).lastPathSegment!!.toLong(); if (id > lastShot) { lastShot = id; Core.on(this@CoreService, "shot", f) { true } } } } catch (_: Exception) {} }, 800)
        }
    }

    override fun onCreate() {
        super.onCreate(); me = this; foreground()
        saver = getSystemService(PowerManager::class.java).isPowerSaveMode; dnd = dndOn(); keyboard = hasKeyboard(); Sys.watchTorch(this)
        registerReceiver(rx, IntentFilter().apply {
            listOf(Intent.ACTION_BATTERY_CHANGED, PowerManager.ACTION_POWER_SAVE_MODE_CHANGED, Intent.ACTION_AIRPLANE_MODE_CHANGED, NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED, Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF, Intent.ACTION_USER_PRESENT, Intent.ACTION_HEADSET_PLUG, BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED).forEach { addAction(it) }
        })
        // Cette annonce vient d'une autre app (Android Auto) ; elle ne sert qu'à relire l'état auprès du fournisseur.
        registerReceiver(object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = readCar() }.also { carRx = it }, IntentFilter(CAR_UPDATED), RECEIVER_EXPORTED)
        readCar()
        getSystemService(ConnectivityManager::class.java).registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(), net)
        h.postDelayed({ primedNet = true }, 3000)
        getSystemService(InputManager::class.java).registerInputDeviceListener(input, h)
        try { lastShot = Files.recent(this, 1, "shot").firstOrNull()?.let { Uri.parse(it.uri).lastPathSegment!!.toLong() } ?: 0 } catch (_: Exception) {}
        contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, shots)
    }
    private var carRx: BroadcastReceiver? = null

    override fun onDestroy() {
        me = null; Front.stop()
        unregisterReceiver(rx); carRx?.let { unregisterReceiver(it) }; getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(net)
        getSystemService(InputManager::class.java).unregisterInputDeviceListener(input); contentResolver.unregisterContentObserver(shots); super.onDestroy()
    }
    companion object { @Volatile var me: CoreService? = null; const val CAR_UPDATED = "androidx.car.app.connection.action.CAR_CONNECTION_UPDATED" }
}
