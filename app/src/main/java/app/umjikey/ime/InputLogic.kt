package app.umjikey.ime

import app.umjikey.hangul.Compose
import app.umjikey.hangul.Composer
import app.umjikey.hangul.Step
import app.umjikey.suggest.WordStore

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

    /** 커서 바로 앞의 글자를 최대 [n]자. */
    fun textBeforeCursor(n: Int): String = ""

    /** 커서 앞 [n]자를 지운다. */
    fun deleteBefore(n: Int) {}

    /** 입력창에 붙여넣기를 시킨다(자판은 클립보드 내용을 읽지 않는다). */
    fun paste() {}

    /** 지금 커서 자리에서 영문을 대문자로 시작해야 하는지(문장 첫머리 등). */
    fun capsWanted(): Boolean = false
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

    // ── 제안 ──
    /** 입력 기록. 없으면 제안도 기억도 하지 않는다. */
    var words: WordStore? = null

    /** 이 입력창에서 제안을 보일지(비밀번호 칸 등에서는 끈다). */
    var suggesting = true

    /** 이 입력창에서 친 낱말을 기억할지(비밀번호·시크릿 모드에서는 끈다). */
    var learning = true

    /** 영문 문장 첫 글자를 자동으로 대문자로. */
    var autoCaps = true

    var clock: () -> Long = System::currentTimeMillis
    var onSuggestions: ((List<String>) -> Unit)? = null
    var suggestions: List<String> = emptyList()
        private set

    // ── 상용구 ──
    /** 치고 있는 글자로 시작하는 단축어를 가진 상용구의 (id, 이름)을 돌려준다. 내용은 여기로 오지 않는다. */
    var shortcuts: ((String) -> List<Pair<String, String>>)? = null
    var onShortcuts: ((List<Pair<String, String>>) -> Unit)? = null
    var shortcutHints: List<Pair<String, String>> = emptyList()
        private set

    private var state: Compose = Composer.EMPTY

    /** 긋는 동작이 시작될 때의 조합 상태. 긋는 동안 미리보기는 늘 여기서 다시 계산한다. */
    private var base: Compose? = null

    /** 지금 입력창에 조합 중으로 표시해 둔 글자. */
    var shown: String = ""
        private set

    /** 지금 치고 있는 낱말 가운데 이미 확정되어 입력창에 들어간 부분(조합 중인 글자는 뺀다). */
    private val word = StringBuilder()

    /** 바로 앞에 친 낱말(다음 낱말 제안에 쓴다). */
    private var previous: String? = null

    /** 제안에서 골라 넣어 이미 한 번 센 낱말. 그대로 끝나면 다시 세지 않는다. */
    private var picked: String? = null

    /** 지금의 시프트가 자동 대문자로 켜진 것인지. */
    private var autoShift = false

    /** 지금 낱말의 첫 글자가 자동 대문자로 들어갔는지(기억할 때는 소문자로 되돌린다). */
    private var autoCapped = false

    /** 입력창이 바뀌었을 때. 조합 상태를 버린다(입력창 쪽은 건드리지 않는다). */
    fun reset() {
        state = Composer.EMPTY
        base = null
        shown = ""
        word.setLength(0)
        previous = null
        picked = null
        autoShift = false
        autoCapped = false
        if (shift != Shift.OFF) {
            shift = Shift.OFF
            onStateChanged?.invoke()
        }
        refresh()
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
        sync()
    }

    /** 커서가 우리 모르게 옮겨졌을 때: 입력창을 다시 읽어 지금 낱말을 맞춘다. */
    fun sync() {
        if (!state.isEmpty || base != null) return
        readWord()
        previous = null
        picked = null
        applyAutoCaps()
        refresh()
    }

    private fun readWord() {
        word.setLength(0)
        if (!suggesting || words == null) return
        val before = editor.textBeforeCursor(WordStore.MAX_LENGTH)
        word.append(before.takeLastWhile(WordStore::isWordChar))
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
            word.append(r.commit)
        } else {
            show(r.state.text)
        }
        state = r.state
        base = null
        if (cons != null || vowel != null) dropAutoShift()
        refresh()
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
            word.append(shown)
            editor.finishComposing()
            state = Composer.EMPTY
            shown = ""
        }
    }

    /** 낱말이 끝났다: 기억하고, [keep]이면 다음 낱말 제안을 위해 앞 낱말로 둔다. */
    private fun endWord(keep: Boolean) {
        // 문장 첫머리라서 대문자가 된 낱말은 소문자로 기억한다(Hello → hello).
        val w = if (autoCapped) word.toString().replaceFirstChar { it.lowercaseChar() } else word.toString()
        word.setLength(0)
        autoCapped = false
        if (WordStore.isWord(w) && learning && w != picked) words?.learn(w, previous, clock())
        previous = if (keep && WordStore.isToken(w)) w else null
        picked = null
    }

    fun text(s: String) {
        flush()
        editor.commit(s)
        var ended = false
        for (ch in s) {
            if (WordStore.isWordChar(ch)) {
                word.append(ch)
            } else {
                endWord(keep = ch == ' ')
                ended = true
            }
        }
        if (ended) applyAutoCaps()
        refresh()
    }

    fun letter(ch: Char, forceUpper: Boolean) {
        flush()
        val out = if (forceUpper || shift != Shift.OFF) ch.uppercaseChar() else ch
        editor.commit(out.toString())
        if (word.isEmpty()) autoCapped = autoShift && shift == Shift.ONCE && !forceUpper
        word.append(out)
        if (shift == Shift.ONCE) {
            shift = Shift.OFF
            autoShift = false
            onStateChanged?.invoke()
        }
        refresh()
    }

    fun space() = text(" ")

    fun backspace() {
        if (base != null) jamoCancel()
        if (!state.isEmpty) {
            state = Composer.backspace(state)
            show(state.text)
        } else if (word.isNotEmpty()) {
            editor.deleteBackward()
            word.setLength(word.length - 1)
            if (word.isEmpty()) autoCapped = false
        } else {
            // 낱말 바깥(띄어쓰기 등)을 지운다. 지우기 전에 읽어 두고, 한 글자 지워진 뒤의 낱말을 미리 맞춘다
            // (지우기는 키 이벤트로 보내서 바로 다시 읽으면 아직 반영되지 않았을 수 있다).
            val before = if (suggesting && words != null) editor.textBeforeCursor(WordStore.MAX_LENGTH + 1) else ""
            editor.deleteBackward()
            word.append(before.dropLast(1).takeLastWhile(WordStore::isWordChar))
            previous = null
        }
        picked = null
        dropAutoShift()
        refresh()
    }

    fun enter() {
        flush()
        endWord(keep = false)
        editor.enter()
        applyAutoCaps()
        refresh()
    }

    fun cursor(delta: Int) {
        flush()
        editor.moveCursor(delta)
        sync()
    }

    fun paste() {
        flush()
        endWord(keep = false)
        editor.paste()
        refresh()
    }

    fun shiftTap() {
        shift = when {
            autoShift && shift == Shift.ONCE -> Shift.OFF // 자동으로 켜진 대문자를 끄려고 누른 것
            shift == Shift.OFF -> Shift.ONCE
            shift == Shift.ONCE -> Shift.LOCK
            else -> Shift.OFF
        }
        autoShift = false
        onStateChanged?.invoke()
    }

    fun toggleLang() {
        flush()
        val cur = if (mode == Mode.SYM) lastLang else mode
        mode = if (cur == Mode.KO) Mode.EN else Mode.KO
        lastLang = mode
        shift = Shift.OFF
        autoShift = false
        applyAutoCaps(notify = false)
        onStateChanged?.invoke()
        refresh()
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
        autoShift = false
        applyAutoCaps(notify = false)
        onStateChanged?.invoke()
        refresh()
    }

    // ── 자동 대문자 ─────────────────────────────────────────

    /** 낱말을 시작하는 자리에서만 입력창에 물어본다(글자마다 묻지 않는다). */
    private fun applyAutoCaps(notify: Boolean = true) {
        if (!autoCaps) return
        val want = word.isEmpty() && state.isEmpty && mode != Mode.SYM && editor.capsWanted()
        if (want && shift == Shift.OFF) {
            shift = Shift.ONCE
            autoShift = true
        } else if (!want && autoShift && shift == Shift.ONCE) {
            shift = Shift.OFF
            autoShift = false
        } else {
            return
        }
        if (notify) onStateChanged?.invoke()
    }

    /** 한글을 치기 시작했으면 자동으로 켜 둔 대문자는 필요 없다. */
    private fun dropAutoShift() {
        if (autoShift && shift == Shift.ONCE) {
            shift = Shift.OFF
            autoShift = false
            onStateChanged?.invoke()
        }
    }

    // ── 제안 ────────────────────────────────────────────────

    private fun refresh() {
        val prefix = word.toString() + state.text
        // 단축어는 비밀번호 칸을 포함해 어디서나 본다(이메일·암호를 넣으려는 곳이 바로 그런 칸이다).
        val hints = if (prefix.isEmpty()) emptyList() else shortcuts?.invoke(prefix).orEmpty()
        if (hints != shortcutHints) {
            shortcutHints = hints
            onShortcuts?.invoke(hints)
        }
        val store = words
        val list = if (store == null || !suggesting) {
            emptyList()
        } else {
            val prev = previous
            when {
                prefix.isNotEmpty() -> store.complete(prefix, LIMIT, clock())
                prev != null -> store.following(prev, LIMIT)
                else -> emptyList()
            }
        }
        if (list != suggestions) {
            suggestions = list
            onSuggestions?.invoke(list)
        }
    }

    /** 제안을 골랐다: 치던 앞부분을 지우고 낱말을 통째로 넣는다. */
    fun pick(choice: String) {
        if (base != null) jamoCancel()
        val typed = word.toString()
        editor.beginBatch()
        if (!state.isEmpty || shown.isNotEmpty()) editor.setComposing("")
        state = Composer.EMPTY
        shown = ""
        // 입력창이 우리가 아는 것과 다르면(커서가 옮겨졌다면) 남의 글자를 지우지 않는다.
        if (typed.isNotEmpty() && editor.textBeforeCursor(typed.length) != typed) {
            editor.endBatch()
            sync()
            return
        }
        if (typed.isNotEmpty()) editor.deleteBefore(typed.length)
        // 한글은 조사가 붙으니 띄우지 않고, 영문은 한 칸 띄운다.
        val spaced = choice.last() in 'a'..'z' || choice.last() in 'A'..'Z'
        // 문장 첫머리에서 고르면 첫 글자를 대문자로 넣는다(기억은 소문자 그대로).
        val capital = autoCapped || (typed.isEmpty() && autoShift && shift == Shift.ONCE)
        val out = if (capital) choice.replaceFirstChar { it.uppercaseChar() } else choice
        editor.commit(if (spaced) "$out " else out)
        editor.endBatch()
        autoCapped = false
        if (learning) words?.learn(choice, previous, clock())
        word.setLength(0)
        if (spaced) {
            previous = choice
            picked = null
        } else {
            word.append(choice)
            picked = choice
        }
        dropAutoShift()
        refresh()
    }

    /**
     * 상용구 내용을 넣는다. [replaceTyped]이면 치던 단축어를 지우고 그 자리에 넣는다.
     * 내용은 기억하지 않고(낱말 제안에 남지 않게), 넣은 뒤에는 새 낱말로 시작한다.
     * @return 넣었으면 true. 입력창이 우리가 아는 것과 달라 넣지 않았으면 false.
     */
    fun insert(text: String, replaceTyped: Boolean): Boolean {
        if (base != null) jamoCancel()
        val typed = word.toString()
        editor.beginBatch()
        if (replaceTyped) {
            if (!state.isEmpty || shown.isNotEmpty()) editor.setComposing("")
            state = Composer.EMPTY
            shown = ""
            if (typed.isNotEmpty() && editor.textBeforeCursor(typed.length) != typed) {
                editor.endBatch()
                sync()
                return false
            }
            if (typed.isNotEmpty()) editor.deleteBefore(typed.length)
        } else if (!state.isEmpty || shown.isNotEmpty()) {
            editor.finishComposing()
            state = Composer.EMPTY
            shown = ""
        }
        editor.commit(text)
        editor.endBatch()
        word.setLength(0)
        previous = null
        picked = null
        autoCapped = false
        dropAutoShift()
        refresh()
        return true
    }

    /** 제안에 뜬 낱말을 기록에서 지운다(오타가 기억됐을 때). */
    fun forget(choice: String) {
        words?.forget(choice)
        refresh()
    }

    private companion object {
        const val LIMIT = 8
    }
}
