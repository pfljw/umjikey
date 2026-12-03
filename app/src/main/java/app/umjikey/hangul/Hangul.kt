package app.umjikey.hangul

/** 한글 자모 표와 음절 합성. 모든 자모는 호환 자모(U+3131~)로 다룬다. */
object Hangul {
    const val CHO = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
    const val JUNG = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"

    /** 0번은 받침 없음. */
    private const val JONG = "\u0000ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"

    private val JONG_PAIRS = mapOf(
        "ㄱㅅ" to 'ㄳ', "ㄴㅈ" to 'ㄵ', "ㄴㅎ" to 'ㄶ', "ㄹㄱ" to 'ㄺ', "ㄹㅁ" to 'ㄻ', "ㄹㅂ" to 'ㄼ',
        "ㄹㅅ" to 'ㄽ', "ㄹㅌ" to 'ㄾ', "ㄹㅍ" to 'ㄿ', "ㄹㅎ" to 'ㅀ', "ㅂㅅ" to 'ㅄ',
    )

    private val VOWEL_PAIRS = mapOf(
        "ㅗㅏ" to 'ㅘ', "ㅗㅐ" to 'ㅙ', "ㅗㅣ" to 'ㅚ', "ㅜㅓ" to 'ㅝ', "ㅜㅔ" to 'ㅞ', "ㅜㅣ" to 'ㅟ',
        "ㅡㅣ" to 'ㅢ', "ㅏㅣ" to 'ㅐ', "ㅓㅣ" to 'ㅔ', "ㅑㅣ" to 'ㅒ', "ㅕㅣ" to 'ㅖ', "ㅘㅣ" to 'ㅙ',
        "ㅝㅣ" to 'ㅞ',
    )

    private val DOUBLES = mapOf('ㄱ' to 'ㄲ', 'ㄷ' to 'ㄸ', 'ㅂ' to 'ㅃ', 'ㅅ' to 'ㅆ', 'ㅈ' to 'ㅉ')

    /** 쌍자음이 있으면 돌려준다. */
    fun double(c: Char): Char? = DOUBLES[c]

    fun isJong(c: Char): Boolean = c != '\u0000' && JONG.indexOf(c) > 0

    fun combineVowel(a: Char, b: Char): Char? = VOWEL_PAIRS["$a$b"]

    /** 받침 낱자 1~2개가 한 받침으로 묶이는지. */
    fun canJong(units: String): Boolean = when (units.length) {
        1 -> isJong(units[0])
        2 -> JONG_PAIRS.containsKey(units)
        else -> false
    }

    private fun jongIndex(units: String): Int = when (units.length) {
        0 -> 0
        1 -> JONG.indexOf(units[0]).coerceAtLeast(0)
        else -> JONG_PAIRS[units]?.let { JONG.indexOf(it) } ?: 0
    }

    private val JONG_SPLIT = JONG_PAIRS.entries.associate { (pair, whole) -> whole to pair }

    /**
     * 글자를 낱자 순서로 푼다(안녕 → ㅇㅏㄴㄴㅕㅇ). 겹받침은 두 낱자로 나누고, 영문은 소문자로 맞춘다.
     * 조합 중인 글자(가, 간)가 끝난 낱말(가나, 간식)의 앞부분과 맞는지 볼 때 쓴다.
     */
    fun jamoKey(text: String): String {
        val out = StringBuilder(text.length * 3)
        for (ch in text) {
            val code = ch.code - 0xAC00
            if (code in 0 until 11172) {
                out.append(CHO[code / 588]).append(JUNG[code % 588 / 28])
                val jong = code % 28
                if (jong > 0) out.append(JONG_SPLIT[JONG[jong]] ?: JONG[jong].toString())
            } else {
                out.append(JONG_SPLIT[ch] ?: ch.lowercaseChar().toString())
            }
        }
        return out.toString()
    }

    fun syllable(cho: Char, jung: Char, jong: String = ""): Char {
        val c = CHO.indexOf(cho)
        val v = JUNG.indexOf(jung)
        require(c >= 0 && v >= 0) { "not a syllable: $cho $jung" }
        return (0xAC00 + (c * 21 + v) * 28 + jongIndex(jong)).toChar()
    }
}
