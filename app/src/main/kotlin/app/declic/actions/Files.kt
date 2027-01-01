package app.declic.actions

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.webkit.MimeTypeMap
import app.declic.core.FileVal
import app.declic.core.Values
import app.declic.core.newId
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object Files {
    private const val DIR = "Download/Déclic/"
    private const val MAX = 200L * 1024 * 1024

    fun safe(n: String) = n.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_").trim('.', ' ').take(120).ifEmpty { "fichier" }
    fun mime(n: String) = MimeTypeMap.getSingleton().getMimeTypeFromExtension(n.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"

    fun temp(c: Context, name: String): FileVal {
        val d = File(c.cacheDir, "fichiers/${newId()}").apply { mkdirs() }; val f = File(d, safe(name)); return FileVal(Uri.fromFile(f).toString(), f.name, mime(f.name))
    }
    fun write(c: Context, name: String, b: ByteArray): FileVal = temp(c, name).also { File(Uri.parse(it.uri).path!!).writeBytes(b) }
    fun clean(c: Context) { File(c.cacheDir, "fichiers").listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86400000 }?.forEach { it.deleteRecursively() } }

    fun fromUri(c: Context, u: Uri): FileVal {
        var n: String? = null
        try { c.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) n = it.getString(0) } } catch (_: Exception) {}
        return FileVal(u.toString(), n ?: u.lastPathSegment ?: "fichier", c.contentResolver.getType(u) ?: mime(n ?: ""))
    }

    fun of(v: Any?): FileVal = when (v) { is FileVal -> v; is List<*> -> of(v.firstOrNull()); else -> throw IllegalArgumentException("Un fichier est attendu ici") }

    fun bytes(c: Context, v: Any?): ByteArray = when (v) {
        is FileVal -> (c.contentResolver.openInputStream(Uri.parse(v.uri)) ?: throw IllegalStateException("Fichier illisible")).use { s -> s.readMax(MAX.toInt()) }
        else -> Values.text(v).toByteArray()
    }

    fun shareable(c: Context, f: FileVal): Uri = Uri.parse(f.uri).let { u -> if (u.scheme == "file") Uri.Builder().scheme("content").authority("${c.packageName}.fichiers").path(File(u.path!!).relativeTo(File(c.cacheDir, "fichiers")).path).build() else u }

    fun download(c: Context, name: String, mime: String, b: ByteArray): FileVal {
        val n = safe(name); val r = c.contentResolver
        val u = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, n); put(MediaStore.MediaColumns.MIME_TYPE, mime); put(MediaStore.MediaColumns.RELATIVE_PATH, DIR) }) ?: throw IllegalStateException("Impossible de créer le fichier")
        r.openOutputStream(u)!!.use { it.write(b) }; return FileVal(u.toString(), n, mime)
    }

    fun named(c: Context, name: String): FileVal? = c.contentResolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, arrayOf("_id", "mime_type"), "_display_name=? AND relative_path=?", arrayOf(safe(name), DIR), "_id DESC")?.use {
        if (it.moveToFirst()) FileVal(ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, it.getLong(0)).toString(), safe(name), it.getString(1) ?: mime(name)) else null
    }

    fun append(c: Context, name: String, t: String): FileVal {
        val n = if (name.contains('.')) name else "$name.txt"
        named(c, n)?.let { f -> c.contentResolver.openOutputStream(Uri.parse(f.uri), "wa")!!.use { it.write("\n$t".toByteArray()) }; return f }
        return download(c, n, "text/plain", t.toByteArray())
    }

    fun recent(c: Context, n: Int, what: String): List<FileVal> {
        val out = ArrayList<FileVal>(); val base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val sel = when (what) { "cam" -> "relative_path LIKE 'DCIM/%' AND relative_path NOT LIKE '%Screenshots%'"; "shot" -> "relative_path LIKE '%Screenshots%'"; else -> null }
        c.contentResolver.query(base, arrayOf("_id", "_display_name", "mime_type"), sel, null, "date_added DESC")?.use { while (it.moveToNext() && out.size < n) out.add(FileVal(ContentUris.withAppendedId(base, it.getLong(0)).toString(), it.getString(1) ?: "image", it.getString(2) ?: "image/jpeg")) }
        return out
    }

    fun zip(c: Context, l: List<FileVal>, name: String): FileVal {
        if (l.isEmpty()) throw IllegalArgumentException("Aucun fichier à archiver")
        val f = temp(c, name.ifBlank { "archive.zip" }); val used = HashSet<String>()
        ZipOutputStream(File(Uri.parse(f.uri).path!!).outputStream()).use { z -> l.forEach { x -> var n = safe(x.name); var k = 2; while (!used.add(n)) n = "${k++}-${safe(x.name)}"; z.putNextEntry(ZipEntry(n)); z.write(bytes(c, x)); z.closeEntry() } }
        return f
    }

    fun unzip(c: Context, a: FileVal): List<FileVal> {
        val out = ArrayList<FileVal>(); var total = 0L
        ZipInputStream(c.contentResolver.openInputStream(Uri.parse(a.uri))!!).use { z ->
            while (true) {
                val e = z.nextEntry ?: break; if (e.isDirectory) continue
                // Seul le dernier élément du nom est gardé : une archive ne peut pas écrire hors du dossier temporaire.
                val f = temp(c, e.name.substringAfterLast('/')); val buf = ByteArray(65536)
                File(Uri.parse(f.uri).path!!).outputStream().use { o -> while (true) { val n = z.read(buf); if (n < 0) break; total += n; if (total > MAX) throw IllegalStateException("Archive trop volumineuse"); o.write(buf, 0, n) } }
                out.add(f); if (out.size > 2000) throw IllegalStateException("Archive trop volumineuse")
            }
        }
        return out
    }
}

object Images {
    fun load(c: Context, v: Any?): Bitmap {
        val f = Files.of(v)
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, Uri.parse(f.uri))) { d, i, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; val m = maxOf(i.size.width, i.size.height); if (m > 6000) d.setTargetSampleSize((m + 5999) / 6000)
        }
    }

    private fun out(c: Context, b: Bitmap, name: String, fmt: Bitmap.CompressFormat = Bitmap.CompressFormat.PNG, q: Int = 95): FileVal = java.io.ByteArrayOutputStream().let { b.compress(fmt, q, it); Files.write(c, name, it.toByteArray()) }

    fun edit(c: Context, v: Any?, op: String, w: Int, h: Int, deg: Float, horiz: Boolean, q: Int): FileVal {
        val src = Files.of(v); val b = load(c, src); val base = src.name.substringBeforeLast('.')
        val jpg = src.mime == "image/jpeg"; fun same(x: Bitmap) = if (jpg) out(c, x, "$base.jpg", Bitmap.CompressFormat.JPEG) else out(c, x, "$base.png")
        if (op in setOf("resize", "crop") && (w < 1 || w > 12000 || h > 12000)) throw IllegalArgumentException("Dimensions non valides")
        return when (op) {
            "crop" -> { val hh = if (h == 0) w else h; val cw = minOf(w, b.width); val ch = minOf(hh, b.height); same(Bitmap.createBitmap(b, (b.width - cw) / 2, (b.height - ch) / 2, cw, ch)) }
            "rotate" -> same(Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg) }, true))
            "flip" -> same(Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { if (horiz) postScale(-1f, 1f) else postScale(1f, -1f) }, true))
            "jpeg" -> { val x = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888); Canvas(x).apply { drawColor(Color.WHITE); drawBitmap(b, 0f, 0f, null) }; out(c, x, "$base.jpg", Bitmap.CompressFormat.JPEG, q.coerceIn(1, 100)) }
            "png" -> out(c, b, "$base.png"); "webp" -> out(c, b, "$base.webp", Bitmap.CompressFormat.WEBP_LOSSY, q.coerceIn(1, 100))
            else -> same(Bitmap.createScaledBitmap(b, w, if (h == 0) maxOf(1, Math.round(b.height.toFloat() * w / b.width)) else h, true))
        }
    }

    fun combine(c: Context, l: List<Any?>, vertical: Boolean, gap: Int): FileVal {
        val bs = l.map { load(c, it) }; if (bs.isEmpty()) throw IllegalArgumentException("Aucune image")
        val side = bs.minOf { if (vertical) it.width else it.height }
        val s = bs.map { if (vertical) Bitmap.createScaledBitmap(it, side, maxOf(1, it.height * side / it.width), true) else Bitmap.createScaledBitmap(it, maxOf(1, it.width * side / it.height), side, true) }
        val len = s.sumOf { if (vertical) it.height else it.width } + gap * (s.size - 1); if (len > 20000) throw IllegalArgumentException("L'image obtenue serait trop grande")
        val r = if (vertical) Bitmap.createBitmap(side, len, Bitmap.Config.ARGB_8888) else Bitmap.createBitmap(len, side, Bitmap.Config.ARGB_8888); val cv = Canvas(r); var p = 0f
        s.forEach { if (vertical) cv.drawBitmap(it, 0f, p, null) else cv.drawBitmap(it, p, 0f, null); p += (if (vertical) it.height else it.width) + gap }
        return out(c, r, "image-combinee.png")
    }

    fun qrBitmap(t: String, size: Int = 800): Bitmap {
        val m = QRCodeWriter().encode(t, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8", EncodeHintType.MARGIN to 2))
        return Bitmap.createBitmap(IntArray(m.width * m.height) { if (m.get(it % m.width, it / m.width)) Color.BLACK else Color.WHITE }, m.width, m.height, Bitmap.Config.ARGB_8888)
    }
    fun qr(c: Context, t: String): FileVal = out(c, qrBitmap(t), "code-qr.png")

    fun readCode(c: Context, v: Any?): String {
        var b = load(c, v); val m = maxOf(b.width, b.height); if (m > 1600) b = Bitmap.createScaledBitmap(b, b.width * 1600 / m, b.height * 1600 / m, true)
        val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        return try { MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(b.width, b.height, px))), mapOf(com.google.zxing.DecodeHintType.TRY_HARDER to true)).text } catch (_: com.google.zxing.NotFoundException) { throw IllegalStateException("Aucun code trouvé dans l'image") }
    }

    fun pdf(c: Context, l: List<Any?>, name: String): FileVal {
        val doc = PdfDocument(); val w = 595; val h = 842; val m = 48; var k = 1
        val text = StringBuilder()
        fun flush() {
            if (text.isBlank()) { text.clear(); return }
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11.5f; color = Color.BLACK }; val lay = StaticLayout.Builder.obtain(text, 0, text.length, tp, w - 2 * m).setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(3f, 1f).build(); var line = 0
            while (line < lay.lineCount) {
                val top = lay.getLineTop(line); var end = line; while (end < lay.lineCount && lay.getLineBottom(end) - top <= h - 2 * m) end++; if (end == line) end++
                val p = doc.startPage(PdfDocument.PageInfo.Builder(w, h, k++).create()); p.canvas.save(); p.canvas.translate(m.toFloat(), (m - top).toFloat()); p.canvas.clipRect(0, top, w, lay.getLineBottom(end - 1)); lay.draw(p.canvas); p.canvas.restore(); doc.finishPage(p); line = end
            }
            text.clear()
        }
        for (x in l) if (x is FileVal && x.mime.startsWith("image/")) {
            flush(); val b = load(c, x); val s = minOf((w - 2f * m) / b.width, (h - 2f * m) / b.height); val p = doc.startPage(PdfDocument.PageInfo.Builder(w, h, k++).create())
            val bw = b.width * s; val bh = b.height * s; p.canvas.drawBitmap(b, null, android.graphics.RectF((w - bw) / 2, (h - bh) / 2, (w + bw) / 2, (h + bh) / 2), Paint(Paint.FILTER_BITMAP_FLAG)); doc.finishPage(p)
        } else { if (text.isNotEmpty()) text.append('\n'); text.append(if (x is FileVal) String(Files.bytes(c, x)) else Values.text(x)) }
        flush(); if (k == 1) throw IllegalArgumentException("Le PDF serait vide")
        return java.io.ByteArrayOutputStream().let { doc.writeTo(it); doc.close(); Files.write(c, if (name.endsWith(".pdf", true)) name else "$name.pdf", it.toByteArray()) }
    }
}

/** Donne aux autres apps un accès ponctuel aux fichiers produits par un raccourci. */
class FileShare : ContentProvider() {
    private fun file(u: Uri): File {
        val root = File(context!!.cacheDir, "fichiers").canonicalFile; val f = File(root, u.path!!.trimStart('/')).canonicalFile
        if (!f.path.startsWith(root.path + File.separator)) throw SecurityException("Chemin refusé"); return f
    }
    override fun onCreate() = true
    override fun getType(u: Uri) = Files.mime(u.lastPathSegment ?: "")
    override fun openFile(u: Uri, mode: String): ParcelFileDescriptor = ParcelFileDescriptor.open(file(u), ParcelFileDescriptor.parseMode(mode))
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor { val f = file(u); val cols = p ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE); return MatrixCursor(cols).apply { addRow(cols.map { when (it) { OpenableColumns.DISPLAY_NAME -> f.name; OpenableColumns.SIZE -> f.length(); else -> null } }) } }
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0
}

/** InputStream.readNBytes n'existe qu'à partir d'Android 13. */
fun java.io.InputStream.readMax(max: Int): ByteArray {
    val o = java.io.ByteArrayOutputStream(); val b = ByteArray(65536)
    while (true) { val n = read(b); if (n < 0) return o.toByteArray(); if (o.size() + n > max) throw IllegalStateException("Fichier trop volumineux"); o.write(b, 0, n) }
}
