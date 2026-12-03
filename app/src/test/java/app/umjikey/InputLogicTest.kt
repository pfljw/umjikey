package app.umjikey

import app.umjikey.ime.InputLogic
import app.umjikey.ime.Mode
import org.junit.Assert.assertEquals
import org.junit.Test

class InputLogicTest {
    private val editor = FakeEditor()
    private val logic = InputLogic(editor)

    /**
     * 입력 표기: "ㄱ" 톡, "ㄱㅏ" 자음에서 그음, "+ㅏ" 모음 키, "<" 지우기, "_" 스페이스.
     * 긋는 입력은 실제처럼 누름(자음 미리보기) → 그음 → 뗌 순서로 넣는다.
     */
    private fun type(vararg tokens: String): String {
        for (t in tokens) when {
            t == "<" -> logic.backspace()
            t == "_" -> logic.space()
            t.startsWith("+") -> {
                logic.jamoBegin()
                logic.jamoPreview(null, t[1])
                logic.jamoEnd(null, t[1])
            }
            else -> {
                val vowel = t.getOrNull(1)
                logic.jamoBegin()
                logic.jamoPreview(t[0], null)
                if (vowel != null) logic.jamoPreview(t[0], vowel)
                logic.jamoEnd(t[0], vowel)
            }
        }
        return editor.all
    }

    @Test fun greeting() = assertEquals("안녕하세요", type("ㅇㅏ", "ㄴ", "ㄴㅕ", "ㅇ", "ㅎㅏ", "ㅅㅔ", "ㅇㅛ"))

    @Test fun flickKeepsPreviousFinal() = assertEquals("국가", type("ㄱㅜ", "ㄱ", "ㄱㅏ"))

    @Test fun flickFromIeungKeepsFinal() = assertEquals("밖에", type("ㅂㅏ", "ㄱ", "ㄱ", "ㅇㅔ"))

    @Test fun doubleFinalByTwoTaps() = assertEquals("있다", type("ㅇㅣ", "ㅅ", "ㅅ", "ㄷㅏ"))

    @Test fun compoundFinal() = assertEquals("닭이 없어", type("ㄷㅏ", "ㄹ", "ㄱ", "ㅇㅣ", "_", "ㅇㅓ", "ㅂ", "ㅅ", "ㅇㅓ"))

    @Test fun doubleInitialByTapThenFlick() = assertEquals("까", type("ㄱ", "ㄱㅏ"))

    @Test fun doubleInitialByLongPress() = assertEquals("아까", type("ㅇㅏ", "ㄲㅏ"))

    @Test fun tapAfterOpenSyllableIsFinalNotDouble() = assertEquals("악가", type("ㅇㅏ", "ㄱ", "ㄱㅏ"))

    @Test fun loneConsonants() = assertEquals("ㅋㅋㅋ", type("ㅋ", "ㅋ", "ㅋ"))

    @Test fun loneVowels() = assertEquals("ㅠㅠ", type("+ㅠ", "+ㅠ"))

    @Test fun vowelKeyJoinsConsonant() = assertEquals("가", type("ㄱ", "+ㅏ"))

    @Test fun vowelKeyPullsFinal() = assertEquals("가가", type("ㄱㅏ", "ㄱ", "+ㅏ"))

    @Test fun vowelKeyCombines() = assertEquals("과", type("ㄱㅗ", "+ㅏ"))

    @Test fun invalidFinalStartsNewSyllable() = assertEquals("가ㄸ", type("ㄱㅏ", "ㄸ"))

    @Test fun backspaceUndoesStepByStep() {
        assertEquals("값", type("ㄱㅏ", "ㅂ", "ㅅ"))
        assertEquals("갑", type("<"))
        assertEquals("가", type("<"))
        assertEquals("ㄱ", type("<"))
        assertEquals("", type("<"))
    }

    @Test fun backspaceDeletesCommittedText() {
        type("ㄱㅏ", "ㄴㅏ")
        assertEquals("가", type("<", "<"))
        assertEquals("", type("<"))
    }

    @Test fun previewDoesNotLeak() {
        // ㄴ을 눌렀다가(받침 미리보기 '간') 그어서 '가나'가 되어야 한다.
        type("ㄱㅏ")
        logic.jamoBegin()
        logic.jamoPreview('ㄴ', null)
        assertEquals("간", editor.all)
        logic.jamoPreview('ㄴ', 'ㅏ')
        assertEquals("가나", editor.all)
        logic.jamoPreview('ㄴ', 'ㅐ')
        assertEquals("가내", editor.all)
        logic.jamoEnd('ㄴ', 'ㅐ')
        assertEquals("가내", editor.all)
        assertEquals("가", editor.committed.toString())
    }

    @Test fun cancelRestores() {
        type("ㄱㅏ")
        logic.jamoBegin()
        logic.jamoPreview('ㄴ', 'ㅏ')
        logic.jamoCancel()
        assertEquals("가", editor.all)
        assertEquals("간", type("ㄴ"))
    }

    @Test fun lettersAndModes() {
        logic.autoCaps = false
        logic.toggleLang()
        assertEquals(Mode.EN, logic.mode)
        logic.shiftTap()
        logic.letter('h', false)
        logic.letter('i', false)
        logic.letter('a', true)
        assertEquals("HiA", editor.all)
        logic.toggleSym()
        assertEquals(Mode.SYM, logic.mode)
        logic.toggleSym()
        assertEquals(Mode.EN, logic.mode)
    }

    @Test fun textFlushesComposition() = assertEquals("가.나", run { type("ㄱㅏ"); logic.text("."); type("ㄴㅏ") })
}
