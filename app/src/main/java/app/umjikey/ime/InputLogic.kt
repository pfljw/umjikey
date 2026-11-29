package app.umjikey.ime

import app.umjikey.hangul.Compose
import app.umjikey.hangul.Composer
import app.umjikey.hangul.Step

enum class Mode { KO, EN, SYM }
enum class Shift { OFF, ONCE, LOCK }

/** 글자를 받는 쪽(입력창). 서비스가 InputConnection으로 구현한다. */
interface Editor {
    fun setComposing(text: String)
    fun commit(text: String)
    fun finishComposing()
    fun deleteBackward()
    fun enter()
    fun moveCursor(delta: Int)
    fun beginBatch() {}
    fun endBatch() {}
}

/** 키 입력을 글자로 바꾸는 상태 기계. 안드로이드에 의존하지 않는다. */
class InputLogic(private val editor: Editor) {
    var mode = Mode.KO
        private set
    var lastLang = Mode.KO
        private set
    var shift = Shift.OFF
        private set
    var onStateChanged: (() -> Unit)? = null

    private var state: Compose = Composer.EMPTY

    /** 긋는 동작이 시작될 때의 조합 상태. 긋는 동안 미리보기는 늘 여기서 다시 계산한다. */
    private var base: Compose? = null

    /** 지금 입력창에 조합 중으로 표시해 둔 글자. */
    var shown: String = ""
        private set

    /** 입력창이 바뀌었을 때. 조합 상태를 버린다(입력창 쪽은 건드리지 않는다). */
    fun reset() {
        state = Composer.EMPTY
        base = null
        shown = ""
        if (shift != Shift.OFF) {
            shift = Shift.OFF
            onStateChanged?.invoke()
        }
    }

    fun startInput(numeric: Boolean, latin: Boolean) {
        reset()
        val want = when {
            numeric -> Mode.SYM
            latin -> Mode.EN
            mode == Mode.SYM -> lastLang
            else -> mode
        }
        if (want != mode) {
            if (want != Mode.SYM) lastLang = want
            mode = want
            onStateChanged?.invoke()
        }
    }

    // ── 한글 ────────────────────────────────────────────────

    fun jamoBegin() {
        base = state
    }

    private fun step(cons: Char?, vowel: Char?): Step {
        val b = base ?: state
        return when {
            cons != null && vowel != null -> Composer.flick(b, cons, vowel)
            cons != null -> Composer.tap(b, cons)
            vowel != null -> Composer.vowel(b, vowel)
            else -> Step("", b)
        }
    }

    private fun show(text: String) {
        if (text != shown) {
            editor.setComposing(text)
            shown = text
        }
    }

    /** 긋는 중: 지금 손을 떼면 나올 결과를 입력창에 바로 보여 준다. */
    fun jamoPreview(cons: Char?, vowel: Char?) {
        val r = step(cons, vowel)
        show(r.commit + r.state.text)
    }

    fun jamoEnd(cons: Char?, vowel: Char?) {
        val r = step(cons, vowel)
        if (r.commit.isNotEmpty()) {
            editor.beginBatch()
            editor.commit(r.commit)
            editor.setComposing(r.state.text)
            editor.endBatch()
            shown = r.state.text
        } else {
            show(r.state.text)
        }
        state = r.state
        base = null
    }

    fun jamoCancel() {
        val b = base ?: return
        show(b.text)
        base = null
    }

    // ── 그 밖의 키 ──────────────────────────────────────────

    /** 조합 중인 글자를 그대로 확정한다. */
    fun flush() {
        if (base != null) jamoCancel()
        if (!state.isEmpty || shown.isNotEmpty()) {
            editor.finishComposing()
            state = Composer.EMPTY
            shown = ""
        }
    }

    fun text(s: String) {
        flush()
        editor.commit(s)
    }

    fun letter(ch: Char, forceUpper: Boolean) {
        flush()
        val upper = forceUpper || shift != Shift.OFF
        editor.commit((if (upper) ch.uppercaseChar() else ch).toString())
        if (shift == Shift.ONCE) {
            shift = Shift.OFF
            onStateChanged?.invoke()
        }
    }

    fun space() = text(" ")

    fun backspace() {
        if (base != null) jamoCancel()
        if (!state.isEmpty) {
            state = Composer.backspace(state)
            show(state.text)
        } else {
            editor.deleteBackward()
        }
    }

    fun enter() {
        flush()
        editor.enter()
    }

    fun cursor(delta: Int) {
        flush()
        editor.moveCursor(delta)
    }

    fun shiftTap() {
        shift = when (shift) {
            Shift.OFF -> Shift.ONCE
            Shift.ONCE -> Shift.LOCK
            Shift.LOCK -> Shift.OFF
        }
        onStateChanged?.invoke()
    }

    fun toggleLang() {
        flush()
        val cur = if (mode == Mode.SYM) lastLang else mode
        mode = if (cur == Mode.KO) Mode.EN else Mode.KO
        lastLang = mode
        shift = Shift.OFF
        onStateChanged?.invoke()
    }

    fun toggleSym() {
        flush()
        if (mode == Mode.SYM) {
            mode = lastLang
        } else {
            lastLang = mode
            mode = Mode.SYM
        }
        shift = Shift.OFF
        onStateChanged?.invoke()
    }
}
