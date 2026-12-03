package app.umjikey

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Typeface
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import app.umjikey.ime.InputLogic
import app.umjikey.keyboard.Kind
import app.umjikey.keyboard.KeyboardView
import app.umjikey.settings.Prefs
import app.umjikey.settings.PrefsStore
import app.umjikey.settings.WidePreset
import app.umjikey.suggest.WordStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.time.Duration

/** 폴드 펼친 화면(약 707×823dp)과 커버 화면(약 369×905dp) 크기에서 자판을 띄워 본다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeyboardViewTest {
    private val editor = FakeEditor()
    private val logic = InputLogic(editor)

    private fun keyboard(qualifiers: String, prefs: Prefs = Prefs(haptic = false)): KeyboardView {
        RuntimeEnvironment.setQualifiers(qualifiers)
        val context = RuntimeEnvironment.getApplication()
        val v = KeyboardView(context)
        System.getProperty("umjikey.font")?.let { f ->
            if (File(f).exists()) v.typeface = Typeface.createFromFile(f)
        }
        v.prefs = prefs
        v.logic = logic
        logic.onStateChanged = { v.refresh(); layout(v) }
        logic.onSuggestions = { v.suggestions = it }
        v.onPrefsEdited = { layout(v) }
        layout(v)
        return v
    }

    private fun layout(v: KeyboardView) {
        val w = v.resources.displayMetrics.widthPixels
        v.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
    }

    private fun shot(v: KeyboardView, name: String) {
        val dir = File(System.getProperty("umjikey.shots") ?: return)
        dir.mkdirs()
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        FileOutputStream(File(dir, "$name.png")).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun event(v: View, action: Int, x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(t, t, action, x, y, 0)
        v.dispatchTouchEvent(e)
        e.recycle()
    }

    /** [at]에서 누르고, dp 단위 상대 좌표들을 차례로 지나간 뒤 뗀다. */
    private fun stroke(v: KeyboardView, at: Pair<Float, Float>, vararg path: Pair<Int, Int>, release: Boolean = true) {
        val d = v.resources.displayMetrics.density
        var x = at.first
        var y = at.second
        event(v, MotionEvent.ACTION_DOWN, x, y)
        for ((px, py) in path) {
            val tx = at.first + px * d
            val ty = at.second + py * d
            val sx = x
            val sy = y
            for (i in 1..12) {
                x = sx + (tx - sx) * i / 12
                y = sy + (ty - sy) * i / 12
                event(v, MotionEvent.ACTION_MOVE, x, y)
            }
        }
        if (release) event(v, MotionEvent.ACTION_UP, x, y)
    }

    private fun key(v: KeyboardView, label: String, nth: Int = 0) = v.keyCenter(label, nth)!!

    private val fold = "w707dp-h823dp-420dpi"
    private val cover = "w369dp-h905dp-420dpi"
    private val W = 707f

    private fun wide(preset: WidePreset, variant: Int = 0) =
        keyboard(fold, Prefs(haptic = false, widePreset = preset).withVariant(preset, variant))

    private fun xDp(v: KeyboardView, label: String, nth: Int = 0) =
        key(v, label, nth).first / v.resources.displayMetrics.density

    private fun xDp(v: KeyboardView, kind: Kind) = v.keyCenter(kind)!!.first / v.resources.displayMetrics.density

    /** 이웃한 두 키 사이 거리(dp) = 키 한 칸의 너비. */
    private fun pitch(v: KeyboardView, a: String, b: String) = xDp(v, b) - xDp(v, a)

    // ── 한글+숫자 ──

    @Test fun hangulSplitWithNumbersBetween() {
        val v = wide(WidePreset.KO_NUM, 0)
        assertEquals("같은 자판을 두 벌 두지 않는다", null, v.keyCenter("ㅇ", 1))
        assertTrue("ㅂㅈ 두 열은 왼쪽 끝", xDp(v, "ㅈ") < 120f && xDp(v, "ㄴ") < 120f)
        assertTrue("ㄸㄷㅇㅊ 열부터는 오른쪽", xDp(v, "ㄸ") > W - 280f && xDp(v, "ㄷ") > W - 280f && xDp(v, "ㅇ") > W - 280f && xDp(v, "ㅊ") > W - 280f)
        assertTrue("순서는 ㄷ ㄱ ㅅ 지우기", xDp(v, "ㄷ") < xDp(v, "ㄱ") && xDp(v, "ㄱ") < xDp(v, "ㅅ") && xDp(v, "ㅅ") < xDp(v, Kind.IME))
        assertTrue("숫자는 두 반쪽 사이", xDp(v, "ㄴ") + 40f < xDp(v, "1") && xDp(v, "/") + 40f < xDp(v, "ㄷ"))
        stroke(v, key(v, "ㅇ"), 30 to 0)                       // 아 (왼손)
        stroke(v, key(v, "ㄴ"))                                // 안
        stroke(v, key(v, "ㄴ"), -30 to 0, 0 to 0, -30 to 0)    // 녀
        stroke(v, key(v, "ㅇ"))                                // 녕
        stroke(v, key(v, "ㅎ"), 30 to 0)                       // 하 (오른손)
        stroke(v, key(v, "ㅅ"), -30 to 0, 0 to 0)              // 세
        stroke(v, key(v, "ㅇ"), 0 to -30, 0 to 0, 0 to -30)    // 요
        stroke(v, v.keyCenter(Kind.SPACE, 2)!!)                // 오른쪽 스페이스
        for (d in "2026") stroke(v, key(v, d.toString()))
        stroke(v, key(v, "1"), 0 to -30)                       // 숫자를 위로: !
        stroke(v, key(v, "@"), -30 to 0)                       // 기호 키를 왼쪽으로: #
        assertEquals("안녕하세요 2026!#", editor.all)
        assertEquals(null, v.keyCenter(Kind.SYM))
        shot(v, "ko-num-0-split")

        // 한/영: 한글이 나뉘어 있으니 영문도 그 자리에 나뉘어 나온다
        stroke(v, v.keyCenter(Kind.LANG)!!)
        assertTrue(xDp(v, "q") < 60f && xDp(v, "p") > W - 120f)
        assertTrue("가운데 숫자판과 겹치지 않는다", xDp(v, "t") + 40f < xDp(v, "1") && xDp(v, "/") + 40f < xDp(v, "b"))
        stroke(v, v.keyCenter(Kind.SHIFT)!!)
        stroke(v, key(v, "h"))
        stroke(v, key(v, "i"))
        stroke(v, key(v, "5"))
        assertEquals("안녕하세요 2026!#Hi5", editor.all)
    }

    @Test fun hangulInTheMiddleIsWideAndFlankedByNumbersAndSymbols() {
        val v = wide(WidePreset.KO_NUM, 1)
        assertTrue("한글은 가운데", xDp(v, "ㅂ") > 180f && xDp(v, "ㅅ") < W - 180f)
        assertEquals("한글 자판의 한가운데가 화면 한가운데", W / 2, (xDp(v, "ㅃ") + xDp(v, Kind.IME)) / 2, 2f)
        assertTrue("한글 키는 숫자 키보다 넓다", pitch(v, "ㅂ", "ㅈ") > pitch(v, "1", "2") * 1.25f)
        assertTrue("숫자는 왼쪽 끝, 기호는 오른쪽 끝", xDp(v, "5") < 160f && xDp(v, "@") > W - 160f)
        stroke(v, key(v, "ㅎ"), 30 to 0)   // 하
        stroke(v, key(v, "ㄴ"))            // 한
        stroke(v, key(v, "5"))
        stroke(v, key(v, "@"), 0 to -30)   // &
        shot(v, "ko-num-1-center")

        assertTrue("영문을 쓰는 중에도 맞는 이름", v.stripCenter("배치: 문자+숫자") != null && v.stripCenter("한글") == null)
        // 한/영: 영문 한 벌이 같은 자리(가운데)에, 숫자·기호는 그대로 양옆
        stroke(v, v.keyCenter(Kind.LANG)!!)
        assertEquals(null, v.keyCenter("q", 1))
        assertEquals(W / 2, (xDp(v, "q") + xDp(v, "p")) / 2, 2f)
        assertTrue(xDp(v, "4") < 160f && xDp(v, "@") > W - 160f)
        stroke(v, key(v, "a"))
        assertEquals("한5&a", editor.all)
        stroke(v, v.keyCenter(Kind.LANG)!!)

        // 변형 단추: 숫자와 기호의 좌우를 바꾼다
        stroke(v, v.stripCenter("문자 가운데")!!)
        assertEquals(2, v.prefs.variant())
        assertTrue(xDp(v, "5") > W - 160f && xDp(v, "@") < 160f)
    }

    @Test fun lettersOnOneSideStayThereInEnglishToo() {
        for ((variant, lettersRight) in listOf(3 to true, 4 to false)) {
            val v = wide(WidePreset.KO_NUM, variant)
            assertEquals(lettersRight, xDp(v, "ㅂ") > xDp(v, "9"))
            assertTrue("한글과 숫자가 양 끝에", if (lettersRight) xDp(v, Kind.IME) > W - 60f && xDp(v, "1") < 60f else xDp(v, "ㅂ") < 60f && xDp(v, "/") > W - 60f)
            assertTrue("한글 키는 숫자 키보다 넓다", pitch(v, "ㅂ", "ㅈ") > pitch(v, "1", "2") * 1.25f)
            if (lettersRight) shot(v, "ko-num-3-side")
            stroke(v, v.keyCenter(Kind.LANG)!!)
            if (lettersRight) assertTrue("영문도 오른쪽 그대로", xDp(v, "p") > W - 60f && xDp(v, "q") > xDp(v, "/"))
            else assertTrue("영문도 왼쪽 그대로", xDp(v, "q") < 60f && xDp(v, "p") < xDp(v, "@"))
            if (lettersRight) shot(v, "ko-num-3-side-english")
            stroke(v, v.keyCenter(Kind.LANG)!!)
        }
    }

    // ── 한글+영문 ──

    @Test fun hangulSplitWithEnglishBetween() {
        val v = wide(WidePreset.KO_EN, 0)
        assertEquals("한/영 키가 필요 없다", null, v.keyCenter(Kind.LANG))
        stroke(v, key(v, "ㅎ"), 30 to 0)        // 하
        stroke(v, key(v, "ㄴ"))                 // 한
        stroke(v, key(v, "ㄱ"), 25 to 25)       // 그
        stroke(v, key(v, "ㄹ"))                 // 글
        stroke(v, v.keyCenter(Kind.SPACE, 0)!!)
        for (c in "abc") stroke(v, key(v, c.toString()))
        stroke(v, v.keyCenter(Kind.SPACE, 1)!!)
        for (c in "123") stroke(v, key(v, c.toString()))
        stroke(v, key(v, "8"), 0 to -30)        // *
        stroke(v, key(v, "ㄷ"), 30 to 0)        // 영문 뒤에 바로 한글
        assertEquals("한글 abc 123*다", editor.all)
        shot(v, "ko-en-0-hangul-split")
    }

    @Test fun hangulInTheMiddleWithEnglishSplit() {
        val v = wide(WidePreset.KO_EN, 1)
        assertEquals("한/영 키가 필요 없다", null, v.keyCenter(Kind.LANG))
        assertTrue(xDp(v, "q") < 60f && xDp(v, "p") > xDp(v, "ㅅ"))
        assertTrue("지우기와 줄바꿈은 맨 오른쪽 끝", xDp(v, Kind.BACKSPACE) > W - 40f && xDp(v, Kind.ENTER) > W - 40f)
        assertEquals("지우기 키는 하나", null, v.keyCenter(Kind.BACKSPACE, 1))
        assertTrue("한글 키가 영문 키보다 넓다", pitch(v, "ㅂ", "ㅈ") > pitch(v, "q", "w") * 1.4f)
        stroke(v, key(v, "ㅎ"), 30 to 0)        // 하
        stroke(v, key(v, "ㄴ"))                 // 한
        stroke(v, key(v, "ㄱ"), 25 to 25)       // 그
        stroke(v, key(v, "ㄹ"))                 // 글
        stroke(v, v.keyCenter(Kind.SPACE, 0)!!)
        for (c in "abc") stroke(v, key(v, c.toString()))
        stroke(v, v.keyCenter(Kind.SPACE, 2)!!)
        for (c in "1290") stroke(v, key(v, c.toString()))
        stroke(v, key(v, "-"), 30 to 0)         // /
        stroke(v, key(v, "("), 0 to -30)        // {
        stroke(v, v.keyCenter(Kind.BACKSPACE)!!)
        assertEquals("한글 abc 1290/", editor.all)
        shot(v, "ko-en-1-hangul-center")
    }

    @Test fun hangulAndEnglishSideBySide() {
        for ((variant, hangulRight) in listOf(2 to true, 3 to false)) {
            val v = wide(WidePreset.KO_EN, variant)
            assertEquals(null, v.keyCenter(Kind.LANG))
            assertEquals(null, v.keyCenter(Kind.SYM))
            if (hangulRight) assertTrue(xDp(v, "p") < xDp(v, "ㅂ")) else assertTrue(xDp(v, Kind.IME) < xDp(v, "q"))
            if (hangulRight) shot(v, "ko-en-2-side")
        }
        val v = wide(WidePreset.KO_EN, 3)
        editor.committed.setLength(0); editor.pending = ""
        stroke(v, key(v, "ㄱ"), 30 to 0)        // 가
        stroke(v, key(v, "a"))
        stroke(v, key(v, "1"))
        stroke(v, key(v, "("), -30 to 0)        // [
        assertEquals("가a1[", editor.all)
    }

    // ── 한 벌 ──

    @Test fun twoHangulPadsAndTwoEnglishPads() {
        val v = wide(WidePreset.ONE, 0)
        assertTrue("한글이 양쪽에 한 벌씩", xDp(v, "ㅇ", 0) < xDp(v, "5") && xDp(v, "5") < xDp(v, "ㅇ", 1))
        assertEquals(null, v.keyCenter("ㅇ", 2))
        stroke(v, key(v, "ㅇ", 0), 30 to 0)                       // 아 (왼쪽 자판)
        stroke(v, key(v, "ㄴ", 1))                                // 안 (오른쪽 자판)
        stroke(v, key(v, "ㄴ", 0), -30 to 0, 0 to 0, -30 to 0)    // 녀
        stroke(v, key(v, "ㅇ", 1))                                // 녕
        stroke(v, key(v, "7"))
        assertEquals("안녕7", editor.all)
        shot(v, "one-0-two-hangul")

        // 한/영: 영문도 양쪽에 한 벌씩
        stroke(v, v.keyCenter(Kind.LANG)!!)
        assertTrue("영문이 양쪽에 한 벌씩", xDp(v, "p", 0) < xDp(v, "q", 1))
        assertEquals(null, v.keyCenter("q", 2))
        stroke(v, key(v, "h", 0), 0 to -30)   // 왼쪽 자판, 위로 그어 대문자
        stroke(v, key(v, "i", 1))             // 오른쪽 자판
        stroke(v, key(v, "(", 0), 30 to 0)    // 오른쪽 자판 아랫줄의 기호 키: <
        assertEquals("안녕7Hi<", editor.all)
        shot(v, "one-0-two-english")
        stroke(v, v.keyCenter(Kind.LANG, 1)!!)
        assertTrue(v.keyCenter("ㅇ", 1) != null)
    }

    @Test fun twoHangulPadsWithEnglishBetween() {
        val v = wide(WidePreset.ONE, 1)
        assertEquals("한/영 키가 필요 없다", null, v.keyCenter(Kind.LANG))
        assertTrue("한글 / 영문 / 한글", xDp(v, "ㅅ", 0) < xDp(v, "q") && xDp(v, "p") < xDp(v, "ㅂ", 1))
        assertEquals(null, v.keyCenter("q", 1))
        assertEquals("영문은 두 한글 자판 사이 빈자리의 가운데", xDp(v, "q") - xDp(v, "ㅅ", 0), xDp(v, "ㅂ", 1) - xDp(v, "p"), 2f)
        assertTrue("영문 키 너비가 27dp 이상", pitch(v, "q", "w") >= 27f)
        assertTrue("기능 키는 맨 오른쪽 끝", listOf(Kind.IME, Kind.BACKSPACE, Kind.ENTER).all { xDp(v, it) > W - 40f })
        assertEquals("지우기 키는 하나", null, v.keyCenter(Kind.BACKSPACE, 1))
        stroke(v, key(v, "ㅎ", 1), 30 to 0)      // 하 (오른쪽 자판)
        stroke(v, key(v, "ㄴ", 0))               // 한 (왼쪽 자판)
        stroke(v, key(v, "ㄱ", 0), 25 to 25)     // 그
        stroke(v, key(v, "ㄹ", 1))               // 글
        stroke(v, v.keyCenter(Kind.SPACE, 0)!!)
        for (c in "abc") stroke(v, key(v, c.toString()))
        stroke(v, v.keyCenter(Kind.SPACE, 1)!!)
        for (c in "12") stroke(v, key(v, c.toString()))
        stroke(v, key(v, "("), -30 to 0)         // [
        stroke(v, key(v, ")"), -30 to 0)         // ]
        stroke(v, key(v, "ㄷ", 1), 30 to 0)      // 다
        assertEquals("한글 abc 12[]다", editor.all)
        stroke(v, v.keyCenter(Kind.BACKSPACE)!!)
        stroke(v, v.keyCenter(Kind.ENTER)!!)
        assertEquals("한글 abc 12[]ㄷ\n", editor.all)
        shot(v, "one-1-hangul-english-hangul")
    }

    @Test fun singlePadStaysPutInEnglishToo() {
        val v = wide(WidePreset.ONE, 2)
        assertTrue("자판 한 벌은 6키 × 48dp 안쪽", xDp(v, Kind.BACKSPACE) - xDp(v, "ㅂ") < 6 * 48f)
        assertTrue("오른쪽에 붙는다", xDp(v, "ㅂ") > W - 6 * 48f - 10f)
        stroke(v, v.keyCenter(Kind.LANG)!!)
        assertTrue("영문도 오른쪽 그대로", xDp(v, "p") > W - 40f && xDp(v, "q") > W / 2)
        stroke(v, v.keyCenter(Kind.LANG)!!)

        val left = wide(WidePreset.ONE, 3)
        assertTrue("왼쪽만", xDp(left, "ㅅ") < 6 * 48f)
        stroke(left, left.keyCenter(Kind.LANG)!!)
        assertTrue("영문도 왼쪽 그대로", xDp(left, "q") < 40f && xDp(left, "p") < W / 2)
        stroke(left, left.keyCenter(Kind.LANG)!!)

        val mid = wide(WidePreset.ONE, 4)
        assertEquals("가운데만", W / 2, (xDp(mid, "ㅃ") + xDp(mid, Kind.IME)) / 2, 2f)
        assertTrue("가운데만은 한쪽 한 벌보다 좌우로 넓다", pitch(mid, "ㅂ", "ㅈ") > 75f && xDp(mid, "ㅂ") < 160f && xDp(mid, Kind.IME) > W - 160f)
        shot(mid, "one-4-center")
        stroke(mid, mid.keyCenter(Kind.LANG)!!)
        assertEquals("영문도 가운데 그대로", W / 2, (xDp(mid, "q") + xDp(mid, "p")) / 2, 2f)
        assertTrue("영문도 넓게", pitch(mid, "q", "w") > 50f)
        shot(mid, "one-4-center-english")
        stroke(mid, mid.keyCenter(Kind.LANG)!!)
    }

    @Test fun stripTapsNeverReachTheKeysBelow() {
        // "왼쪽만"에서는 입력 방식 선택(🌐) 키가 크게/작게 단추 바로 아래에 온다.
        val v = wide(WidePreset.ONE, 3)
        var pickers = 0
        v.onImePicker = { pickers++ }
        val d = v.resources.displayMetrics.density
        val ime = v.keyCenter(Kind.IME)!!
        val larger = v.stripCenter("크게")!!
        val smaller = v.stripCenter("작게")!!
        assertTrue("🌐 키가 두 단추 아래쪽에 있다", ime.first > smaller.first - 40 * d && ime.first < larger.first + 40 * d)

        // 같은 자리를 연달아 누른다: 자판이 커질수록 단추는 위로 밀리고 손가락은 아래 키 쪽에 닿는다
        val h0 = v.prefs.keyHeightDp
        for (i in 0..3) stroke(v, larger.first to larger.second + i * 10 * d)
        assertEquals("네 번 모두 '크게'로 받아들인다", h0 + 8, v.prefs.keyHeightDp)
        assertEquals("입력 방식 선택이 뜨지 않는다", 0, pickers)
        assertEquals("글자도 들어가지 않는다", "", editor.all)

        // 단추를 누른 직후에는 바로 아래 키를 눌러도 반응하지 않는다
        stroke(v, v.keyCenter(Kind.IME)!!)
        stroke(v, key(v, "ㄲ"))
        assertEquals(0, pickers)
        assertEquals("", editor.all)

        // 윗줄의 빈 곳을 눌러도 아래 키가 눌리지 않는다
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        stroke(v, (v.stripCenter("크게")!!.first + 60 * d) to 26 * d)
        stroke(v, (W - 20f) * d to 26 * d)
        assertEquals(0, pickers)
        assertEquals("", editor.all)

        // 잠시 뒤에는 평소대로
        stroke(v, key(v, "ㄲ"), 30 to 0)
        assertEquals("까", editor.all)
        stroke(v, v.keyCenter(Kind.IME)!!)
        assertEquals(1, pickers)
    }

    // ── 공통 ──

    @Test fun doubleConsonantsSitRightAboveTheirKeys() {
        val layouts = listOf<() -> KeyboardView>(
            { keyboard(cover) },
            { wide(WidePreset.KO_NUM, 0) }, { wide(WidePreset.KO_NUM, 1) }, { wide(WidePreset.KO_NUM, 3) },
            { wide(WidePreset.KO_EN, 0) }, { wide(WidePreset.KO_EN, 1) }, { wide(WidePreset.KO_EN, 2) },
            { wide(WidePreset.ONE, 0) }, { wide(WidePreset.ONE, 1) }, { wide(WidePreset.ONE, 2) }, { wide(WidePreset.ONE, 4) },
        )
        for (make in layouts) {
            val v = make()
            for ((single, double) in listOf("ㅂ" to "ㅃ", "ㅈ" to "ㅉ", "ㄷ" to "ㄸ", "ㄱ" to "ㄲ", "ㅅ" to "ㅆ")) {
                val a = key(v, single)
                val b = key(v, double)
                assertEquals("$double 는 $single 바로 위", a.first, b.first, 1f)
                assertTrue(b.second < a.second)
            }
        }
        val v = keyboard(cover)
        stroke(v, key(v, "ㄸ"), 30 to 0)        // 따
        stroke(v, key(v, "ㅇ"), 30 to -30)      // 이
        stroke(v, key(v, "ㅆ"))                 // 있
        assertEquals("따있", editor.all)
    }

    @Test fun everyArrangementFitsTheScreenWithoutOverlap() {
        for (preset in WidePreset.values()) for (variant in preset.variants.indices) for (english in listOf(false, true)) {
            val v = wide(preset, variant)
            if (english) v.keyCenter(Kind.LANG)?.let { stroke(v, it) }
            val rects = v.keyRects()
            for (r in rects) assertTrue("$preset/$variant 화면 안", r.left >= 0f && r.right <= v.width && r.bottom <= v.height)
            for (i in rects.indices) for (j in i + 1 until rects.size) {
                assertTrue("$preset/$variant (영문=$english) 키가 겹친다", !android.graphics.RectF.intersects(rects[i], rects[j]))
            }
            if (english) v.keyCenter(Kind.LANG)?.let { stroke(v, it) }
        }
    }

    @Test fun suggestionsShowInTheStripAndCanBePicked() {
        val store = WordStore()
        store.learn("안녕하세요", null, 0L)
        store.learn("안경", null, 0L)
        logic.words = store
        val v = keyboard(cover)
        assertTrue("제안이 없을 때는 단추", v.stripCenter("설정") != null && v.stripCenter("안녕하세요") == null)
        stroke(v, key(v, "ㅇ"), 30 to 0)                 // 아
        assertTrue("제안이 뜨면 단추 대신 제안", v.stripCenter("안녕하세요") != null && v.stripCenter("안경") != null)
        assertTrue(v.stripCenter("설정") == null && v.stripCenter("메뉴") != null)
        shot(v, "cover-suggest")

        // 메뉴 단추로 설정 쪽과 오간다
        stroke(v, v.stripCenter("메뉴")!!)
        assertTrue(v.stripCenter("설정") != null && v.stripCenter("안녕하세요") == null)
        stroke(v, v.stripCenter("제안")!!)
        assertTrue(v.stripCenter("안녕하세요") != null)

        // 제안을 누르면 들어가고, 바로 이어서 칠 수 있다(단추와 달리 잠깐 막지 않는다)
        stroke(v, v.stripCenter("안녕하세요")!!)
        assertEquals("안녕하세요", editor.all)
        stroke(v, v.keyCenter(Kind.SPACE)!!)
        stroke(v, key(v, "ㄴ"), 30 to 0)
        assertEquals("안녕하세요 나", editor.all)
    }

    @Test fun longPressOnASuggestionForgetsIt() {
        val store = WordStore()
        store.learn("오타임", null, 0L)
        logic.words = store
        val v = keyboard(cover)
        stroke(v, key(v, "ㅇ"), 0 to -30)                // 오
        val at = v.stripCenter("오타임")!!
        event(v, MotionEvent.ACTION_DOWN, at.first, at.second)
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(700))
        event(v, MotionEvent.ACTION_UP, at.first, at.second)
        assertEquals("지우기만 하고 넣지는 않는다", "오", editor.all)
        assertEquals(0, store.size)
        assertTrue("제안이 사라지면 단추가 돌아온다", v.stripCenter("오타임") == null && v.stripCenter("설정") != null)
    }

    @Test fun suggestionsThatDoNotFitAreLeftOut() {
        val store = WordStore()
        for (w in listOf("가나다라마바사아자차카타파하", "가나다라마바사아자차카타", "가나다라마바사아", "가나다", "가방", "가위")) store.learn(w, null, 0L)
        logic.words = store
        val v = keyboard(cover)
        stroke(v, key(v, "ㄱ"), 30 to 0)                 // 가
        for (r in v.stripRects()) assertTrue("윗줄 단추가 화면 밖으로 나가지 않는다", r.left >= 0f && r.right <= v.width)
        assertTrue(v.stripRects().size >= 2)
    }

    @Test fun pasteButtonAppearsWhenSomethingWasCopied() {
        val v = keyboard(cover)
        assertEquals(null, v.stripCenter("붙여넣기"))
        v.pasteAvailable = true
        editor.clipboard = "복사한 글"
        stroke(v, key(v, "ㄱ"), 30 to 0)
        stroke(v, v.stripCenter("붙여넣기")!!)
        assertEquals("가복사한 글", editor.all)
        assertEquals("한 번 붙여넣으면 단추는 사라진다", null, v.stripCenter("붙여넣기"))
    }

    @Test fun snippetsShowForShortcutsAndInAList() {
        val all = listOf("s1" to "회사 메일", "s2" to "🔒 은행")
        logic.shortcuts = { typed -> if ("메일".startsWith(typed) || typed == "메") listOf(all[0]) else emptyList() }
        val v = keyboard(cover)
        logic.onShortcuts = { v.shortcutHints = it }
        val picked = ArrayList<Pair<String, Boolean>>()
        v.onSnippet = { id, replace -> picked.add(id to replace) }
        assertEquals("넣어 둔 것이 없으면 상용구 단추도 없다", null, v.stripCenter("상용구"))
        v.snippets = all

        // 단축어를 치면 제안 줄에 뜬다
        stroke(v, key(v, "ㅁ"), -30 to 0, 0 to 0)          // 메
        assertTrue(v.stripCenter("회사 메일") != null)
        stroke(v, v.stripCenter("회사 메일")!!)
        assertEquals("단축어로 고르면 친 것을 지우고 넣는다", listOf("s1" to true), picked)

        // 메뉴의 '상용구' 단추로 전체 목록
        stroke(v, v.stripCenter("메뉴")!!)
        stroke(v, v.stripCenter("상용구")!!)
        assertTrue(v.stripCenter("회사 메일") != null && v.stripCenter("🔒 은행") != null && v.stripCenter("닫기") != null)
        shot(v, "cover-snippets")
        stroke(v, v.stripCenter("🔒 은행")!!)
        assertEquals("목록에서 고르면 친 것은 그대로 둔다", listOf("s1" to true, "s2" to false), picked)
        assertEquals("고르고 나면 목록이 닫힌다", null, v.stripCenter("닫기"))
        for (r in v.stripRects()) assertTrue(r.right <= v.width)
    }

    @Test fun stripButtonsChangePresetAndSize() {
        val v = wide(WidePreset.KO_NUM)
        val h0 = v.height
        stroke(v, v.stripCenter("배치")!!)
        assertEquals(WidePreset.KO_EN, v.prefs.widePreset)
        stroke(v, v.stripCenter("작게")!!)
        assertEquals(44, v.prefs.keyHeightDp)
        assertEquals(46, v.prefs.keyWidthDp)
        assertTrue(v.height < h0)
    }

    @Test fun oldLayoutSettingsCarryOver() {
        val context = RuntimeEnvironment.getApplication()
        fun old(preset: String, variant: Pair<String, Int>? = null): Prefs {
            PrefsStore.sp(context).edit().clear().putString("widePreset", preset)
                .apply { variant?.let { putInt("variant_${it.first}", it.second) } }.commit()
            return PrefsStore.load(context)
        }
        old("SPLIT_NUM").let { assertEquals(WidePreset.KO_NUM, it.widePreset); assertEquals(0, it.variant()) }
        old("KO_NUM", "KO_NUM" to 1).let { assertEquals(WidePreset.KO_NUM, it.widePreset); assertEquals(2, it.variant()) }
        old("SPLIT_EN", "SPLIT_EN" to 1).let { assertEquals(WidePreset.KO_EN, it.widePreset); assertEquals(1, it.variant()) }
        old("ONE", "ONE" to 2).let { assertEquals(WidePreset.ONE, it.widePreset); assertEquals("왼쪽만", it.widePreset.variants[it.variant()]) }
        // 0.4에서 저장한 "한 벌 · 오른쪽만"(순번 1)은 새 순번 2로 옮겨진다
        PrefsStore.sp(context).edit().clear().putString("layout", "ONE").putInt("layout_ONE", 1).commit()
        PrefsStore.load(context).let { assertEquals("오른쪽만", it.widePreset.variants[it.variant()]) }
        val saved = Prefs(widePreset = WidePreset.KO_EN).withVariant(WidePreset.KO_EN, 3)
        PrefsStore.save(context, saved)
        assertEquals(saved, PrefsStore.load(context))
    }

    @Test fun coverScreenFillsWidth() {
        val v = keyboard(cover)
        val d = v.resources.displayMetrics.density
        assertEquals(null, v.keyCenter("ㅇ", 1))
        assertTrue(v.keyCenter(Kind.BACKSPACE)!!.first / d > 369f - 45f)
        stroke(v, key(v, "ㄱ"), 0 to 30, -30 to 30)   // 궈
        assertEquals("궈", editor.all)
        shot(v, "cover")
        stroke(v, key(v, "ㄴ"), 0 to 30, release = false)   // 누: 손을 떼기 전 화면
        shot(v, "cover-press")
        event(v, MotionEvent.ACTION_CANCEL, 0f, 0f)
        assertEquals("궈", editor.all)
    }

    @Test fun secondFingerCommitsFirst() {
        val v = wide(WidePreset.KO_NUM)
        val a = key(v, "ㄴ")
        val b = key(v, "ㄱ")
        val d = v.resources.displayMetrics.density
        val t = SystemClock.uptimeMillis()
        fun multi(action: Int, ax: Float, bx: Float, count: Int) {
            val props = Array(count) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
            val coords = Array(count) { i ->
                MotionEvent.PointerCoords().apply { x = if (i == 0) ax else bx; y = if (i == 0) a.second else b.second; pressure = 1f; size = 1f }
            }
            val e = MotionEvent.obtain(t, t, action, count, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
            v.dispatchTouchEvent(e)
            e.recycle()
        }
        multi(MotionEvent.ACTION_DOWN, a.first, b.first, 1)
        for (i in 1..10) multi(MotionEvent.ACTION_MOVE, a.first + 3 * i * d, b.first, 1)
        // 왼손을 떼기 전에 오른손이 내려온다
        multi(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), a.first + 30 * d, b.first, 2)
        for (i in 1..10) multi(MotionEvent.ACTION_MOVE, a.first + 30 * d, b.first - 3 * i * d, 2)
        multi(MotionEvent.ACTION_POINTER_UP, a.first + 30 * d, b.first - 30 * d, 2)
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 1; toolType = MotionEvent.TOOL_TYPE_FINGER })
        val coords = arrayOf(MotionEvent.PointerCoords().apply { x = b.first - 30 * d; y = b.second; pressure = 1f; size = 1f })
        val up = MotionEvent.obtain(t, t, MotionEvent.ACTION_UP, 1, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        v.dispatchTouchEvent(up)
        up.recycle()
        assertEquals("나거", editor.all)
    }

    @Test fun coverEnglishHasNumberRow() {
        val v = keyboard(cover)
        stroke(v, v.keyCenter(Kind.LANG)!!)
        stroke(v, key(v, "h"), 0 to -30)      // 위로 그으면 대문자
        stroke(v, key(v, "i"))
        stroke(v, key(v, "1"))
        stroke(v, key(v, "4"), 0 to -30)      // $
        assertEquals("Hi1$", editor.all)
        shot(v, "cover-english")
        stroke(v, v.keyCenter(Kind.SYM)!!)
        stroke(v, key(v, "("), 0 to -30)      // {
        assertEquals("Hi1$" + "{", editor.all)
        shot(v, "cover-symbols")
    }

    @Test fun spaceDragMovesCursor() {
        val v = keyboard(cover)
        stroke(v, v.keyCenter(Kind.SPACE)!!, -60 to 0)
        assertTrue(editor.cursorMoves < 0)
        assertEquals("", editor.all)
    }
}
