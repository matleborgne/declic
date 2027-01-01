package app.declic.ui

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.text.style.ReplacementSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import app.declic.R
import app.declic.sys.Prompts

/** Petite boîte à outils d'interface : pas de bibliothèque externe, donc une app légère et sans dépendance Google. */
val PALETTE = longArrayOf(0xFF3D63E8, 0xFF7B55E0, 0xFFB548C6, 0xFFD94873, 0xFFD9503A, 0xFFC96A16, 0xFFA87B00, 0xFF3E8E41, 0xFF118577, 0xFF1C7FA6, 0xFF5B6472, 0xFF8A5A44)
fun tileColor(i: Int) = PALETTE[Math.floorMod(i, PALETTE.size)].toInt()
val ICONS = listOf("bolt", "groups", "work", "home", "directions_car", "school", "fitness_center", "bedtime", "wb_sunny", "coffee", "restaurant", "shopping_cart", "flight", "map", "my_location", "volume_off", "volume_up", "do_not_disturb_on", "wifi", "wifi_tethering", "bluetooth", "sim_card", "cell_tower", "nfc", "battery_full", "flashlight_on", "dark_mode", "lock", "key", "call", "sms", "mail", "chat_bubble", "contacts", "calendar_month", "alarm", "timer", "music_note", "headphones", "photo_camera", "image", "qr_code", "description", "folder", "content_paste", "language", "search", "auto_awesome", "psychology", "calculate", "euro", "favorite", "star", "pets", "flag", "rocket_launch", "lightbulb", "public", "partly_cloudy_day", "terminal")

fun Context.dp(x: Number) = Math.round(x.toFloat() * resources.displayMetrics.density)
fun Context.iconRes(n: String): Int = Icons.id(n)
fun Context.icon(n: String, color: Int): Drawable = getDrawable(iconRes(n))!!.mutate().apply { setTint(color) }

fun round(color: Int, r: Int, stroke: Int = 0, sw: Int = 1): GradientDrawable = GradientDrawable().apply { setColor(color); cornerRadius = r.toFloat(); if (stroke != 0) setStroke(sw, stroke) }
fun Context.ripple(bg: Drawable?, r: Int): Drawable = RippleDrawable(ColorStateList.valueOf(getColor(R.color.ripple)), bg, round(Color.WHITE, r))

fun lp(w: Int, h: Int, weight: Float = 0f, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0) = LinearLayout.LayoutParams(w, h, weight).apply { setMargins(l, t, r, b) }
const val M = ViewGroup.LayoutParams.MATCH_PARENT
const val W = ViewGroup.LayoutParams.WRAP_CONTENT

fun Context.col(f: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; f() }
fun Context.row(f: LinearLayout.() -> Unit = {}) = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; f() }

fun Context.label(t: CharSequence, size: Float = 16f, color: Int = R.color.text, bold: Boolean = false, lines: Int = 0) = TextView(this).apply {
    text = t; textSize = size; setTextColor(context.getColor(color)); typeface = if (bold) Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.DEFAULT; if (lines > 0) { maxLines = lines; ellipsize = TextUtils.TruncateAt.END }
}
fun Context.iconView(n: String, color: Int, size: Int = 24) = ImageView(this).apply { setImageDrawable(icon(n, color)); layoutParams = lp(dp(size), dp(size)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
fun Context.iconButton(n: String, desc: String, color: Int = getColor(R.color.text2), click: (View) -> Unit) = ImageView(this).apply {
    setImageDrawable(icon(n, color)); contentDescription = desc; tooltipText = desc; scaleType = ImageView.ScaleType.CENTER; background = ripple(null, dp(24)); layoutParams = lp(dp(44), dp(44)); setOnClickListener(click)
}
fun Context.button(t: String, primary: Boolean = true, danger: Boolean = false, click: (View) -> Unit) = TextView(this).apply {
    text = t; textSize = 16f; gravity = Gravity.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); minHeight = dp(50); setPadding(dp(18), dp(10), dp(18), dp(10)); isClickable = true; isFocusable = true
    setTextColor(getColor(if (danger) R.color.danger else if (primary) R.color.on_accent else R.color.accent_text)); background = ripple(round(getColor(if (primary && !danger) R.color.accent else R.color.chip), dp(14)), dp(14)); setOnClickListener(click); accessibilityDelegate = asButton
}
val asButton = object : View.AccessibilityDelegate() { override fun onInitializeAccessibilityNodeInfo(v: View, i: android.view.accessibility.AccessibilityNodeInfo) { super.onInitializeAccessibilityNodeInfo(v, i); i.className = "android.widget.Button" } }

fun Context.badge(n: String, color: Int, size: Int = 34) = FrameLayout(this).apply { background = round(color, dp(size * 0.28f)); addView(iconView(n, Color.WHITE), FrameLayout.LayoutParams(dp(size * .62f), dp(size * .62f), Gravity.CENTER)); layoutParams = lp(dp(size), dp(size)) }
fun Context.card(f: LinearLayout.() -> Unit) = col { background = round(getColor(R.color.card), dp(16)); clipToOutline = true; f() }
fun Context.line() = View(this).apply { setBackgroundColor(getColor(R.color.sep)); layoutParams = lp(M, maxOf(1, dp(.5f)), l = dp(16)) }
fun Context.section(t: String) = label(t, 14f, R.color.text2, true).apply { setPadding(dp(4), dp(22), dp(4), dp(8)); isAccessibilityHeading = true }
fun Context.toggle(on: Boolean, desc: String, f: (Boolean) -> Unit) = Switch(this).apply {
    isChecked = on; contentDescription = desc; minHeight = dp(44)
    val st = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()); background = null; splitTrack = false; switchMinWidth = dp(50)
    trackDrawable = GradientDrawable().apply { cornerRadius = dp(15).toFloat(); setSize(dp(50), dp(30)); color = ColorStateList(st, intArrayOf(getColor(R.color.accent), getColor(R.color.toggle_off))) }
    thumbDrawable = GradientDrawable().apply { shape = GradientDrawable.OVAL; setSize(dp(30), dp(30)); setColor(Color.WHITE); setStroke(dp(6), Color.TRANSPARENT) } // le contour invisible laisse 3 dp de marge
    setOnCheckedChangeListener { _, b -> f(b) }
}
fun Context.item(title: CharSequence, sub: CharSequence? = null, lead: View? = null, trail: View? = null, click: (() -> Unit)? = null) = row {
    setPadding(dp(14), dp(10), dp(12), dp(10)); minimumHeight = dp(54)
    if (lead != null) { addView(lead); (lead.layoutParams as LinearLayout.LayoutParams).marginEnd = dp(12) }
    addView(col { addView(label(title, 16f, lines = 2)); if (!sub.isNullOrEmpty()) addView(label(sub, 13.5f, R.color.text2, lines = 3)) }, lp(0, W, 1f)); if (trail != null) addView(trail)
    if (click != null) { background = ripple(null, 0); setOnClickListener { click() } }
}
fun Context.field(value: String, hint: String, type: Int = InputType.TYPE_CLASS_TEXT, multi: Boolean = false) = EditText(this).apply { styleField(hint, type, multi); setText(value); setSelection(text.length) }
fun EditText.styleField(h: String, type: Int, multi: Boolean) {
    val c = context; hint = h; inputType = if (multi) type or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES else type; textSize = 16f; setTextColor(c.getColor(R.color.text)); setHintTextColor(c.getColor(R.color.text3)); background = round(c.getColor(R.color.field), c.dp(12))
    setPadding(c.dp(14), c.dp(12), c.dp(14), c.dp(12)); minHeight = c.dp(50); gravity = if (multi) Gravity.TOP else Gravity.CENTER_VERTICAL; if (multi) { minLines = 3; maxLines = 10 }
}

fun View.pad(l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0) { setPadding(context.dp(l), context.dp(t), context.dp(r), context.dp(b)) }
/** Ajoute les barres système et le clavier à la marge existante (affichage bord à bord). */
fun View.insets(top: Boolean = true, bottom: Boolean = true) {
    val l = paddingLeft; val t = paddingTop; val r = paddingRight; val b = paddingBottom
    setOnApplyWindowInsetsListener { v, i -> val x = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()); val k = i.getInsets(WindowInsets.Type.ime()); v.setPadding(l + x.left, t + if (top) x.top else 0, r + x.right, b + if (bottom) maxOf(x.bottom, k.bottom) else 0); i }
}

/** Base des écrans : suit la visibilité pour savoir si l'app peut ouvrir une fenêtre. */
abstract class Screen : Activity() {
    override fun onCreate(b: Bundle?) { super.onCreate(b); window.setDecorFitsSystemWindows(false) }
    override fun onStart() { super.onStart(); Prompts.shown(this, true) }
    override fun onStop() { Prompts.shown(this, false); super.onStop() }
}

/** Panneau qui monte du bas de l'écran. */
class Sheet(c: Context, title: String?, tall: Boolean = false, private val onClose: (() -> Unit)? = null, build: LinearLayout.(Sheet) -> Unit) {
    val dialog = Dialog(c, R.style.Sheet)
    init {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = c.col {
            background = GradientDrawable().apply { setColor(c.getColor(R.color.bg)); val r = c.dp(24).toFloat(); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }; clipToOutline = true; pad(16, 8, 16, 12); insets(top = false)
            addView(View(c).apply { background = round(c.getColor(R.color.sep), c.dp(2)) }, lp(c.dp(36), c.dp(4), b = c.dp(8)).apply { gravity = Gravity.CENTER_HORIZONTAL })
            if (!title.isNullOrBlank()) addView(c.label(title, 20f, bold = true).apply { pad(4, 4, 4, 12); isAccessibilityHeading = true })
        }
        root.build(this)
        dialog.setContentView(root); dialog.setOnDismissListener { onClose?.invoke() }
        dialog.window!!.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT)); setGravity(Gravity.BOTTOM); setDecorFitsSystemWindows(false); setLayout(minOf(M.let { c.resources.displayMetrics.widthPixels }, c.dp(640)), if (tall) (c.resources.displayMetrics.heightPixels * .9).toInt() else W)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }
    fun show(): Sheet { dialog.show(); return this }
    fun close() { if (dialog.isShowing) dialog.dismiss() }
}

fun Context.scroll(v: View) = MaxScroll(this, 0).apply { addView(v, M, W); isVerticalScrollBarEnabled = true }
/** Défilement à hauteur limitée, pour les panneaux. */
class MaxScroll(c: Context, private val max: Int) : ScrollView(c) { init { isFillViewport = false; clipToPadding = false }
    override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, if (max > 0) MeasureSpec.makeMeasureSpec(minOf(max, if (MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED) max else MeasureSpec.getSize(h)), MeasureSpec.AT_MOST) else h) }

fun Context.menu(title: String?, vararg o: Triple<String, String, () -> Unit>) { Sheet(this, title) { s -> addView(card { o.forEachIndexed { i, (ic, t, f) -> if (i > 0) addView(line()); val red = t.startsWith("Supprimer"); addView(item(t, lead = iconView(ic, getColor(if (red) R.color.danger else R.color.text2), 22)) { s.close(); f() }.also { if (red) ((it.getChildAt(1) as LinearLayout).getChildAt(0) as TextView).setTextColor(getColor(R.color.danger)) }) } }) }.show() }
fun Context.confirm(title: String, text: String, ok: String, danger: Boolean = false, f: () -> Unit) { Sheet(this, title) { s -> addView(label(text, 16f, R.color.text2).apply { pad(4, 0, 4, 18) }); addView(row { addView(button("Annuler", false) { s.close() }, lp(0, W, 1f, r = dp(5))); addView(button(ok, !danger, danger) { s.close(); f() }, lp(0, W, 1f, l = dp(5))) }) }.show() }
fun Context.input(title: String, value: String, hint: String, ok: String = "OK", f: (String) -> Unit) { Sheet(this, title) { s -> val e = field(value, hint, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES); addView(e, lp(M, W, b = dp(14))); addView(button(ok) { s.close(); f(e.text.toString().trim()) }, lp(M, W)); s.dialog.setOnShowListener { e.focusAndShow() } }.show() }
fun View.focusAndShow() { requestFocus(); post { windowInsetsController?.show(WindowInsets.Type.ime()) } }
fun Context.toast(t: String) = android.widget.Toast.makeText(this, t, android.widget.Toast.LENGTH_LONG).show()

/** Étiquette arrondie dans du texte : variable, paramètre à toucher. */
class Chip(private val text: String, private val bg: Int, private val fg: Int, private val pad: Int) : ReplacementSpan() {
    override fun getSize(p: Paint, t: CharSequence?, s: Int, e: Int, fm: Paint.FontMetricsInt?): Int { if (fm != null) { val m = p.fontMetricsInt; fm.ascent = m.ascent - pad / 2; fm.top = fm.ascent; fm.descent = m.descent + pad / 2; fm.bottom = fm.descent }; return Math.round(p.measureText(text)) + 2 * pad }
    override fun draw(c: Canvas, t: CharSequence?, s: Int, e: Int, x: Float, top: Int, y: Int, bottom: Int, p: Paint) {
        val w = p.measureText(text); val m = p.fontMetrics; val q = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg }
        c.drawRoundRect(RectF(x + 1, y + m.ascent - pad * .1f, x + w + 2 * pad - 1, y + m.descent + pad * .1f), pad * 1f, pad * 1f, q); val o = p.color; p.color = fg; c.drawText(text, x + pad, y.toFloat(), p); p.color = o
    }
}

/** Dispose les enfants en lignes, comme du texte. */
class Wrap(c: Context, private val gap: Int) : ViewGroup(c) {
    private fun lay(w: Int, place: Boolean): Int { var x = 0; var y = 0; var h = 0; for (i in 0 until childCount) { val v = getChildAt(i); if (x > 0 && x + v.measuredWidth > w) { x = 0; y += h + gap; h = 0 }; if (place) v.layout(x, y, x + v.measuredWidth, y + v.measuredHeight); x += v.measuredWidth + gap; h = maxOf(h, v.measuredHeight) }; return y + h }
    override fun onMeasure(ws: Int, hs: Int) { val w = MeasureSpec.getSize(ws); measureChildren(MeasureSpec.makeMeasureSpec(w, MeasureSpec.AT_MOST), MeasureSpec.UNSPECIFIED); setMeasuredDimension(w, lay(w, false)) }
    override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) { lay(r - l, true) }
}
