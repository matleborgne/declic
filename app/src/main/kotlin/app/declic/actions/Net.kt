package app.declic.actions

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.text.Html
import android.util.Xml
import app.declic.core.Values
import org.xmlpull.v1.XmlPullParser
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

object Http {
    fun fix(u: String): String { val t = u.trim(); return if (t.contains("://")) t else "https://$t" }

    private fun open(u: String, m: String, t: Int) = (URL(u).openConnection() as? HttpURLConnection ?: throw IllegalArgumentException("URL non prise en charge")).apply { requestMethod = m; connectTimeout = 20_000; readTimeout = t; setRequestProperty("User-Agent", "Declic/1.0 (Android)") }

    fun call(c: Context, m: String, url: String, h: Map<String, String>, body: ByteArray?, type: String?, raw: Boolean = false, timeout: Int = 30_000): Any? {
        val k = open(fix(url), m, timeout)
        try {
            if (type != null) k.setRequestProperty("Content-Type", type); h.forEach { (a, b) -> k.setRequestProperty(a, b) }
            if (body != null) { k.doOutput = true; k.outputStream.use { it.write(body) } }
            val code = k.responseCode; val ct = k.contentType ?: ""
            val b = (if (code >= 400) k.errorStream else k.inputStream)?.use { it.readMax(100 * 1024 * 1024) } ?: ByteArray(0)
            if (code >= 400) throw IllegalStateException("Le serveur a répondu $code" + String(b).trim().take(200).let { if (it.isEmpty() || it.startsWith("<")) "" else " : $it" })
            val mime = ct.substringBefore(';').trim().lowercase()
            val text = mime.isEmpty() || mime.startsWith("text/") || mime.contains("json") || mime.contains("xml") || mime.contains("javascript")
            if (!text) return Files.write(c, k.url.path.substringAfterLast('/').ifBlank { "telechargement" }, b).copy(mime = mime)
            val cs = Regex("charset=[\"']?([\\w-]+)", RegexOption.IGNORE_CASE).find(ct)?.groupValues?.get(1) ?: Regex("<meta[^>]+charset=[\"']?([\\w-]+)", RegexOption.IGNORE_CASE).find(String(b, 0, minOf(b.size, 2048)))?.groupValues?.get(1)
            val s = String(b, try { charset(cs ?: "UTF-8") } catch (_: Exception) { Charsets.UTF_8 })
            return if (raw) s else Values.parseJson(s) ?: s
        } catch (e: java.net.UnknownHostException) { throw IllegalStateException("Serveur introuvable. Vérifiez la connexion et l'autorisation Réseau de Déclic.")
        } catch (e: java.net.SocketTimeoutException) { throw IllegalStateException("Le serveur n'a pas répondu à temps")
        } catch (e: SecurityException) { throw IllegalStateException("L'accès au réseau est refusé à Déclic")
        } finally { k.disconnect() }
    }

    fun expand(url: String): String { var u = url; repeat(10) { val k = open(u, "GET", 15_000); k.instanceFollowRedirects = false; try { if (k.responseCode !in 300..399) return u; u = URL(URL(u), k.getHeaderField("Location") ?: return u).toString() } finally { k.disconnect() } }; return u }

    fun plain(h: String): String = Html.fromHtml(h.replace(Regex("<(script|style|noscript|svg|nav|footer|head)\\b.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " "), Html.FROM_HTML_MODE_COMPACT).toString().replace("\uFFFC", "").lines().joinToString("\n") { it.trim() }.replace(Regex("\n{3,}"), "\n\n").trim()

    fun rss(xml: String, n: Int): List<Map<String, Any?>> {
        val p = Xml.newPullParser(); p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false); p.setInput(xml.trim().reader())
        val out = ArrayList<Map<String, Any?>>(); var cur: LinkedHashMap<String, Any?>? = null
        while (p.next() != XmlPullParser.END_DOCUMENT && out.size < n) {
            if (p.eventType == XmlPullParser.START_TAG) when (p.name) {
                "item", "entry" -> cur = LinkedHashMap()
                "title" -> cur?.let { it["titre"] = plain(p.nextText()) }
                "link" -> cur?.let { val h = p.getAttributeValue(null, "href"); val t = h ?: p.nextText().trim(); if ("lien" !in it) it["lien"] = t }
                "pubDate", "published", "updated" -> cur?.let { val t = p.nextText().trim(); it.putIfAbsent("date", try { ZonedDateTime.parse(t, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME) } catch (_: Exception) { Values.date(t) ?: t }) }
                "description", "summary" -> cur?.let { it["resume"] = plain(p.nextText()).take(2000) }
            } else if (p.eventType == XmlPullParser.END_TAG && (p.name == "item" || p.name == "entry")) { cur?.let { out.add(it) }; cur = null }
        }
        return out
    }
}

object Geo {
    @android.annotation.SuppressLint("MissingPermission") // vérifiée à la première ligne
    fun here(c: Context): Location {
        if (!app.declic.sys.Access.LOCATION.granted(c)) throw IllegalStateException("Autorisez l'accès à la position")
        val lm = c.getSystemService(LocationManager::class.java); if (!lm.isLocationEnabled) throw IllegalStateException("La localisation est désactivée")
        val ps = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER).filter { lm.hasProvider(it) && lm.isProviderEnabled(it) }
        val last = lm.allProviders.mapNotNull { try { lm.getLastKnownLocation(it) } catch (_: Exception) { null } }.maxByOrNull { it.time }
        if (last != null && System.currentTimeMillis() - last.time < 120_000) return last
        val f = CompletableFuture<Location>(); val cancel = android.os.CancellationSignal()
        ps.forEach { p -> lm.getCurrentLocation(p, cancel, { it.run() }) { l -> if (l != null) f.complete(l) } }
        return try { f.get(30, TimeUnit.SECONDS) } catch (_: java.util.concurrent.TimeoutException) { last ?: throw IllegalStateException("Position introuvable pour le moment") } finally { cancel.cancel() }
    }

    fun map(l: Location, a: String?): Map<String, Any?> = linkedMapOf<String, Any?>("latitude" to l.latitude, "longitude" to l.longitude, "altitude" to l.altitude).also { if (a != null) it["adresse"] = a }

    fun address(c: Context, l: Location): String? {
        coder<List<Address>>(c) { g, f -> g.getFromLocation(l.latitude, l.longitude, 1) { f.complete(it) } }?.firstOrNull()?.getAddressLine(0)?.let { return it }
        return Values.text(Values.path(Http.call(c, "GET", "https://nominatim.openstreetmap.org/reverse?format=json&accept-language=fr&lat=${l.latitude}&lon=${l.longitude}", emptyMap(), null, null), "display_name"))
    }

    private fun <T> coder(c: Context, f: (Geocoder, CompletableFuture<T>) -> Unit): T? = if (android.os.Build.VERSION.SDK_INT < 33 || !Geocoder.isPresent()) null else try { CompletableFuture<T>().also { f(Geocoder(c, Values.LOCALE), it) }.get(5, TimeUnit.SECONDS) } catch (_: Exception) { null }

    /** Géocodeur du téléphone, sinon OpenStreetMap : sous GrapheneOS le premier est souvent absent. */
    fun find(c: Context, q: String): Map<String, Any?> {
        coder<List<Address>>(c) { g, f -> g.getFromLocationName(q, 1) { f.complete(it) } }?.firstOrNull()?.let { return linkedMapOf("latitude" to it.latitude, "longitude" to it.longitude, "adresse" to it.getAddressLine(0)) }
        val r = Values.list(Http.call(c, "GET", "https://nominatim.openstreetmap.org/search?format=json&limit=1&accept-language=fr&q=${Uri.encode(q)}", emptyMap(), null, null)).firstOrNull() ?: throw IllegalStateException("Adresse introuvable : « $q »")
        return linkedMapOf("latitude" to Values.number(Values.path(r, "lat")), "longitude" to Values.number(Values.path(r, "lon")), "adresse" to Values.path(r, "display_name"))
    }

    fun point(c: Context, v: Any?): Location {
        val m = if (v is Map<*, *> && v.containsKey("latitude")) v else Regex("(-?\\d+\\.\\d+)\\s*[,;]\\s*(-?\\d+\\.\\d+)").matchEntire(Values.text(v).trim())?.let { mapOf("latitude" to it.groupValues[1], "longitude" to it.groupValues[2]) } ?: find(c, Values.text(v).ifBlank { throw IllegalArgumentException("Le lieu est vide") })
        return Location("declic").apply { latitude = Values.number(m["latitude"])!!; longitude = Values.number(m["longitude"])!! }
    }

    private fun sky(code: Int) = when (code) { 0 -> "Ciel dégagé"; 1 -> "Plutôt dégagé"; 2 -> "Partiellement nuageux"; 3 -> "Couvert"; 45, 48 -> "Brouillard"; in 51..57 -> "Bruine"; in 61..67 -> "Pluie"; in 71..77 -> "Neige"; in 80..82 -> "Averses"; 85, 86 -> "Averses de neige"; in 95..99 -> "Orage"; else -> "Inconnu" }

    fun weather(c: Context, l: Location, days: Boolean): Any? {
        // Coordonnées arrondies à environ 1 km : inutile de transmettre la position exacte.
        val b = "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f&timezone=auto".format(java.util.Locale.ROOT, l.latitude, l.longitude)
        fun get(u: String) = Http.call(c, "GET", u, emptyMap(), null, null)
        fun code(v: Any?) = sky(Values.number(v)?.toInt() ?: -1)
        if (!days) { val r = Values.path(get("$b&current=temperature_2m,apparent_temperature,relative_humidity_2m,precipitation,weather_code,wind_speed_10m"), "current"); return linkedMapOf("temperature" to Values.path(r, "temperature_2m"), "ressentie" to Values.path(r, "apparent_temperature"), "ciel" to code(Values.path(r, "weather_code")), "humidite" to Values.path(r, "relative_humidity_2m"), "pluie" to Values.path(r, "precipitation"), "vent" to Values.path(r, "wind_speed_10m")) }
        val r = Values.path(get("$b&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,precipitation_sum"), "daily"); fun col(k: String) = Values.list(Values.path(r, k))
        return col("time").mapIndexed { i, d -> linkedMapOf("date" to d, "ciel" to code(col("weather_code").getOrNull(i)), "max" to col("temperature_2m_max").getOrNull(i), "min" to col("temperature_2m_min").getOrNull(i), "risque_pluie" to col("precipitation_probability_max").getOrNull(i), "pluie" to col("precipitation_sum").getOrNull(i)) }
    }
}

/** Lever et coucher du soleil (algorithme de l'almanach nautique, précis à une ou deux minutes près). */
object Sun {
    fun at(day: LocalDate, lat: Double, lon: Double, rise: Boolean, z: ZoneId): ZonedDateTime? {
        fun r(d: Double) = Math.toRadians(d)
        fun g(d: Double) = Math.toDegrees(d)
        fun n(x: Double, m: Double) = ((x % m) + m) % m
        val lh = lon / 15; val t = day.dayOfYear + ((if (rise) 6 else 18) - lh) / 24; val m = .9856 * t - 3.289
        val l = n(m + 1.916 * Math.sin(r(m)) + .020 * Math.sin(r(2 * m)) + 282.634, 360.0); var ra = n(g(Math.atan(.91764 * Math.tan(r(l)))), 360.0)
        ra = (ra + Math.floor(l / 90) * 90 - Math.floor(ra / 90) * 90) / 15; val sd = .39782 * Math.sin(r(l)); val cd = Math.cos(Math.asin(sd))
        val ch = (Math.cos(r(90.833)) - sd * Math.sin(r(lat))) / (cd * Math.cos(r(lat))); if (ch > 1 || ch < -1) return null
        val h = (if (rise) 360 - g(Math.acos(ch)) else g(Math.acos(ch))) / 15; val ut = h + ra - .06571 * t - 6.622 - lh
        val off = z.rules.getOffset(day.atTime(12, 0)).totalSeconds / 3600.0; val local = n(ut + off, 24.0)
        return day.atStartOfDay(z).toLocalDateTime().plusSeconds(Math.round(local * 3600)).atZone(z)
    }
}
