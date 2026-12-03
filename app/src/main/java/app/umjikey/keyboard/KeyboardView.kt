package app.umjikey.keyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import app.umjikey.gesture.Flick
import app.umjikey.gesture.StrokeTracker
import app.umjikey.hangul.Hangul
import app.umjikey.ime.InputLogic
import app.umjikey.ime.Mode
import app.umjikey.ime.Shift
import app.umjikey.settings.Prefs
import app.umjikey.settings.WidePreset
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 자판 화면. 넓은 화면(폴드 펼침)에서는 자판을 화면 폭에 맞춰 늘리지 않고,
 * 정해진 너비의 자판 한 벌을 한쪽에 붙이거나 양쪽에 한 벌씩 둔다.
 */
class KeyboardView(context: Context) : View(context) {

    var logic: InputLogic? = null
        set(value) {
            field = value
            refresh()
        }

    var prefs: Prefs = Prefs()
        set(value) {
            if (field != value) {
                field = value
                rebuild()
                requestLayout()
                invalidate()
            }
        }

    var onImePicker: (() -> Unit)? = null
    var onSettings: (() -> Unit)? = null
    var onPrefsEdited: ((Prefs) -> Unit)? = null

    var typeface: Typeface = Typeface.DEFAULT
        set(value) {
            field = value
            textPaint.typeface = value
            invalidate()
        }

    private class KeyBox(val key: Key, val rect: RectF)
    private class StripButton(val id: String, val label: String, val rect: RectF, val action: () -> Unit)

    private class Gesture(
        val pointerId: Int,
        val box: KeyBox?,
        val strip: StripButton?,
        val downX: Float,
        val downY: Float,
        val tracker: StrokeTracker,
    ) {
        var x = downX
        var y = downY
        var cons: Char? = null
        var vowel: Char? = null
        var flickOut: String? = null
        var upper = false
        var longPressed = false
        var cursorMode = false
        var cursorX = 0f
    }

    private class Palette(dark: Boolean) {
        val bg = if (dark) 0xFF17181C.toInt() else 0xFFE6E9EE.toInt()
        val key = if (dark) 0xFF3A3D45.toInt() else 0xFFFFFFFF.toInt()
        val keyFn = if (dark) 0xFF26282E.toInt() else 0xFFC9CFD8.toInt()
        val keyDown = if (dark) 0xFF565A66.toInt() else 0xFFAEB7C4.toInt()
        val text = if (dark) 0xFFF1F2F4.toInt() else 0xFF16181C.toInt()
        val dim = if (dark) 0xFF9EA3AD.toInt() else 0xFF6A7180.toInt()
        val accent = if (dark) 0xFF6F97FF.toInt() else 0xFF2F62E8.toInt()
        val onAccent = if (dark) 0xFF0B1020.toInt() else 0xFFFFFFFF.toInt()
    }

    private val dp = resources.displayMetrics.density
    private var palette = Palette(isDark(resources.configuration))

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val tmp = RectF()

    private val boxes = ArrayList<KeyBox>()
    private val stripButtons = ArrayList<StripButton>()

    // 윗줄 단추를 누르면 자판 높이가 바뀌어 단추가 손가락 밑에서 밀려난다.
    // 그 직후의 터치가 아래 글자 키(예: 입력 방식 선택)에 닿지 않게 잠깐 막아 둔다.
    private var guardUntil = 0L
    private var guardId: String? = null

    /** 윗줄에 띄울 제안 낱말. 있으면 단추 대신 제안이 보이고, 맨 왼쪽 단추로 메뉴와 오간다. */
    var suggestions: List<String> = emptyList()
        set(value) {
            if (field != value) {
                field = value
                showMenu = false
                rebuildStrip()
                invalidate()
            }
        }

    /** 붙여넣을 것이 있으면 윗줄 메뉴에 붙여넣기 단추를 낸다. */
    var pasteAvailable = false
        set(value) {
            if (field != value) {
                field = value
                rebuildStrip()
                invalidate()
            }
        }

    /** 치고 있는 단축어에 맞는 상용구 (id, 이름). 낱말 제안보다 앞에 보인다. */
    var shortcutHints: List<Pair<String, String>> = emptyList()
        set(value) {
            if (field != value) {
                field = value
                showMenu = false
                rebuildStrip()
                invalidate()
            }
        }

    /** 넣어 둔 상용구 전체 (id, 이름). 하나라도 있으면 윗줄 메뉴에 '상용구' 단추가 생긴다. */
    var snippets: List<Pair<String, String>> = emptyList()
        set(value) {
            if (field != value) {
                field = value
                if (value.isEmpty()) showSnippets = false
                rebuildStrip()
                invalidate()
            }
        }

    /** 상용구를 골랐다: (id, 치던 단축어를 지우고 넣을지). */
    var onSnippet: ((String, Boolean) -> Unit)? = null

    private var showMenu = false
    private var showSnippets = false
    private var stripLeft = 0f
    private var active: Gesture? = null
    private var bottomInset = 0

    private val stripH = 30f * dp
    private val padTop = 2f * dp
    private val gap = 2.5f * dp
    private val sidePad = 6f * dp
    private val blockGap = 10f * dp

    // 뷰의 postDelayed는 창에 붙기 전에는 실행되지 않으므로 핸들러를 따로 둔다.
    private val timers = Handler(Looper.getMainLooper())
    private val longPress = Runnable { onLongPress() }
    private val repeatDelete = object : Runnable {
        override fun run() {
            if (active?.box?.key?.kind != Kind.BACKSPACE) return
            logic?.backspace()
            timers.postDelayed(this, 55)
        }
    }

    init {
        isHapticFeedbackEnabled = true
        setOnApplyWindowInsetsListener { _, insets ->
            val b = if (Build.VERSION.SDK_INT >= 30) {
                insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            } else {
                @Suppress("DEPRECATION") insets.systemWindowInsetBottom
            }
            if (b != bottomInset) {
                bottomInset = b
                requestLayout()
            }
            insets
        }
    }

    val backgroundColor: Int get() = palette.bg

    /** 자판 종류나 시프트 상태가 바뀌었을 때. */
    fun refresh() {
        rebuild()
        invalidate()
    }

    private fun isDark(c: Configuration) =
        c.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        palette = Palette(isDark(newConfig))
        invalidate()
    }

    // ── 크기와 배치 ─────────────────────────────────────────

    private val isWide: Boolean get() = width / dp >= WIDE_MIN_DP

    private fun padBottom() = (4f + prefs.bottomPadDp) * dp

    /** 화면 높이의 절반을 넘지 않도록 키 높이를 줄인다(가로로 눕힌 커버 화면 등). */
    private fun rowHeight(): Float {
        val want = prefs.keyHeightDp * dp
        val room = resources.displayMetrics.heightPixels * 0.5f - stripH - padTop - padBottom()
        return max(min(want, room / Layouts.ROWS), 28f * dp)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = stripH + padTop + Layouts.ROWS * rowHeight() + padBottom() + bottomInset
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), h.roundToInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        rebuild()
    }

    private fun arrangement(): Arrangement {
        val l = logic
        val mode = l?.mode ?: Mode.KO
        val last = l?.lastLang ?: Mode.KO
        return if (isWide) Layouts.wide(prefs.widePreset, prefs.variant(), mode, last)
        else Layouts.narrow(mode, last)
    }

    private fun rebuild() {
        boxes.clear()
        val w = width.toFloat()
        if (w <= 0f) return

        val blocks = arrangement().blocks
        // 넓은 화면에서는 키 너비를 정해 두고, 덩어리들을 왼쪽·가운데·오른쪽에 붙인다.
        val room = w - 2 * sidePad - (blocks.size - 1) * blockGap
        val unit = min(prefs.keyWidthDp * dp, room / blocks.sumOf { it.cols.toDouble() }.toFloat())
        val rowH = rowHeight()
        // 가운데 덩어리는 좌우 덩어리 사이 빈자리의 한가운데에 둔다(좌우 너비가 달라도 겹치지 않게).
        val freeLeft = sidePad + (blocks.firstOrNull { it.align == Align.LEFT }?.let { it.cols * unit + blockGap } ?: 0f)
        val freeRight = w - sidePad - (blocks.firstOrNull { it.align == Align.RIGHT }?.let { it.cols * unit + blockGap } ?: 0f)
        var first = w
        for (block in blocks) {
            val bw = if (block.align == Align.FILL) w - 2 * sidePad else block.cols * unit
            val left = when (block.align) {
                Align.LEFT, Align.FILL -> sidePad
                Align.RIGHT -> w - sidePad - bw
                Align.CENTER -> (freeLeft + freeRight - bw) / 2f
            }
            first = min(first, left)
            block.rows.forEachIndexed { r, row ->
                val per = bw / row.sumOf { it.weight.toDouble() }.toFloat()
                var x = left
                val top = stripH + padTop + r * rowH
                for (key in row) {
                    val kw = per * key.weight
                    if (key.kind != Kind.SPACER) {
                        boxes.add(KeyBox(key, RectF(x + gap, top + gap, x + kw - gap, top + rowH - gap)))
                    }
                    x += kw
                }
            }
        }

        stripLeft = first + gap
        rebuildStrip()
    }

    /** 자판 위 한 줄. 제안이 있으면 제안을, 없으면 설정·배치·크기 단추를 보여 준다. */
    private fun rebuildStrip() {
        stripButtons.clear()
        if (width <= 0) return
        var x = stripLeft
        // 화면 밖으로 나가는 단추는 넣지 않는다. 넣었으면 true.
        fun add(id: String, label: String, minWidth: Float = 0f, action: () -> Unit): Boolean {
            val chip = id == CANDIDATE || id == SNIPPET
            textPaint.textSize = (if (chip) 14f else 12.5f) * dp
            val bw = max(textPaint.measureText(label) + 18f * dp, minWidth)
            if (x + bw > width - sidePad) return false
            stripButtons.add(StripButton(id, label, RectF(x, 3f * dp, x + bw, stripH - 1f * dp), action))
            x += bw + 5f * dp
            return true
        }
        if (showSnippets) {
            add("menu", "닫기") { showSnippets = false; rebuildStrip() }
            for ((id, name) in snippets) {
                if (!add(SNIPPET, name, 52f * dp) { showSnippets = false; rebuildStrip(); onSnippet?.invoke(id, false) }) break
            }
            return
        }
        val hints = shortcutHints.isNotEmpty() || suggestions.isNotEmpty()
        if (hints && !showMenu) {
            add("menu", "메뉴") { showMenu = true; rebuildStrip() }
            for ((id, name) in shortcutHints) {
                if (!add(SNIPPET, name, 52f * dp) { onSnippet?.invoke(id, true) }) return
            }
            for (word in suggestions) {
                if (!add(CANDIDATE, word, 52f * dp) { logic?.pick(word) }) break
            }
            return
        }
        if (hints) add("menu", "제안") { showMenu = false; rebuildStrip() }
        add("settings", "설정") { onSettings?.invoke() }
        if (snippets.isNotEmpty()) add("snippets", "상용구") { showSnippets = true; rebuildStrip() }
        if (isWide) {
            add("preset", "배치: ${prefs.widePreset.title}") { cyclePreset() }
            val preset = prefs.widePreset
            if (preset.variants.size > 1) {
                add("variant", preset.variants[prefs.variant()]) {
                    edit(prefs.withVariant(preset, (prefs.variant() + 1) % preset.variants.size))
                }
            }
        }
        add("smaller", "작게") { resize(-1) }
        add("larger", "크게") { resize(+1) }
        if (pasteAvailable) add("paste", "붙여넣기") { logic?.paste(); pasteAvailable = false }
    }

    private fun cyclePreset() {
        val all = WidePreset.values()
        edit(prefs.copy(widePreset = all[(prefs.widePreset.ordinal + 1) % all.size]))
    }

    private fun resize(sign: Int) {
        edit(
            prefs.copy(
                keyHeightDp = (prefs.keyHeightDp + 2 * sign).coerceIn(Prefs.KEY_HEIGHT),
                keyWidthDp = (prefs.keyWidthDp + 2 * sign).coerceIn(Prefs.KEY_WIDTH),
            ),
        )
    }

    private fun edit(p: Prefs) {
        prefs = p
        onPrefsEdited?.invoke(p)
    }

    /** 시험용: [label] 키의 가운데 좌표. [nth]는 같은 키가 여러 벌일 때 몇 번째인지. */
    internal fun keyCenter(label: String, nth: Int = 0): Pair<Float, Float>? =
        boxes.filter { it.key.label == label }.getOrNull(nth)
            ?.let { it.rect.centerX() to it.rect.centerY() }

    internal fun keyCenter(kind: Kind, nth: Int = 0): Pair<Float, Float>? =
        boxes.filter { it.key.kind == kind }.getOrNull(nth)
            ?.let { it.rect.centerX() to it.rect.centerY() }

    internal fun keyRects(): List<RectF> = boxes.map { RectF(it.rect) }

    internal fun stripRects(): List<RectF> = stripButtons.map { RectF(it.rect) }

    internal fun stripCenter(prefix: String): Pair<Float, Float>? =
        stripButtons.firstOrNull { it.label.startsWith(prefix) }
            ?.let { it.rect.centerX() to it.rect.centerY() }

    // ── 터치 ────────────────────────────────────────────────

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                // 다른 손가락이 내려오면 앞 손가락의 입력을 바로 확정한다(양손 빠른 입력).
                finish()
                val i = e.actionIndex
                begin(e.getPointerId(i), e.getX(i), e.getY(i))
            }
            MotionEvent.ACTION_MOVE -> active?.let { g ->
                val i = e.findPointerIndex(g.pointerId)
                if (i >= 0) {
                    for (h in 0 until e.historySize) move(g, e.getHistoricalX(i, h), e.getHistoricalY(i, h))
                    move(g, e.getX(i), e.getY(i))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP ->
                if (e.getPointerId(e.actionIndex) == active?.pointerId) finish()
            MotionEvent.ACTION_CANCEL -> cancel()
        }
        return true
    }

    private fun hit(x: Float, y: Float): KeyBox? {
        var best: KeyBox? = null
        var bestD = 14f * dp
        for (b in boxes) {
            val dx = max(max(b.rect.left - x, x - b.rect.right), 0f)
            val dy = max(max(b.rect.top - y, y - b.rect.bottom), 0f)
            val d = max(dx, dy)
            if (d < bestD) {
                bestD = d
                best = b
            }
        }
        return best
    }

    private fun newTracker(): StrokeTracker {
        val t = prefs.flickDp * dp
        return StrokeTracker(t, t * 0.8f)
    }

    private fun begin(pointerId: Int, x: Float, y: Float) {
        val guarded = SystemClock.uptimeMillis() < guardUntil
        if (y < stripH || guarded) {
            // 방금 누른 단추는 자판이 커져 위로 밀려났어도 같은 자리에서 다시 눌린 것으로 본다.
            val s = stripButtons.firstOrNull {
                x >= it.rect.left - 3 * dp && x <= it.rect.right + 3 * dp && (y < stripH || it.id == guardId)
            }
            if (s != null) {
                active = Gesture(pointerId, null, s, x, y, newTracker())
                // 제안을 길게 누르면 그 낱말을 기록에서 지운다.
                if (s.id == CANDIDATE) timers.postDelayed(longPress, 550)
                invalidate()
            }
            // 윗줄의 빈 곳이나 단추를 누른 직후의 터치는 글자 키로 넘기지 않는다.
            return
        }
        val box = hit(x, y) ?: return
        val g = Gesture(pointerId, box, null, x, y, newTracker())
        g.tracker.start(x, y)
        active = g
        tick(HapticFeedbackConstants.KEYBOARD_TAP)
        val l = logic
        when (box.key.kind) {
            Kind.CONSONANT -> {
                g.cons = box.key.label[0]
                l?.jamoBegin()
                l?.jamoPreview(g.cons, null)
            }
            Kind.VOWEL -> l?.jamoBegin()
            Kind.BACKSPACE -> {
                l?.backspace()
                timers.postDelayed(repeatDelete, 380)
            }
            Kind.SPACE -> {
                g.cursorX = x
                timers.postDelayed(longPress, 550)
            }
            else -> {}
        }
        invalidate()
    }

    private fun move(g: Gesture, x: Float, y: Float) {
        g.x = x
        g.y = y
        val box = g.box ?: return
        when (box.key.kind) {
            Kind.CONSONANT, Kind.VOWEL -> if (g.tracker.move(x, y)) {
                timers.removeCallbacks(longPress)
                val v = Flick.vowel(g.tracker.angles, prefs.diagSwap)
                if (v != g.vowel) {
                    g.vowel = v
                    logic?.jamoPreview(g.cons, v)
                    tick(HapticFeedbackConstants.CLOCK_TICK)
                    invalidate()
                }
            }
            Kind.FLICK -> if (g.tracker.move(x, y)) {
                val k = box.key
                val out = when (Flick.dir4(g.tracker.angles[0])) {
                    0 -> k.right
                    1 -> k.up
                    2 -> k.left
                    else -> k.down
                }
                if (out != g.flickOut) {
                    g.flickOut = out
                    if (out != null) tick(HapticFeedbackConstants.CLOCK_TICK)
                    invalidate()
                }
            }
            Kind.LETTER -> if (g.tracker.move(x, y)) {
                val up = Flick.dir4(g.tracker.angles[0]) == 1
                if (up != g.upper) {
                    g.upper = up
                    invalidate()
                }
            }
            Kind.SPACE -> {
                if (!g.cursorMode && !g.longPressed && abs(x - g.downX) > 18f * dp) {
                    g.cursorMode = true
                    g.cursorX = x
                    timers.removeCallbacks(longPress)
                }
                if (g.cursorMode) {
                    val stepPx = 11f * dp
                    val steps = ((x - g.cursorX) / stepPx).toInt()
                    if (steps != 0) {
                        g.cursorX += steps * stepPx
                        logic?.cursor(steps)
                        tick(HapticFeedbackConstants.CLOCK_TICK)
                    }
                }
            }
            else -> {}
        }
    }

    private fun onLongPress() {
        val g = active ?: return
        g.strip?.let {
            if (it.id == CANDIDATE) {
                g.longPressed = true
                tick(HapticFeedbackConstants.LONG_PRESS)
                logic?.forget(it.label)
            }
            return
        }
        val box = g.box ?: return
        when (box.key.kind) {
            Kind.SPACE -> {
                g.longPressed = true
                tick(HapticFeedbackConstants.LONG_PRESS)
                onImePicker?.invoke()
            }
            else -> {}
        }
    }

    private fun inside(g: Gesture, r: RectF, slop: Float) =
        g.x >= r.left - slop && g.x <= r.right + slop && g.y >= r.top - slop && g.y <= r.bottom + slop

    private fun finish() {
        val g = active ?: return
        active = null
        timers.removeCallbacks(longPress)
        timers.removeCallbacks(repeatDelete)
        invalidate()
        g.strip?.let {
            if (!g.longPressed && g.x >= it.rect.left - 10f * dp && g.x <= it.rect.right + 10f * dp &&
                abs(g.y - g.downY) < 24f * dp
            ) {
                // 자판 크기나 배치를 바꾸는 단추만 뒤따르는 터치를 잠깐 막는다. 제안을 고른 뒤에는 바로 이어서 친다.
                if (it.id in RESIZING) {
                    guardUntil = SystemClock.uptimeMillis() + STRIP_GUARD_MS
                    guardId = it.id
                }
                it.action()
                invalidate()
            }
            return
        }
        val box = g.box ?: return
        val l = logic ?: return
        val key = box.key
        val onKey = inside(g, box.rect, 18f * dp)
        when (key.kind) {
            Kind.CONSONANT, Kind.VOWEL -> l.jamoEnd(g.cons, g.vowel)
            Kind.FLICK -> l.text(g.flickOut ?: key.label)
            Kind.LETTER -> l.letter(key.label[0], g.upper)
            Kind.SPACE -> if (!g.cursorMode && !g.longPressed) l.space()
            Kind.ENTER -> if (onKey) l.enter()
            Kind.SHIFT -> if (onKey) l.shiftTap()
            Kind.LANG -> if (onKey) l.toggleLang()
            Kind.SYM -> if (onKey) l.toggleSym()
            Kind.IME -> if (onKey) onImePicker?.invoke()
            Kind.BACKSPACE, Kind.SPACER -> {}
        }
    }

    private fun cancel() {
        val g = active ?: return
        active = null
        timers.removeCallbacks(longPress)
        timers.removeCallbacks(repeatDelete)
        val kind = g.box?.key?.kind
        if (kind == Kind.CONSONANT || kind == Kind.VOWEL) logic?.jamoCancel()
        invalidate()
    }

    override fun onDetachedFromWindow() {
        cancel()
        super.onDetachedFromWindow()
    }

    private fun tick(kind: Int) {
        if (prefs.haptic) performHapticFeedback(kind)
    }

    // ── 그리기 ──────────────────────────────────────────────

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(palette.bg)
        val g = active
        val l = logic

        for (s in stripButtons) {
            val candidate = s.id == CANDIDATE || s.id == SNIPPET
            fill.color = when {
                g?.strip === s -> palette.keyDown
                candidate -> palette.key
                else -> palette.keyFn
            }
            canvas.drawRoundRect(s.rect, 8f * dp, 8f * dp, fill)
            text(
                canvas, s.label, s.rect.centerX(), s.rect.centerY(), (if (candidate) 14f else 12.5f) * dp,
                if (s.id == SNIPPET) palette.accent else palette.text,
            )
        }

        for (b in boxes) {
            val k = b.key
            val down = g != null && g.box === b
            val plain = k.kind == Kind.CONSONANT || k.kind == Kind.LETTER || k.kind == Kind.FLICK ||
                k.kind == Kind.SPACE || k.kind == Kind.VOWEL
            fill.color = when {
                down -> palette.keyDown
                k.kind == Kind.ENTER -> palette.accent
                plain -> palette.key
                else -> palette.keyFn
            }
            canvas.drawRoundRect(b.rect, 7f * dp, 7f * dp, fill)
            drawLabel(canvas, b, l)
        }

        if (g?.box != null) drawOverlay(canvas, g, g.box)
    }

    private fun drawLabel(canvas: Canvas, b: KeyBox, l: InputLogic?) {
        val r = b.rect
        val k = b.key
        val cx = r.centerX()
        val cy = r.centerY()
        val unit = min(r.width(), r.height())
        when (k.kind) {
            Kind.CONSONANT -> {
                text(canvas, k.label, cx, cy, unit * 0.5f, palette.text)
            }
            Kind.VOWEL -> text(canvas, k.label, cx, cy, unit * 0.32f, palette.accent)
            Kind.LETTER -> {
                val s = if (l != null && l.shift != Shift.OFF) k.label.uppercase() else k.label
                text(canvas, s, cx, cy, min(r.height() * 0.44f, r.width() * 0.62f), palette.text)
            }
            Kind.FLICK -> {
                text(canvas, k.label, cx, cy, unit * 0.44f, palette.text)
                val small = max(unit * 0.2f, 9f * dp)
                val mx = min(r.width() * 0.36f, unit * 0.42f)
                val my = r.height() * 0.33f
                k.left?.let { text(canvas, it, cx - mx, cy, small, palette.dim) }
                k.right?.let { text(canvas, it, cx + mx, cy, small, palette.dim) }
                k.up?.let { text(canvas, it, cx, cy - my, small, palette.dim) }
                k.down?.let { text(canvas, it, cx, cy + my, small, palette.dim) }
            }
            Kind.SPACE -> text(canvas, k.label, cx, cy, unit * 0.27f, palette.dim)
            Kind.LANG, Kind.SYM -> text(canvas, k.label, cx, cy, min(unit * 0.3f, r.width() * 0.3f), palette.text)
            Kind.BACKSPACE -> iconBackspace(canvas, cx, cy, unit * 0.2f)
            Kind.ENTER -> iconEnter(canvas, cx, cy, unit * 0.2f)
            Kind.SHIFT -> iconShift(canvas, cx, cy, unit * 0.22f, l?.shift ?: Shift.OFF)
            Kind.IME -> iconGlobe(canvas, cx, cy, unit * 0.2f)
            Kind.SPACER -> {}
        }
    }

    /** 누르고 있는 키 위의 미리보기 말풍선과, 갈 수 있는 방향 길잡이. */
    private fun drawOverlay(canvas: Canvas, g: Gesture, b: KeyBox) {
        val k = b.key
        val cons = g.cons
        val vowel = g.vowel
        val preview: String? = when (k.kind) {
            Kind.CONSONANT ->
                if (cons != null && vowel != null) Hangul.syllable(cons, vowel).toString() else cons?.toString()
            Kind.VOWEL -> vowel?.toString()
            Kind.FLICK -> g.flickOut ?: k.label
            Kind.LETTER -> {
                val up = g.upper || (logic?.shift ?: Shift.OFF) != Shift.OFF
                if (up) k.label.uppercase() else k.label
            }
            else -> null
        }
        val r = b.rect
        val jamo = k.kind == Kind.CONSONANT || k.kind == Kind.VOWEL
        val showGuide = prefs.guide && jamo
        val radius = max(r.width(), r.height()) * 0.92f
        val dot = 11f * dp

        if (preview != null) {
            val bw = max(46f * dp, r.width() * 0.9f)
            val bh = 30f * dp
            // 길잡이가 있으면 그 위에, 없으면 키 바로 위에 띄운다.
            val want = if (showGuide) r.centerY() - radius - dot - bh - 2f * dp else r.top - bh - 4f * dp
            val top = max(0f, want)
            var cx = r.centerX()
            if (showGuide && want < 0f) {
                // 맨 윗줄은 위쪽 자리가 없으니 길잡이를 가리지 않게 옆으로 비킨다.
                val shift = bw / 2f + radius * 0.71f + dot + 4f * dp
                cx = if (cx - shift - bw / 2f >= 0f) cx - shift else cx + shift
            }
            val left = (cx - bw / 2f).coerceIn(0f, max(0f, width - bw))
            tmp.set(left, top, left + bw, top + bh)
            fill.color = palette.accent
            canvas.drawRoundRect(tmp, 9f * dp, 9f * dp, fill)
            text(canvas, preview, tmp.centerX(), tmp.centerY(), 19f * dp, palette.onAccent)
        }

        if (showGuide) {
            val options = if (vowel == null) Flick.initialOptions(prefs.diagSwap)
            else Flick.nextOptions(vowel, g.tracker.angles.firstOrNull() ?: 0f)
            for ((angle, v) in options) {
                val rad = Math.toRadians(angle.toDouble())
                val hx = r.centerX() + (cos(rad) * radius).toFloat()
                val hy = r.centerY() - (sin(rad) * radius).toFloat()
                fill.color = palette.bg
                canvas.drawCircle(hx, hy, dot, fill)
                stroke.color = palette.accent
                stroke.strokeWidth = 1.2f * dp
                canvas.drawCircle(hx, hy, dot, stroke)
                text(canvas, v.toString(), hx, hy, 13f * dp, palette.accent)
            }
        }
    }

    private fun text(canvas: Canvas, s: String, cx: Float, cy: Float, size: Float, color: Int) {
        textPaint.textSize = size
        textPaint.color = color
        canvas.drawText(s, cx, cy - (textPaint.descent() + textPaint.ascent()) / 2f, textPaint)
    }

    private fun line(color: Int) {
        stroke.color = color
        stroke.strokeWidth = 1.7f * dp
    }

    private fun iconBackspace(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        line(palette.text)
        path.rewind()
        path.moveTo(cx - 1.5f * s, cy)
        path.lineTo(cx - 0.6f * s, cy - s)
        path.lineTo(cx + 1.4f * s, cy - s)
        path.lineTo(cx + 1.4f * s, cy + s)
        path.lineTo(cx - 0.6f * s, cy + s)
        path.close()
        path.moveTo(cx - 0.1f * s, cy - 0.4f * s)
        path.lineTo(cx + 0.7f * s, cy + 0.4f * s)
        path.moveTo(cx + 0.7f * s, cy - 0.4f * s)
        path.lineTo(cx - 0.1f * s, cy + 0.4f * s)
        canvas.drawPath(path, stroke)
    }

    private fun iconEnter(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        line(palette.onAccent)
        path.rewind()
        path.moveTo(cx + s, cy - s)
        path.lineTo(cx + s, cy + 0.3f * s)
        path.lineTo(cx - s, cy + 0.3f * s)
        path.moveTo(cx - 0.4f * s, cy - 0.3f * s)
        path.lineTo(cx - s, cy + 0.3f * s)
        path.lineTo(cx - 0.4f * s, cy + 0.9f * s)
        canvas.drawPath(path, stroke)
    }

    private fun iconShift(canvas: Canvas, cx: Float, cy: Float, s: Float, shift: Shift) {
        line(if (shift == Shift.OFF) palette.text else palette.accent)
        path.rewind()
        path.moveTo(cx, cy - s)
        path.lineTo(cx + s, cy)
        path.lineTo(cx + 0.45f * s, cy)
        path.lineTo(cx + 0.45f * s, cy + 0.8f * s)
        path.lineTo(cx - 0.45f * s, cy + 0.8f * s)
        path.lineTo(cx - 0.45f * s, cy)
        path.lineTo(cx - s, cy)
        path.close()
        if (shift != Shift.OFF) {
            fill.color = palette.accent
            canvas.drawPath(path, fill)
        }
        canvas.drawPath(path, stroke)
        if (shift == Shift.LOCK) {
            canvas.drawLine(cx - 0.6f * s, cy + 1.25f * s, cx + 0.6f * s, cy + 1.25f * s, stroke)
        }
    }

    private fun iconGlobe(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        line(palette.text)
        canvas.drawCircle(cx, cy, s, stroke)
        tmp.set(cx - 0.45f * s, cy - s, cx + 0.45f * s, cy + s)
        canvas.drawOval(tmp, stroke)
        canvas.drawLine(cx - s, cy, cx + s, cy, stroke)
    }

    private companion object {
        const val WIDE_MIN_DP = 480f
        const val STRIP_GUARD_MS = 500L
        const val CANDIDATE = "candidate"
        const val SNIPPET = "snippet"
        val RESIZING = setOf("preset", "variant", "smaller", "larger")
    }
}
