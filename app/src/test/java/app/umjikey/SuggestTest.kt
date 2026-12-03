package app.umjikey

import app.umjikey.hangul.Hangul
import app.umjikey.ime.InputLogic
import app.umjikey.ime.Shift
import app.umjikey.suggest.WordStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SuggestTest {
    private val editor = FakeEditor()
    private val store = WordStore()
    private var now = 1_000_000L
    private val logic = InputLogic(editor).also {
        it.words = store
        it.clock = { now }
    }

    /** InputLogicTest와 같은 표기: "ㄱ" 톡, "ㄱㅏ" 그음, "_" 스페이스, "<" 지우기, 영문 한 글자는 그대로. */
    private fun type(vararg tokens: String): String {
        for (t in tokens) when {
            t == "<" -> logic.backspace()
            t == "_" -> logic.space()
            t == "\n" -> logic.enter()
            t.length == 1 && t[0].code < 128 && t[0].isLetter() -> logic.letter(t[0], false)
            t[0].code < 128 -> logic.text(t)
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

    private fun english(s: String) = s.forEach { if (it == ' ') logic.space() else logic.letter(it, false) }

    // ── 낱자 풀기 ──

    @Test fun jamoKeySplitsSyllablesAndCompoundFinals() {
        assertEquals("ㅇㅏㄴㄴㅕㅇ", Hangul.jamoKey("안녕"))
        assertEquals("ㄷㅏㄹㄱㅇㅣ", Hangul.jamoKey("닭이"))
        assertEquals("ㅇㅣㅆㄷㅏ", Hangul.jamoKey("있다"))
        assertEquals("ㄱㅘ", Hangul.jamoKey("과"))
        assertEquals("abc1", Hangul.jamoKey("ABc1"))
    }

    // ── 기록 ──

    @Test fun completesByJamoPrefix() {
        store.learn("가나다", null, now)
        store.learn("간식", null, now)
        store.learn("고구마", null, now)
        assertEquals(setOf("가나다", "간식", "고구마"), store.complete("ㄱ", 8, now).toSet())
        assertEquals(setOf("가나다", "간식"), store.complete("가", 8, now).toSet())
        // '간'은 '가나다'(ㄱㅏㄴㅏ…)의 앞부분이기도 하다: 받침으로 눌러 둔 ㄴ이 다음 글자의 첫소리가 될 수 있다
        assertEquals(setOf("가나다", "간식"), store.complete("간", 8, now).toSet())
        assertEquals(listOf("간식"), store.complete("간ㅅ", 8, now))
        assertEquals("똑같은 낱말은 제안하지 않는다", emptyList<String>(), store.complete("간식", 8, now))
    }

    @Test fun ranksByUseAndRecency() {
        store.learn("학교", null, now)
        repeat(3) { store.learn("학생", null, now) }
        assertEquals(listOf("학생", "학교"), store.complete("학", 8, now))
        // 석 달 뒤에 '학교'를 한 번 더 쓰면, 오래전에 세 번 쓴 '학생'보다 앞에 온다
        now += 120L * 24 * 60 * 60 * 1000
        store.learn("학교", null, now)
        assertEquals(listOf("학교", "학생"), store.complete("학", 8, now))
    }

    @Test fun ignoresNonWords() {
        store.learn("가", "앞말", now)      // 한 글자
        store.learn("2026", null, now)      // 숫자만
        store.learn("a".repeat(40), null, now)
        assertEquals(0, store.size)
        store.learn("3월", null, now)
        store.learn("don't", null, now)
        assertEquals(2, store.size)
    }

    @Test fun forgetsAndSurvivesSaveLoad() {
        store.learn("안녕하세요", null, now)
        store.learn("반갑습니다", "안녕하세요", now)
        store.learn("오타임", null, now)
        store.forget("오타임")
        assertTrue(store.dirty)
        val copy = WordStore()
        copy.load(store.serialize())
        assertFalse(store.dirty)
        assertEquals(2, copy.size)
        assertEquals(listOf("안녕하세요"), copy.complete("안", 8, now))
        assertEquals(listOf("반갑습니다"), copy.following("안녕하세요", 8))
        assertEquals(emptyList<String>(), copy.complete("오", 8, now))
    }

    @Test fun keepsOnlyTheMostUsefulWordsWhenFull() {
        val small = WordStore(maxWords = 20)
        repeat(5) { small.learn("자주쓰는말", null, now) }
        for (i in 0 until 40) small.learn("낱말$i", null, now + i)
        assertTrue(small.size <= 22)
        assertEquals(listOf("자주쓰는말"), small.complete("자", 8, now))
    }

    // ── 입력하면서 제안 ──

    @Test fun learnsTypedWordsAndSuggestsThemAgain() {
        type("ㅇㅏ", "ㄴ", "ㄴㅕ", "ㅇ", "ㅎㅏ", "ㅅㅔ", "ㅇㅛ", "_")
        assertEquals(1, store.size)
        assertEquals("띄어 쓴 직후에는 제안이 없다", emptyList<String>(), logic.suggestions)
        type("ㅇㅏ")
        assertEquals(listOf("안녕하세요"), logic.suggestions)
        type("ㄴ")
        assertEquals(listOf("안녕하세요"), logic.suggestions)
        type("ㄱㅏ")                                  // 안가: 더는 맞지 않는다
        assertEquals(emptyList<String>(), logic.suggestions)
    }

    @Test fun pickingReplacesWhatWasTyped() {
        store.learn("안녕하세요", null, now)
        type("ㅇㅏ", "ㄴ", "ㄴㅕ")                     // 안녀
        assertEquals("안녀", editor.all)
        logic.pick("안녕하세요")
        assertEquals("한글은 조사가 붙으니 띄우지 않는다", "안녕하세요", editor.all)
        type("_", "ㄴㅏ")
        assertEquals("안녕하세요 나", editor.all)
    }

    @Test fun pickedWordIsCountedOnceAndCanBeExtended() {
        store.learn("학교", null, now)
        store.learn("학교에서", null, now)
        type("ㅎㅏ")
        logic.pick("학교")
        assertEquals("고른 낱말로 시작하는 더 긴 낱말을 이어서 제안", listOf("학교에서"), logic.suggestions)
        type("_")
        repeat(3) { store.learn("학생", null, now) }
        // 학교: 미리 1 + 고를 때 1 = 2번 (띄어쓰기에서 또 세지 않는다) → 3번 쓴 학생보다 뒤
        assertEquals(listOf("학생", "학교", "학교에서"), store.complete("학", 8, now))
    }

    @Test fun suggestsTheNextWord() {
        type("ㅈㅏ", "ㄹ", "_", "ㅂㅜ", "ㅌㅏ", "ㄱ", "ㅎㅏ", "ㅂ", "ㄴㅣ", "ㄷㅏ", "\n")   // 잘 부탁합니다
        type("ㅈㅏ", "ㄹ", "_")
        assertEquals(listOf("부탁합니다"), logic.suggestions)
        logic.pick("부탁합니다")
        assertEquals("잘 부탁합니다\n잘 부탁합니다", editor.all)
    }

    @Test fun englishWordsGetASpaceAndNextWord() {
        logic.toggleLang()
        english("hello world ")
        assertEquals("문장 첫머리는 자동 대문자", "Hello world ", editor.all)
        english("he")
        assertEquals("기억은 소문자로", listOf("hello"), logic.suggestions)
        logic.pick("hello")
        assertEquals("Hello world hello ", editor.all)
        assertEquals(listOf("world"), logic.suggestions)
        // 문장 첫머리에서 고르면 대문자로 들어간다
        logic.text(".")
        logic.space()
        english("wo")
        logic.pick("world")
        assertEquals("Hello world hello . World ", editor.all)
    }

    @Test fun backspaceKeepsSuggestionsInStep() {
        store.learn("감사합니다", null, now)
        type("ㄱㅏ", "ㅁ", "ㅅㅏ", "ㅎㅏ")             // 감사하
        assertEquals(listOf("감사합니다"), logic.suggestions)
        type("ㄱㅗ")                                   // 감사하고
        assertEquals(emptyList<String>(), logic.suggestions)
        type("<", "<")                                 // 감사하
        assertEquals("감사하", editor.all)
        assertEquals(listOf("감사합니다"), logic.suggestions)
        // 띄어쓰기까지 지우고 돌아오면 앞 낱말을 이어서 본다
        type("_", "<", "<")
        assertEquals("감사", editor.all)
        assertEquals("방금 띄어 쓰며 기억한 '감사하'도 함께", setOf("감사합니다", "감사하"), logic.suggestions.toSet())
    }

    @Test fun doesNotLearnWhenTurnedOffForTheField() {
        logic.learning = false
        type("ㅂㅣ", "ㅁㅣ", "ㄹ", "_")
        assertEquals(0, store.size)
        logic.suggesting = false
        store.learn("비밀번호", null, now)
        type("ㅂㅣ")
        assertEquals(emptyList<String>(), logic.suggestions)
    }

    @Test fun pickNeverDeletesTextItDidNotType() {
        store.learn("안녕하세요", null, now)
        type("ㅇㅏ", "ㄴ", "ㄴㅕ")
        // 조합이 끝난 '안'이 입력창에서 사라졌다(앱이 글을 바꿨다)
        editor.committed.setLength(0)
        editor.committed.append("다른 글 ")
        logic.pick("안녕하세요")
        assertEquals("다른 글 ", editor.all)
    }

    @Test fun readsTheWordUnderTheCursorWhenInputStarts() {
        store.learn("감사합니다", null, now)
        editor.committed.append("정말 감사")
        logic.startInput(numeric = false, latin = false)
        assertEquals(listOf("감사합니다"), logic.suggestions)
        logic.pick("감사합니다")
        assertEquals("정말 감사합니다", editor.all)
    }

    @Test fun forgetRemovesFromSuggestions() {
        store.learn("오타임", null, now)
        store.learn("오늘", null, now)
        type("ㅇㅗ")
        assertEquals(setOf("오타임", "오늘"), logic.suggestions.toSet())
        logic.forget("오타임")
        assertEquals(listOf("오늘"), logic.suggestions)
    }

    @Test fun pasteGoesThroughTheEditor() {
        editor.clipboard = "복사한 글"
        type("ㄱㅏ")
        logic.paste()
        assertEquals("가복사한 글", editor.all)
        assertEquals(1, editor.pastes)
    }

    // ── 자동 대문자 ──

    @Test fun capitalisesSentenceStartsInEnglish() {
        logic.toggleLang()
        assertEquals("빈 입력창의 첫 글자", Shift.ONCE, logic.shift)
        english("hi there")
        logic.text(".")
        logic.space()
        english("ok")
        logic.enter()
        english("yes")
        assertEquals("Hi there. Ok\nYes", editor.all)
    }

    @Test fun autoCapitalCanBeDeclinedAndDoesNotLeakIntoHangul() {
        logic.toggleLang()
        logic.shiftTap()                       // 자동 대문자를 끈다
        assertEquals(Shift.OFF, logic.shift)
        english("iphone ")
        assertEquals("iphone ", editor.all)

        val other = FakeEditor()
        val mixed = InputLogic(other)
        mixed.startInput(numeric = false, latin = false)   // 한글 자판, 빈 입력창
        mixed.jamoBegin(); mixed.jamoEnd('ㄱ', 'ㅏ')        // 한글을 치면 자동 대문자는 풀린다
        mixed.letter('a', false)
        assertEquals("가a", other.all)
    }

    @Test fun autoCapsCanBeTurnedOff() {
        logic.autoCaps = false
        logic.toggleLang()
        english("hi")
        assertEquals("hi", editor.all)
    }
}
