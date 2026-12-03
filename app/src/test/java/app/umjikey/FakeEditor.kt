package app.umjikey

import app.umjikey.ime.Editor

/** 입력창 흉내: 확정된 글자와 조합 중인 글자를 따로 들고 있다. 커서는 늘 맨 끝에 있다. */
class FakeEditor : Editor {
    val committed = StringBuilder()
    var pending = ""
    var cursorMoves = 0
    var pastes = 0

    /** 붙여넣기 하면 들어갈 글. */
    var clipboard = ""
    val all: String get() = committed.toString() + pending

    override fun setComposing(text: String) {
        pending = text
    }

    override fun commit(text: String) {
        committed.append(text)
        pending = ""
    }

    override fun finishComposing() {
        committed.append(pending)
        pending = ""
    }

    override fun deleteBackward() {
        if (committed.isNotEmpty()) committed.setLength(committed.length - 1)
    }

    override fun enter() {
        finishComposing()
        committed.append('\n')
    }

    override fun moveCursor(delta: Int) {
        cursorMoves += delta
    }

    override fun textBeforeCursor(n: Int): String = all.takeLast(n)

    override fun deleteBefore(n: Int) {
        committed.setLength((committed.length - n).coerceAtLeast(0))
    }

    override fun paste() {
        pastes++
        committed.append(clipboard)
    }

    /** 실제 입력창처럼: 맨 처음이거나 문장이 끝난 뒤(마침표·물음표·느낌표 + 띄어쓰기, 줄바꿈)면 대문자. */
    override fun capsWanted(): Boolean {
        val t = all
        if (t.isEmpty() || t.endsWith("\n")) return true
        return t.endsWith(" ") && t.trimEnd().lastOrNull()?.let { it in ".?!" } == true
    }
}
