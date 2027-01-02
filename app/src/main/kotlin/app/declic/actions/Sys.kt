package app.declic.actions

import android.app.Notification
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiInfo
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telephony.SubscriptionManager
import app.declic.R
import app.declic.auto.NotifListener
import app.declic.core.FileVal
import app.declic.core.Run
import app.declic.core.Values
import app.declic.sys.DeclicApp
import app.declic.sys.Prompts
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

object Sys {
    private val ids = AtomicInteger(1000)

    fun notify(c: Context, title: String, text: String, sound: Boolean = true, channel: String = DeclicApp.CH_MSG, tap: android.app.PendingIntent? = null) {
        val n = Notification.Builder(c, channel).setSmallIcon(R.drawable.ic_bolt).setContentTitle(title).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true)
        if (!sound) n.setSilentCompat()
        if (tap != null) n.setContentIntent(tap)
        c.getSystemService(NotificationManager::class.java).notify(ids.incrementAndGet(), n.build())
    }

    // setSilent n'existe pas dans le Builder du système : un groupe muet produit le même effet.
    private fun Notification.Builder.setSilentCompat() = setGroup("muet").setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)

    fun start(c: Context, i: Intent) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!Prompts.canLaunch(c)) throw IllegalStateException("Android empêche d'ouvrir une app en arrière-plan : autorisez « Affichage par-dessus les autres apps »")
        try { c.startActivity(i) } catch (e: android.content.ActivityNotFoundException) { throw IllegalStateException("Aucune app installée ne peut faire cela") }
    }

    fun appName(c: Context, pkg: String): String = try { c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, 0)).toString() } catch (_: Exception) { pkg }

    /** Pourcentage perçu → valeur du système, selon la courbe utilisée par le curseur d'Android. */
    fun brightness(pct: Double): Int {
        val x = pct.coerceIn(0.0, 100.0) / 100
        val a = 0.17883277; val b = 0.28466892; val k = 0.55991073
        val l = (if (x <= .5) (x / .5) * (x / .5) else Math.exp((x - k) / a) + b) / 12
        return (1 + l.coerceIn(0.0, 1.0) * 254).toInt().coerceIn(1, 255)
    }

    @Volatile var torchOn = false; private var torchReady = false
    fun torch(c: Context, on: Boolean) {
        val cm = c.getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } ?: throw IllegalStateException("Ce téléphone n'a pas de lampe torche")
        cm.setTorchMode(id, on); torchOn = on
    }
    fun watchTorch(c: Context) { if (torchReady) return; torchReady = true; try { c.getSystemService(CameraManager::class.java).registerTorchCallback(c.mainExecutor, object : CameraManager.TorchCallback() { override fun onTorchModeChanged(id: String, enabled: Boolean) { torchOn = enabled } }) } catch (_: Exception) {} }

    fun airplane(c: Context) = Settings.Global.getInt(c.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1

    /** Commande lancée avec les droits ordinaires de Déclic, jamais ceux du débogage. */
    fun shell(cmd: String, run: Run): String {
        val p = ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start(); p.outputStream.close()
        val out = CompletableFuture.supplyAsync { p.inputStream.bufferedReader().use { r -> val b = CharArray(200_000); var n = 0; while (n < b.size) { val k = r.read(b, n, b.size - n); if (k < 0) break; n += k }; String(b, 0, n) } }
        try { val end = System.currentTimeMillis() + 30_000; while (!p.waitFor(100, TimeUnit.MILLISECONDS) && !out.isDone) { run.checkCancelled(); if (System.currentTimeMillis() > end) throw IllegalStateException("La commande n'a pas répondu en 30 secondes") }
            val t = out.get(5, TimeUnit.SECONDS).trim(); p.destroy(); val code = if (p.waitFor(2, TimeUnit.SECONDS)) p.exitValue() else 0
            if (code != 0 && code != 143) throw IllegalStateException(t.lines().firstOrNull { it.isNotBlank() }?.take(200) ?: "La commande a échoué ($code)"); return t
        } finally { p.destroyForcibly() }
    }

    /** Identifiant de ligne → nom affiché, pour chaque SIM ou eSIM active. */
    fun sims(c: Context): List<Pair<Int, String>> = try {
        (c.getSystemService(SubscriptionManager::class.java).activeSubscriptionInfoList ?: emptyList()).map { s ->
            val n = s.displayName?.toString().orEmpty(); val o = s.carrierName?.toString().orEmpty()
            s.subscriptionId to (if (n.isBlank()) o else if (o.isBlank() || o.equals(n, true)) n else "$n ($o)").ifBlank { "SIM ${s.simSlotIndex + 1}" }
        }
    } catch (_: SecurityException) { emptyList() }

    fun ssid(caps: NetworkCapabilities?): String? = (caps?.transportInfo as? WifiInfo)?.ssid?.removeSurrounding("\"")?.takeIf { it != "<unknown ssid>" && it.isNotEmpty() }

    /** Lire le nom du réseau demande un rappel avec l'option « position ». */
    fun currentSsid(c: Context): String? {
        val cm = c.getSystemService(ConnectivityManager::class.java); val f = CompletableFuture<String?>()
        val cb = object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) { override fun onCapabilitiesChanged(n: android.net.Network, k: NetworkCapabilities) { f.complete(ssid(k)) } }
        cm.registerNetworkCallback(android.net.NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), cb)
        return try { f.get(2, TimeUnit.SECONDS) } catch (_: Exception) { null } finally { cm.unregisterNetworkCallback(cb) }
    }

    fun net(c: Context, what: String): Any? {
        val cm = c.getSystemService(ConnectivityManager::class.java); val k = cm.getNetworkCapabilities(cm.activeNetwork)
        return when (what) {
            "ssid" -> currentSsid(c) ?: if (!app.declic.sys.Access.LOCATION.granted(c)) throw IllegalStateException("Autorisez la position pour lire le nom du Wi-Fi") else null
            "ip" -> cm.getLinkProperties(cm.activeNetwork)?.linkAddresses?.map { it.address }?.firstOrNull { it is java.net.Inet4Address }?.hostAddress
            "pubip" -> Values.text(Http.call(c, "GET", "https://api.ipify.org", emptyMap(), null, null))
            "vpn" -> k?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            "online" -> k?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            else -> when { k == null -> "aucune"; k.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"; k.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"; k.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"; else -> "autre" }
        }
    }

    fun clip(c: Context): Any? = read(c) ?: Prompts.clip(c)
    fun read(c: Context): Any? {
        val i = try { c.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0) } catch (_: Exception) { null } ?: return null
        return i.uri?.takeIf { it.scheme == "content" && i.text == null }?.let { Files.fromUri(c, it) } ?: i.coerceToText(c)?.toString()
    }
    fun setClip(c: Context, v: Any?) = c.getSystemService(ClipboardManager::class.java).setPrimaryClip(if (v is FileVal) ClipData.newUri(c.contentResolver, v.name, Files.shareable(c, v)) else ClipData.newPlainText("Déclic", Values.text(v)))

    fun nowPlaying(c: Context): Any? {
        val m = c.getSystemService(android.media.session.MediaSessionManager::class.java).getActiveSessions(android.content.ComponentName(c, NotifListener::class.java)).firstOrNull() ?: return null
        val d = m.metadata ?: return null
        return linkedMapOf("titre" to (d.getString(MediaMetadata.METADATA_KEY_TITLE) ?: ""), "artiste" to (d.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""), "album" to (d.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: ""), "app" to appName(c, m.packageName), "lecture" to (m.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING))
    }

    fun speak(c: Context, t: String, rate: Float, wait: Boolean, run: Run) {
        if (t.isBlank()) return
        val ready = CompletableFuture<Int>(); val done = CompletableFuture<Boolean>()
        val tts = TextToSpeech(c) { ready.complete(it) }
        if (ready.get(10, TimeUnit.SECONDS) != TextToSpeech.SUCCESS) { tts.shutdown(); throw IllegalStateException("Aucune synthèse vocale installée. Sous GrapheneOS, installez par exemple RHVoice ou eSpeak.") }
        tts.language = Values.LOCALE; tts.setSpeechRate(rate)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { done.complete(true); if (!wait) tts.shutdown() }
            @Deprecated("") override fun onError(id: String?) { done.complete(false); if (!wait) tts.shutdown() }
        })
        t.chunked(TextToSpeech.getMaxSpeechInputLength() - 1).let { l -> l.forEachIndexed { k, s -> tts.speak(s, TextToSpeech.QUEUE_ADD, null, if (k == l.size - 1) "fin" else null) } }
        if (wait) try { while (!done.isDone) { run.checkCancelled(); Thread.sleep(100) } } finally { tts.stop(); tts.shutdown() }
    }

    fun sound(c: Context, u: Uri?, max: Double, run: Run) {
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()); mp.setDataSource(c, u ?: throw IllegalStateException("Aucun son défini")); mp.prepare(); mp.start()
            val end = System.currentTimeMillis() + (max * 1000).toLong(); Thread.sleep(50)
            while (mp.isPlaying && System.currentTimeMillis() < end) { run.checkCancelled(); Thread.sleep(50) }
        } finally { mp.release() }
    }

    fun record(c: Context, sec: Double, run: Run): FileVal {
        val f = Files.temp(c, "enregistrement.m4a"); val r = MediaRecorder(c)
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC); r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4); r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC); r.setAudioEncodingBitRate(128000); r.setAudioSamplingRate(44100)
            r.setOutputFile(File(Uri.parse(f.uri).path!!)); r.prepare(); r.start(); val end = System.currentTimeMillis() + (sec * 1000).toLong()
            try { while (System.currentTimeMillis() < end) { run.checkCancelled(); Thread.sleep(50) } } finally { r.stop() }
        } finally { r.release() }
        return f
    }
}
