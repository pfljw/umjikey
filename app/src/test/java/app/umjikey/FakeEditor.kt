package app.umjikey

import app.umjikey.ime.Editor

/** 입력창 흉내: 확정된 글자와 조합 중인 글자를 따로 들고 있다. */
class FakeEditor : Editor {
    val committed = StringBuilder()
    var pending = ""
    var cursorMoves = 0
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
}
