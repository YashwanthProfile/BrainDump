package app.braindump.ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.text.Editable
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.ReplacementSpan
import android.text.style.StyleSpan
import android.text.style.UpdateLayout
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import app.braindump.data.PhotoMarkers
import app.braindump.data.PhotoMarkers.OBJ
import app.braindump.data.PhotoRef
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The day's write-up as one native text field, with photos inside the text.
 *
 * Why native: Android's own text field gives the selection people expect (double-tap selects a word,
 * long-press and drag, handles with a magnifier), and because everything is one piece of text,
 * Select all, Cut, Copy and Paste include the photos exactly where they sit.
 *
 * Each photo is one object character drawn as the picture ([PhotoSpan]). Tap a photo to select it,
 * then drag its corner (or pick a size) to resize. Undo/redo cover typing, cut, paste, photos and sizes.
 */
@SuppressLint("ViewConstructor", "AppCompatCustomView")
class WriteUpEditText(context: Context) : EditText(context) {

    /** Everything needed to put the editor back exactly as it was. */
    data class Snap(val text: String, val photos: List<Pair<Int, PhotoRef>>, val selStart: Int, val selEnd: Int)

    var history = EditHistory<Snap>()
    var onTextChange: (String) -> Unit = {}
    var onSelectionChange: () -> Unit = {}
    var onBringIntoView: (Rect) -> Unit = {}
    /** A pasted photo that doesn't belong to this day gets copied in; returns the id to use here. */
    var adoptPhoto: (String) -> String = { it }

    /** Where each photo id's file is. Changing it loads photos that were missing (e.g. just copied in). */
    var photoFiles: Map<String, File> = emptyMap()
        set(value) {
            if (value == field) return
            field = value
            if (ready) { failed.clear(); reflowPhotos() }
        }

    private var ready = false
    private var internal = 0
    private var lenBefore = 0
    private var changeEnd = 0
    private var expectedCursor = -1

    private var accent = 0xFFFF8F70.toInt()
    private var faintInk = 0x66000000
    private var quoteInk = 0xC7000000.toInt()
    private var markInk = 0x61E8C766

    private val density = resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).roundToInt()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    init {
        background = null
        setPadding(0, 0, 0, 0)
        includeFontPadding = false
        gravity = Gravity.TOP or Gravity.START
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        isSingleLine = false
        setHorizontallyScrolling(false)
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        isSaveEnabled = false
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
                lenBefore = s.length
                if (internal > 0) return
                history.record(EditHistory.kindOf(count, after), System.currentTimeMillis()) { snap() }
            }
            override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                changeEnd = start + count
                expectedCursor = changeEnd
                if (internal > 0) return
                if (count > 0 && s.subSequence(start, start + count).contains('\n')) history.breakGroup()
            }
            override fun afterTextChanged(e: Editable) {
                if (internal > 0) return
                internal++
                try {
                    // Lists keep going on Enter.
                    if (e.length == lenBefore + 1) listEdit(lenBefore, e.toString(), changeEnd)?.let {
                        e.replace(it.start, it.end, it.insert)
                        setSelection(it.cursor.coerceIn(0, e.length))
                        expectedCursor = it.cursor
                    }
                    // Text with photo markers pasted from the keyboard's clipboard: turn them into photos.
                    val str = e.toString()
                    if (str.contains("[[photo:")) {
                        val lines = Regex("(?m)^\\[\\[photo:[A-Za-z0-9-]+(?:\\|\\d{1,3})?]]$").findAll(str).toList().asReversed()
                        lines.forEach { m -> e.replace(m.range.first, m.range.last + 1, photoText(PhotoMarkers.parse(m.value)!!, adopt = true)) }
                    }
                } finally { internal-- }
                changed()
            }
        })
        ready = true
    }

    // ---------- Look ----------

    private var lastLook: List<Any>? = null

    fun applyLook(sizeSp: Float, lineHeightPx: Int, typeface: Typeface, ink: Int, hint: Int, accent: Int, faint: Int, quote: Int, mark: Int) {
        val key = listOf(sizeSp, lineHeightPx, typeface, ink, hint, accent, faint, quote, mark)
        if (key == lastLook) return
        lastLook = key
        val lookChanged = textSize != TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sizeSp, resources.displayMetrics) ||
            this.accent != accent || this.faintInk != faint
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        if (lineHeightPx > 0) setLineHeight(lineHeightPx)
        setTypeface(typeface)
        setTextColor(ink)
        setHintTextColor(hint)
        this.accent = accent; faintInk = faint; quoteInk = quote; markInk = mark
        highlightColor = (accent and 0x00FFFFFF) or 0x55000000
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            textCursorDrawable = GradientDrawable().apply { setColor(accent); setSize(dp(2), 1) }
            textSelectHandle?.let { setTextSelectHandle(it.mutate().apply { setTint(accent) }) }
            textSelectHandleLeft?.let { setTextSelectHandleLeft(it.mutate().apply { setTint(accent) }) }
            textSelectHandleRight?.let { setTextSelectHandleRight(it.mutate().apply { setTint(accent) }) }
        }
        if (lookChanged) { internal++; try { restyle() } finally { internal-- }; reflowPhotos() }
    }

    /** Bold, italic, highlight and quotes, drawn over the plain text with the markers left faint. */
    private fun restyle() {
        val e = editableText ?: return
        e.getSpans(0, e.length, InkSpan::class.java).forEach { e.removeSpan(it) }
        inlineMarks(e.toString()).forEach { (k, a, b) ->
            if (a >= b) return@forEach
            when (k) {
                InlineMark.Bold -> e.setSpan(BoldInk(), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                InlineMark.Italic -> e.setSpan(ItalicInk(), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                InlineMark.Highlight -> e.setSpan(MarkInk(markInk), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                InlineMark.Faint -> e.setSpan(ColorInk(faintInk), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                InlineMark.Quote -> { e.setSpan(ItalicInk(), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); e.setSpan(ColorInk(quoteInk), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
            }
        }
    }

    private interface InkSpan
    private class BoldInk : StyleSpan(Typeface.BOLD), InkSpan
    private class ItalicInk : StyleSpan(Typeface.ITALIC), InkSpan
    private class MarkInk(c: Int) : BackgroundColorSpan(c), InkSpan
    private class ColorInk(c: Int) : ForegroundColorSpan(c), InkSpan

    // ---------- Text in and out ----------

    /** Loads the saved write-up. Doesn't touch undo. */
    fun setStored(stored: String) {
        val (t, photos) = PhotoMarkers.toEditor(stored)
        restore(Snap(t, photos, t.length, t.length), notify = false)
    }

    fun stored(): String = serialize(editableText)

    private fun serialize(s: Spanned): String = PhotoMarkers.fromEditor(s) { i ->
        s.getSpans(i, i + 1, PhotoSpan::class.java).firstOrNull { s.getSpanStart(it) == i }?.ref
    }

    fun snap(): Snap {
        val e = editableText
        val photos = e.getSpans(0, e.length, PhotoSpan::class.java).map { e.getSpanStart(it) to it.ref }.sortedBy { it.first }
        return Snap(e.toString(), photos, selectionStart, selectionEnd)
    }

    private fun restore(s: Snap, notify: Boolean = true) {
        internal++
        try {
            val b = SpannableStringBuilder(s.text)
            s.photos.forEach { (p, ref) -> if (p < b.length && b[p] == OBJ) b.setSpan(PhotoSpan(ref), p, p + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
            val e = editableText
            e.replace(0, e.length, b)
            val len = e.length
            setSelection(s.selStart.coerceIn(0, len), s.selEnd.coerceIn(0, len))
            restyle()
        } finally { internal-- }
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.restartInput(this)
        if (notify) changed() else { invalidate(); onSelectionChange() }
    }

    private fun changed() {
        internal++
        try { restyle() } finally { internal-- }
        onTextChange(stored())
        onSelectionChange()
    }

    /** One photo as editor text, on a line of its own. */
    private fun photoText(ref: PhotoRef, adopt: Boolean): SpannableStringBuilder {
        val r = if (adopt) ref.copy(id = adoptPhoto(ref.id)) else ref
        return SpannableStringBuilder(OBJ.toString()).apply { setSpan(PhotoSpan(r), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
    }

    /** Saved-form text (from the clipboard) as editor text with photos. */
    private fun fromClipboard(stored: String): SpannableStringBuilder {
        val (t, photos) = PhotoMarkers.toEditor(stored)
        val b = SpannableStringBuilder(t)
        photos.forEach { (p, ref) -> b.setSpan(PhotoSpan(ref.copy(id = adoptPhoto(ref.id))), p, p + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        return b
    }

    private fun replaceSelection(with: CharSequence) {
        val e = editableText
        val a = min(selectionStart, selectionEnd).coerceAtLeast(0)
        val b = max(selectionStart, selectionEnd).coerceAtLeast(0)
        val ins = SpannableStringBuilder(with)
        // Photos stay on their own lines.
        if (ins.isNotEmpty() && ins[0] == OBJ && a > 0 && e[a - 1] != '\n') ins.insert(0, "\n")
        if (ins.isNotEmpty() && ins[ins.length - 1] == OBJ && b < e.length && e[b] != '\n') ins.append("\n")
        internal++
        try {
            e.replace(a, b, ins)
            setSelection((a + ins.length).coerceAtMost(e.length))
        } finally { internal-- }
        changed()
    }

    // ---------- Clipboard: photos travel with the words ----------

    override fun onTextContextMenuItem(id: Int): Boolean = when (id) {
        android.R.id.cut -> { if (copySelection()) { history.checkpoint(snap()); replaceSelection("") }; true }
        android.R.id.copy -> { copySelection(); setSelection(max(selectionStart, selectionEnd)); true }
        android.R.id.paste, android.R.id.pasteAsPlainText -> { paste(); true }
        else -> super.onTextContextMenuItem(id)
    }

    private fun copySelection(): Boolean {
        val a = min(selectionStart, selectionEnd); val b = max(selectionStart, selectionEnd)
        if (a < 0 || a == b) return false
        val text = serialize(editableText.subSequence(a, b) as Spanned)
        val clip = ClipData.newPlainText("BrainDump", text)
        // Journal text is private: ask the phone not to show it in clipboard previews.
        if (Build.VERSION.SDK_INT >= 33) clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
        return true
    }

    private fun paste() {
        val clip = (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip ?: return
        val text = (0 until clip.itemCount).joinToString("") { clip.getItemAt(it).coerceToText(context) ?: "" }
        if (text.isEmpty()) return
        history.checkpoint(snap())
        replaceSelection(fromClipboard(text))
    }

    // ---------- Undo / redo ----------

    fun undo() { history.undo(snap())?.let { restore(it) } }
    fun redo() { history.redo(snap())?.let { restore(it) } }

    override fun onKeyShortcut(keyCode: Int, event: KeyEvent): Boolean {
        if (event.isCtrlPressed) when (keyCode) {
            KeyEvent.KEYCODE_Z -> { if (event.isShiftPressed) redo() else undo(); return true }
            KeyEvent.KEYCODE_Y -> { redo(); return true }
        }
        return super.onKeyShortcut(keyCode, event)
    }

    // ---------- Formatting ----------

    /** Bold/italic/highlight: wraps the selection in a marker, or unwraps it. One undo step. */
    fun format(mark: String) {
        history.checkpoint(snap())
        val e = editableText
        val s = min(selectionStart, selectionEnd); val en = max(selectionStart, selectionEnd)
        val n = mark.length
        internal++
        try {
            if (s >= n && en + n <= e.length && e.substring(s - n, s) == mark && e.substring(en, en + n) == mark) {
                e.delete(en, en + n); e.delete(s - n, s)
                setSelection(s - n, en - n)
            } else {
                e.insert(en, mark); e.insert(s, mark)
                setSelection(s + n, en + n)
            }
        } finally { internal-- }
        changed()
    }

    // ---------- Photos ----------

    /** Puts a photo where the cursor is, on its own line, with the cursor on the line below. */
    fun insertPhoto(id: String) {
        history.checkpoint(snap())
        val e = editableText
        val at = max(selectionStart, selectionEnd).coerceIn(0, e.length)
        val sb = SpannableStringBuilder()
        if (at > 0 && e[at - 1] != '\n') sb.append('\n')
        sb.append(photoText(PhotoRef(id), adopt = false))
        val nextIsBreak = at < e.length && e[at] == '\n'
        if (!nextIsBreak) sb.append('\n')
        internal++
        try {
            e.insert(at, sb)
            setSelection((at + sb.length + if (nextIsBreak) 1 else 0).coerceAtMost(e.length))
        } finally { internal-- }
        changed()
    }

    /** The photo that is selected on its own, if any. */
    fun selectedPhoto(): PhotoRef? = selectedSpan()?.ref

    private fun selectedSpan(): PhotoSpan? {
        val e = editableText ?: return null
        val a = min(selectionStart, selectionEnd); val b = max(selectionStart, selectionEnd)
        if (b - a != 1 || e[a] != OBJ) return null
        return e.getSpans(a, b, PhotoSpan::class.java).firstOrNull()
    }

    fun selectPhotoAt(index: Int) {
        val e = editableText
        val spans = e.getSpans(0, e.length, PhotoSpan::class.java).sortedBy { e.getSpanStart(it) }
        spans.getOrNull(index)?.let { selectSpan(it) }
    }

    private fun selectSpan(span: PhotoSpan) {
        val e = editableText
        val a = e.getSpanStart(span)
        if (a < 0) return
        requestFocus()
        history.breakGroup()
        setSelection(a, a + 1)
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(windowToken, 0)
        invalidate()
        onSelectionChange()
    }

    fun resizeSelected(width: Int) {
        val span = selectedSpan() ?: return
        if (span.ref.width == width) return
        history.checkpoint(snap())
        span.ref = span.ref.copy(width = width.coerceIn(PhotoMarkers.MIN_WIDTH, 100))
        reflowPhotos()
        changed()
    }

    /** Swaps a photo for another one (e.g. its cropped copy), keeping its place and size. One undo step. */
    fun replacePhoto(oldId: String, newId: String) {
        val e = editableText
        val span = selectedSpan()?.takeIf { it.ref.id == oldId }
            ?: e.getSpans(0, e.length, PhotoSpan::class.java).sortedBy { e.getSpanStart(it) }.firstOrNull { it.ref.id == oldId }
            ?: return
        history.checkpoint(snap())
        span.ref = span.ref.copy(id = newId)
        reflowPhotos()
        changed()
    }

    fun removeSelectedPhoto() {
        val span = selectedSpan() ?: return
        history.checkpoint(snap())
        val e = editableText
        var a = e.getSpanStart(span); var b = a + 1
        if (b < e.length && e[b] == '\n') b++ else if (a > 0 && e[a - 1] == '\n') a--
        internal++
        try { e.delete(a, b); setSelection(a.coerceAtMost(e.length)) } finally { internal-- }
        changed()
    }

    /** Re-measures photos (after a size change, a photo loading, or the width changing). */
    fun reflowPhotos() {
        val e = editableText ?: return
        e.getSpans(0, e.length, PhotoSpan::class.java).forEach {
            val a = e.getSpanStart(it); val b = e.getSpanEnd(it)
            e.removeSpan(it); e.setSpan(it, a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        requestLayout(); invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != oldw && ready) post { reflowPhotos() }
    }

    private fun contentWidth(): Int {
        val w = width - totalPaddingLeft - totalPaddingRight
        return if (w > 0) w else resources.displayMetrics.widthPixels - dp(44)
    }

    private val maxPhotoHeight get() = dp(520)

    private fun photoSize(ref: PhotoRef): Pair<Int, Int> {
        val w = contentWidth() * ref.width / 100
        val aspect = aspects[ref.id] ?: 0.75f
        return w to min((w * aspect).roundToInt(), maxPhotoHeight)
    }

    // Photos are decoded off the main thread, once per id, at the width they're shown.
    private val aspects = HashMap<String, Float>()
    private val loading = HashSet<String>()
    private val failed = HashSet<String>()
    private val main = Handler(Looper.getMainLooper())

    private fun bitmapFor(id: String): Bitmap? {
        cache.get(id)?.let { return it }
        val f = photoFiles[id] ?: return null
        if (id in failed || !loading.add(id)) return null
        val target = min(contentWidth(), 1600)
        decoder.execute {
            val bmp = decode(f, target)
            main.post {
                loading.remove(id)
                if (bmp != null) { cache.put(id, bmp); aspects[id] = bmp.height.toFloat() / bmp.width; reflowPhotos() } else failed += id
            }
        }
        return null
    }

    /** Called from the photo span while drawing. */
    private fun knownAspect(id: String, bmp: Bitmap) { if (aspects[id] == null) aspects[id] = bmp.height.toFloat() / bmp.width }

    private val clip = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    /** A photo inside the text. Takes a whole line, so words never wrap around it. */
    inner class PhotoSpan(var ref: PhotoRef) : ReplacementSpan(), UpdateLayout {
        val drawn = RectF()

        override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
            val (_, h) = photoSize(ref)
            if (fm != null) {
                fm.ascent = -(h + dp(10)); fm.top = fm.ascent
                fm.descent = dp(10); fm.bottom = fm.descent
            }
            return contentWidth()
        }

        override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
            val (w, h) = photoSize(ref)
            val left = x + (contentWidth() - w) / 2f
            drawn.set(left, (y - h).toFloat(), left + w, y.toFloat())
            val r = dp(14).toFloat()
            canvas.save()
            clip.reset(); clip.addRoundRect(drawn, r, r, Path.Direction.CW)
            canvas.clipPath(clip)
            val bmp = bitmapFor(ref.id)
            if (bmp != null) {
                knownAspect(ref.id, bmp)
                val scale = max(w / bmp.width.toFloat(), h / bmp.height.toFloat())
                val sw = w / scale; val sh = h / scale
                val sl = (bmp.width - sw) / 2f; val st = (bmp.height - sh) / 2f
                canvas.drawBitmap(bmp, Rect(sl.roundToInt(), st.roundToInt(), (sl + sw).roundToInt(), (st + sh).roundToInt()), drawn, bitmapPaint)
            } else {
                fill.color = (accent and 0x00FFFFFF) or 0x22000000
                canvas.drawRect(drawn, fill)
            }
            // Selected: a tint and an outline; selected on its own: a corner handle to drag.
            val a = min(selectionStart, selectionEnd); val b = max(selectionStart, selectionEnd)
            val selected = b > a && a <= start && b >= end
            if (selected) {
                fill.color = (accent and 0x00FFFFFF) or 0x40000000
                canvas.drawRect(drawn, fill)
            }
            canvas.restore()
            if (selected) {
                stroke.color = accent; stroke.strokeWidth = dp(3).toFloat()
                canvas.drawRoundRect(drawn, r, r, stroke)
                if (a == start && b == end) {
                    fill.color = accent
                    canvas.drawCircle(drawn.right, drawn.bottom, dp(11).toFloat(), fill)
                    stroke.color = 0xFFFFFFFF.toInt(); stroke.strokeWidth = dp(2).toFloat()
                    canvas.drawCircle(drawn.right, drawn.bottom, dp(11).toFloat(), stroke)
                }
            }
        }
    }

    // ---------- Touch: tap a photo to select it, drag its corner to resize ----------

    private var tapPhoto: PhotoSpan? = null
    private var dragPhoto: PhotoSpan? = null
    private var dragBefore: Snap? = null
    private var dragStartWidth = 100
    private var downX = 0f
    private var downY = 0f

    private fun layoutX(x: Float) = x - totalPaddingLeft + scrollX
    private fun layoutY(y: Float) = y - totalPaddingTop + scrollY

    private fun photoUnder(x: Float, y: Float): PhotoSpan? {
        val e = editableText ?: return null
        val lx = layoutX(x); val ly = layoutY(y)
        return e.getSpans(0, e.length, PhotoSpan::class.java).firstOrNull { it.drawn.contains(lx, ly) }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tapPhoto = null; dragPhoto = null
                downX = event.x; downY = event.y
                val sel = selectedSpan()
                if (sel != null && hypot(layoutX(event.x) - sel.drawn.right, layoutY(event.y) - sel.drawn.bottom) < dp(32)) {
                    dragPhoto = sel; dragBefore = snap(); dragStartWidth = sel.ref.width
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
                photoUnder(event.x, event.y)?.let { tapPhoto = it; return true }
            }
            MotionEvent.ACTION_MOVE -> {
                dragPhoto?.let { span ->
                    val half = abs(layoutX(event.x) - span.drawn.centerX())
                    val pct = (2 * half / contentWidth() * 100).roundToInt().coerceIn(PhotoMarkers.MIN_WIDTH, 100)
                    if (pct != span.ref.width) { span.ref = span.ref.copy(width = pct); reflowPhotos() }
                    return true
                }
                if (tapPhoto != null) {
                    if (hypot(event.x - downX, event.y - downY) > touchSlop) tapPhoto = null
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragPhoto?.let { span ->
                    dragPhoto = null
                    parent?.requestDisallowInterceptTouchEvent(false)
                    if (span.ref.width != dragStartWidth) { dragBefore?.let { history.checkpoint(it) }; changed() }
                    return true
                }
                tapPhoto?.let { span ->
                    tapPhoto = null
                    if (event.actionMasked == MotionEvent.ACTION_UP) selectSpan(span)
                    return true
                }
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        if (!ready) return
        if (internal == 0 && selEnd != expectedCursor) history.breakGroup()
        invalidate()
        onSelectionChange()
    }

    // ---------- Keep the cursor on screen inside the scrolling page ----------

    override fun requestRectangleOnScreen(rectangle: Rect, immediate: Boolean): Boolean {
        if (ready) onBringIntoView(Rect(rectangle))
        return true
    }

    fun cursorRect(): Rect? {
        val l = layout ?: return null
        val line = l.getLineForOffset(max(selectionEnd, 0).coerceAtMost(text.length))
        return Rect(0, l.getLineTop(line) + totalPaddingTop, width, l.getLineBottom(line) + totalPaddingTop + dp(24))
    }

    companion object {
        private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
            override fun sizeOf(key: String, value: Bitmap) = value.byteCount
        }
        private val decoder = Executors.newSingleThreadExecutor()

        /** Decodes a photo at most [target] pixels wide, upright (camera rotation applied). */
        fun decode(f: File, target: Int): Bitmap? = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)) { d, info, _ ->
                val s = info.size
                if (s.width > target && target > 0) d.setTargetSize(target, (s.height.toLong() * target / s.width).toInt().coerceAtLeast(1))
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } catch (t: Throwable) {
            try {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.path, o)
                var sample = 1
                while (target > 0 && o.outWidth / (sample * 2) >= target) sample *= 2
                BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
            } catch (_: Throwable) { null }
        }
    }
}
