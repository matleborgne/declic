package app.declic.actions

import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import app.declic.actions.Registry.bool
import app.declic.actions.Registry.def
import app.declic.actions.Registry.num
import app.declic.actions.Registry.opt
import app.declic.actions.Registry.par
import app.declic.actions.Registry.txt
import app.declic.core.FileVal
import app.declic.core.Values
import app.declic.sys.Access
import app.declic.sys.Prompts
import app.declic.sys.Store
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId

internal fun content() {
    val ov = listOf(Access.OVERLAY)
    // Communication
    def("sms", "Envoyer un SMS", Cat.COMM, "sms", "Envoyer {text} à {to}", txt("text", "Message"), txt("to", "Numéro"), opt("how", "Envoi", "direct" to "sans confirmation", "app" to "ouvrir l'app de messages"), needs = listOf(Access.SMS_SEND), kw = "message texto") {
        val to = Values.list(v("to")).map { Values.text(it).trim() }.filter { it.isNotEmpty() }; if (to.isEmpty()) throw IllegalArgumentException("Le numéro est vide")
        if (o("how") == "app") Sys.start(c, Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${to.joinToString(",")}")).putExtra("sms_body", s("text")))
        else { val m = c.getSystemService(android.telephony.SmsManager::class.java); val t = need("text", "Le message"); to.forEach { m.sendMultipartTextMessage(it, null, m.divideMessage(t), null, null) } }; null
    }
    def("call", "Appeler", Cat.COMM, "call", "Appeler {to}", txt("to", "Numéro"), needs = listOf(Access.CALL, Access.OVERLAY), kw = "téléphone") { Sys.start(c, Intent(Intent.ACTION_CALL, Uri.fromParts("tel", need("to", "Le numéro"), null))); null }
    def("email", "Préparer un e-mail", Cat.COMM, "mail", "Écrire à {to}, objet {subject}, {body}", txt("to", "Destinataire"), txt("subject", "Objet"), txt("body", "Message"), needs = ov, kw = "mail courriel") {
        Sys.start(c, Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).putExtra(Intent.EXTRA_EMAIL, Values.list(v("to")).map { Values.text(it) }.toTypedArray()).putExtra(Intent.EXTRA_SUBJECT, s("subject")).putExtra(Intent.EXTRA_TEXT, s("body"))); null
    }
    def("contact", "Rechercher des contacts", Cat.COMM, "contacts", "Rechercher {q} dans les contacts", txt("q", "Nom"), needs = listOf(Access.CONTACTS), kw = "numéro téléphone") {
        val out = ArrayList<Any?>(); val k = ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI
        c.contentResolver.query(Uri.withAppendedPath(k, Uri.encode(need("q", "Le nom"))), arrayOf("display_name", "data1"), null, null, null)?.use { while (it.moveToNext()) out.add(linkedMapOf("nom" to it.getString(0), "numero" to it.getString(1))) }; out
    }
    def("share", "Partager", Cat.COMM, "share", "Partager {x}", txt("x", "Contenu"), needs = ov) {
        val x = v("x"); val i = if (x is FileVal) Intent(Intent.ACTION_SEND).setType(x.mime).putExtra(Intent.EXTRA_STREAM, Files.shareable(c, x)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) else Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Values.text(x))
        Sys.start(c, Intent.createChooser(i, null)); null
    }
    def("calget", "Obtenir les événements", Cat.PLACE, "calendar_month", "Obtenir les événements {span}", opt("span", "Période", "today" to "d'aujourd'hui", "tomorrow" to "de demain", "next" to "des prochains jours"), num("days", "Nombre de jours", "7", showIf = "span" to setOf("next")), txt("q", "Titre contient"), num("limit", "Limite", "20"), needs = listOf(Access.CALENDAR), kw = "agenda calendrier rendez-vous") {
        val now = System.currentTimeMillis(); val z = java.time.ZoneId.systemDefault(); val d1 = java.time.LocalDate.now(z).plusDays(1).atStartOfDay(z); val sp = s("span"); val from = if (sp == "tomorrow") d1.toInstant().toEpochMilli() else now; val to = when (sp) { "next" -> now + (nOr("days", 7.0) * 86400000).toLong(); "tomorrow" -> d1.plusDays(1).toInstant().toEpochMilli() - 1; else -> d1.toInstant().toEpochMilli() - 1 }; val u = CalendarContract.Instances.CONTENT_URI.buildUpon(); ContentUris.appendId(u, from); ContentUris.appendId(u, to); val out = ArrayList<Any?>()
        c.contentResolver.query(u.build(), arrayOf("title", "begin", "end", "eventLocation", "allDay"), null, null, "begin ASC")?.use {
            while (it.moveToNext() && out.size < nOr("limit", 20.0)) { val t = it.getString(0) ?: ""; if (t.contains(s("q"), true)) out.add(linkedMapOf("titre" to t, "debut" to day(it.getLong(1)), "fin" to day(it.getLong(2)), "lieu" to (it.getString(3) ?: ""), "journee" to (it.getInt(4) == 1))) }
        }; out
    }
    def("caladd", "Ajouter un événement", Cat.PLACE, "calendar_month", "Ajouter {title} du {start} au {end}", txt("title", "Titre"), txt("start", "Début"), txt("end", "Fin"), txt("loc", "Lieu"), txt("desc", "Notes"), needs = listOf(Access.CALENDAR), kw = "agenda calendrier rendez-vous") {
        val a = Values.date(v("start")) ?: throw IllegalArgumentException("Date de début non reconnue"); val z = Values.date(v("end")) ?: a.plusHours(1)
        val cal = c.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, arrayOf("_id"), "calendar_access_level>=500 AND visible=1", null, "isPrimary DESC")?.use { if (it.moveToFirst()) it.getLong(0) else null } ?: throw IllegalStateException("Aucun agenda modifiable sur ce téléphone")
        c.contentResolver.insert(CalendarContract.Events.CONTENT_URI, ContentValues().apply { put("calendar_id", cal); put("title", need("title", "Le titre")); put("dtstart", a.toInstant().toEpochMilli()); put("dtend", z.toInstant().toEpochMilli()); put("eventTimezone", ZoneId.systemDefault().id); put("eventLocation", s("loc")); put("description", s("desc")) }); null
    }

    // Web
    def("url", "Ouvrir une URL", Cat.NET, "language", "Ouvrir {url}", txt("url", "URL", hint = "https://…"), needs = ov, kw = "lien site navigateur") { val u = need("url", "L'URL").trim(); Sys.start(c, Intent(Intent.ACTION_VIEW, Uri.parse(if (u.contains(':')) u else "https://$u"))); null }
    def("search", "Rechercher sur le Web", Cat.NET, "search", "Rechercher {q} avec {eng}", txt("q", "Recherche"), opt("eng", "Moteur", "https://duckduckgo.com/?q=" to "DuckDuckGo", "https://www.qwant.com/?q=" to "Qwant", "https://www.google.com/search?q=" to "Google", "https://fr.wikipedia.org/w/index.php?search=" to "Wikipédia", "https://www.youtube.com/results?search_query=" to "YouTube"), needs = ov) { Sys.start(c, Intent(Intent.ACTION_VIEW, Uri.parse(o("eng") + Uri.encode(s("q"))))); null }
    def("http", "Obtenir le contenu de l'URL", Cat.NET, "http", "{method} {url}", opt("method", "Méthode", "GET" to "GET", "POST" to "POST", "PUT" to "PUT", "PATCH" to "PATCH", "DELETE" to "DELETE"), txt("url", "URL"), par("headers", "En-têtes", PT.DICT),
        opt("body", "Corps", "none" to "aucun", "json" to "JSON", "form" to "formulaire", "text" to "texte ou fichier", showIf = "method" to setOf("POST", "PUT", "PATCH", "DELETE")), par("fields", "Champs", PT.DICT, "body" to setOf("json", "form")), txt("raw", "Contenu", showIf = "body" to setOf("text")), kw = "api requête webhook télécharger home assistant domotique") {
        val m = o("method"); val h = dict("headers").mapValues { Values.text(it.value) }
        val (data, type) = if (m == "GET") null to null else when (o("body")) {
            "json" -> Values.toJson(dict("fields")).toString().toByteArray() to "application/json; charset=utf-8"
            "form" -> dict("fields").entries.joinToString("&") { Uri.encode(it.key) + "=" + Uri.encode(Values.text(it.value)) }.toByteArray() to "application/x-www-form-urlencoded"
            "text" -> v("raw").let { if (it is FileVal) Files.bytes(c, it) to it.mime else Values.text(it).let { t -> t.toByteArray() to if (Values.parseJson(t) != null) "application/json; charset=utf-8" else "text/plain; charset=utf-8" } }
            else -> null to null
        }
        Http.call(c, m, need("url", "L'URL"), h, data, type)
    }
    def("webpage", "Obtenir le texte d'une page Web", Cat.NET, "description", "Obtenir {what} de {url}", opt("what", "Quoi", "text" to "le texte", "title" to "le titre", "links" to "les liens", "html" to "le code HTML"), txt("url", "URL"), kw = "article html") {
        val h = Values.text(Http.call(c, "GET", need("url", "L'URL"), emptyMap(), null, null, raw = true))
        when (o("what")) { "html" -> h; "title" -> Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(h)?.groupValues?.get(1)?.let { Http.plain(it) }; "links" -> Regex("href\\s*=\\s*[\"']([^\"'#]+)", RegexOption.IGNORE_CASE).findAll(h).map { java.net.URL(java.net.URL(Http.fix(s("url"))), it.groupValues[1].replace("&amp;", "&")).toString() }.distinct().toList(); else -> Http.plain(h) }
    }
    def("rss", "Obtenir un flux RSS", Cat.NET, "rss_feed", "Obtenir {n} articles de {url}", num("n", "Nombre", "10"), txt("url", "URL du flux"), kw = "actualités podcast") { Http.rss(Values.text(Http.call(c, "GET", need("url", "L'URL"), emptyMap(), null, null, raw = true)), n("n").toInt()) }
    def("urlpart", "Obtenir une partie de l'URL", Cat.NET, "link", "Obtenir {what} de {url}", opt("what", "Quoi", "host" to "le domaine", "path" to "le chemin", "query" to "les paramètres", "scheme" to "le protocole", "final" to "l'adresse finale après redirection"), txt("url", "URL"), kw = "développer expand") {
        val u = Uri.parse(Http.fix(need("url", "L'URL"))); when (o("what")) { "path" -> u.path; "scheme" -> u.scheme; "final" -> Http.expand(u.toString()); "query" -> u.queryParameterNames.associateWith { u.getQueryParameter(it) }; else -> u.host }
    }
    def("ai", "Utiliser un modèle d'IA", Cat.NET, "auto_awesome", "Demander à l'IA {prompt}", txt("prompt", "Demande"), txt("system", "Consigne"), opt("fmt", "Réponse", "text" to "texte", "json" to "dictionnaire"), txt("model", "Modèle (sinon celui des réglages)"), kw = "chatgpt llm résumer réécrire traduire corriger") {
        val p = Store.prefs(c); val base = p.getString("ai_url", "")!!.trimEnd('/'); if (base.isEmpty()) throw IllegalStateException("Configurez d'abord un service d'IA dans les réglages de Déclic")
        val msgs = JSONArray(); var sys = s("system"); if (o("fmt") == "json") sys += "\nRéponds uniquement avec un objet JSON valide."
        if (sys.isNotBlank()) msgs.put(JSONObject().put("role", "system").put("content", sys.trim())); msgs.put(JSONObject().put("role", "user").put("content", need("prompt", "La demande")))
        val key = p.getString("ai_key", "")!!; val body = JSONObject().put("model", s("model").ifBlank { p.getString("ai_model", "")!! }).put("messages", msgs).toString().toByteArray()
        val r = Http.call(c, "POST", "$base/chat/completions", if (key.isEmpty()) emptyMap() else mapOf("Authorization" to "Bearer $key"), body, "application/json", timeout = 120_000)
        val t = Values.text(Values.path(r, "choices.1.message.content")); if (o("fmt") == "json") Values.parseJson(t.substringAfter("```json").substringBefore("```").trim()) ?: throw IllegalStateException("Le modèle n'a pas renvoyé de JSON") else t
    }

    // Lieux
    val loc = listOf(Access.LOCATION)
    def("where", "Obtenir la position actuelle", Cat.PLACE, "my_location", "Obtenir la position actuelle", bool("address", "Avec l'adresse"), needs = loc, kw = "gps lieu") { Geo.map(Geo.here(c), if (b("address")) Geo.address(c, Geo.here(c)) else null) }
    def("geocode", "Trouver une adresse", Cat.PLACE, "map", "Trouver {q}", txt("q", "Adresse"), kw = "coordonnées géocoder") { Geo.find(c, need("q", "L'adresse")) }
    def("distance", "Obtenir la distance", Cat.PLACE, "map", "Distance jusqu'à {to} en km", txt("to", "Destination"), needs = loc) { Math.round(Geo.here(c).distanceTo(Geo.point(c, v("to"))) / 10.0) / 100.0 }
    def("route", "Afficher l'itinéraire", Cat.PLACE, "navigation", "Itinéraire vers {to}", txt("to", "Destination"), opt("how", "Afficher", "nav" to "avec le guidage", "map" to "sur la carte"), needs = ov, kw = "plans gps navigation maison") {
        val x = v("to"); val q = if (x is Map<*, *>) "${x["latitude"]},${x["longitude"]}" else need("to", "La destination"); val nav = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${Uri.encode(q)}"))
        if (o("how") == "nav" && nav.resolveActivity(c.packageManager) != null) Sys.start(c, nav) else Sys.start(c, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(q)}"))); null
    }
    def("weather", "Obtenir la météo", Cat.PLACE, "partly_cloudy_day", "Obtenir {what} à {at}", opt("what", "Quoi", "now" to "la météo actuelle", "days" to "les prévisions sur 7 jours"), txt("at", "Lieu (vide = ici)"), needs = loc, kw = "température pluie prévisions") { Geo.weather(c, if (s("at").isBlank()) Geo.here(c) else Geo.point(c, v("at")), o("what") == "days") }
    def("sun", "Obtenir le lever ou coucher du soleil", Cat.PLACE, "wb_sunny", "Obtenir {what}", opt("what", "Quoi", "rise" to "le lever du soleil", "set" to "le coucher du soleil"), needs = loc) { Geo.here(c).let { Sun.at(java.time.LocalDate.now(), it.latitude, it.longitude, o("what") == "rise", ZoneId.systemDefault()) } }

    // Fichiers
    def("clipget", "Obtenir le presse-papiers", Cat.FILES, "content_paste", "Obtenir le presse-papiers", kw = "coller") { Sys.clip(c) }
    def("clipset", "Copier dans le presse-papiers", Cat.FILES, "content_copy", "Copier {x}", txt("x", "Contenu")) { Sys.setClip(c, v("x")); null }
    def("pick", "Sélectionner un fichier", Cat.FILES, "folder", "Sélectionner {what}", opt("what", "Quoi", "image/*" to "une photo", "*/*" to "un fichier", "text/*" to "un fichier texte", "application/pdf" to "un PDF", "audio/*" to "un son", "video/*" to "une vidéo"), bool("multi", "Plusieurs"), needs = ov, kw = "photo choisir") {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(o("what")).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, b("multi")); val r = Prompts.activity(c, i)
        val l = (r.clipData?.let { d -> (0 until d.itemCount).map { d.getItemAt(it).uri } } ?: listOfNotNull(r.data)).map { Files.fromUri(c, it) }; if (b("multi")) l else l.firstOrNull()
    }
    def("save", "Enregistrer un fichier", Cat.FILES, "file_download", "Enregistrer {x} sous {name}", txt("x", "Contenu"), txt("name", "Nom", hint = "notes.txt"), opt("where", "Où", "dl" to "Téléchargements/Déclic", "ask" to "demander à chaque fois"), kw = "écrire exporter") {
        val x = v("x"); val name = s("name").ifBlank { (x as? FileVal)?.name ?: "texte.txt" }; val mime = (x as? FileVal)?.mime ?: Files.mime(name)
        if (o("where") == "ask") { val u = Prompts.activity(c, Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE, name)).data!!; c.contentResolver.openOutputStream(u, "wt")!!.use { it.write(Files.bytes(c, x)) }; Files.fromUri(c, u) }
        else Files.download(c, name, mime, Files.bytes(c, x))
    }
    def("append", "Ajouter à un fichier texte", Cat.FILES, "description", "Ajouter {text} à {name}", txt("text", "Texte"), txt("name", "Fichier", "journal.txt"), kw = "note journal") { Files.append(c, need("name", "Le nom du fichier"), s("text")) }
    def("read", "Lire un fichier", Cat.FILES, "description", "Lire {x}", txt("x", "Fichier ou nom dans Téléchargements/Déclic"), kw = "texte ouvrir") { val x = v("x"); String(Files.bytes(c, if (x is FileVal) x else Files.named(c, Values.text(x)) ?: throw IllegalStateException("Fichier « ${Values.text(x)} » introuvable"))) }
    def("zip", "Créer une archive", Cat.FILES, "folder", "Archiver {x} dans {name}", txt("x", "Fichiers"), txt("name", "Nom", "archive.zip")) { Files.zip(c, Values.list(v("x")).map { Files.of(it) }, s("name")) }
    def("unzip", "Extraire une archive", Cat.FILES, "folder", "Extraire {x}", txt("x", "Archive")) { Files.unzip(c, Files.of(v("x"))) }
    def("fileinfo", "Obtenir les détails du fichier", Cat.FILES, "info", "Obtenir {what} de {x}", opt("what", "Quoi", "name" to "le nom", "size" to "la taille en octets", "mime" to "le type", "dim" to "les dimensions de l'image"), txt("x", "Fichier")) { val f = Files.of(v("x")); when (o("what")) { "size" -> Files.bytes(c, f).size.toDouble(); "mime" -> f.mime; "dim" -> Images.load(c, f).let { linkedMapOf("largeur" to it.width.toDouble(), "hauteur" to it.height.toDouble()) }; else -> f.name } }
    def("photo", "Prendre une photo", Cat.FILES, "photo_camera", "Prendre une photo", needs = ov, kw = "appareil caméra") { val f = Files.temp(c, "photo.jpg"); Prompts.activity(c, Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, Files.shareable(c, f)).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)); f }
    def("photos", "Obtenir les dernières photos", Cat.FILES, "image", "Obtenir {n} {what}", num("n", "Nombre", "1"), opt("what", "Quoi", "all" to "dernières images", "cam" to "dernières photos de l'appareil", "shot" to "dernières captures d'écran"), needs = listOf(Access.IMAGES), kw = "galerie capture") { Files.recent(c, n("n").toInt(), o("what")) }
    def("image", "Modifier une image", Cat.FILES, "image", "{op} {img}", opt("op", "Opération", "resize" to "Redimensionner", "crop" to "Recadrer au centre", "rotate" to "Pivoter", "flip" to "Retourner", "jpeg" to "Convertir en JPEG", "png" to "Convertir en PNG", "webp" to "Convertir en WebP"), txt("img", "Image"), num("w", "Largeur", "1080", "op" to setOf("resize", "crop")), num("h", "Hauteur (vide = proportionnelle)", "", "op" to setOf("resize", "crop")), num("deg", "Degrés", "90", "op" to setOf("rotate")), opt("axis", "Sens", "h" to "horizontalement", "v" to "verticalement", showIf = "op" to setOf("flip")), num("q", "Qualité (%)", "90", "op" to setOf("jpeg", "webp")), kw = "photo redimensionner pivoter") {
        val r = Values.list(v("img")).map { Images.edit(c, it, o("op"), nOr("w", 1080.0).toInt(), if (s("h").isBlank()) 0 else n("h").toInt(), nOr("deg", 90.0).toFloat(), o("axis") != "v", nOr("q", 90.0).toInt()) }; if (r.isEmpty()) throw IllegalArgumentException("L'image est vide"); if (r.size == 1) r[0] else r
    }
    def("collage", "Combiner des images", Cat.FILES, "image", "Combiner {imgs} {dir}", txt("imgs", "Images"), opt("dir", "Sens", "h" to "côte à côte", "v" to "l'une sous l'autre"), num("gap", "Espacement", "0")) { Images.combine(c, Values.list(v("imgs")), o("dir") == "v", nOr("gap", 0.0).toInt()) }
    def("qr", "Créer un code QR", Cat.FILES, "qr_code", "Créer un code QR pour {text}", txt("text", "Texte")) { Images.qr(c, need("text", "Le texte")) }
    def("qrread", "Lire un code QR", Cat.FILES, "qr_code", "Lire le code QR de {img}", txt("img", "Image (vide = prendre une photo)"), needs = ov, kw = "scanner barcode") {
        val x = v("img") ?: Registry["photo"]!!.run!!.invoke(this); Images.readCode(c, x)
    }
    def("pdf", "Créer un PDF", Cat.FILES, "picture_as_pdf", "Créer le PDF {name} avec {x}", txt("x", "Texte ou images"), txt("name", "Nom", "document.pdf")) { Images.pdf(c, Values.list(v("x")), s("name").ifBlank { "document.pdf" }) }
}

private fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
