package app.umjikey.hangul

/**
 * 조합 중인 한 글자. [jong]은 받침 낱자 0~2개(ㄲ·ㅆ은 한 낱자로 취급),
 * [prev]는 지우기를 눌렀을 때 돌아갈 직전 상태.
 */
data class Compose(
    val cho: Char? = null,
    val jung: Char? = null,
    val jong: String = "",
    val prev: Compose? = null,
) {
    val isEmpty: Boolean get() = cho == null && jung == null

    val text: String
        get() = when {
            cho != null && jung != null -> Hangul.syllable(cho, jung, jong).toString()
            cho != null -> cho.toString()
            jung != null -> jung.toString()
            else -> ""
        }
}

/** 입력 한 번의 결과: 확정되어 나가는 글자와 새 조합 상태. */
data class Step(val commit: String, val state: Compose)

object Composer {
    val EMPTY = Compose()

    /** 자음만 톡 누름: 받침이 될 수 있으면 받침, 아니면 새 글자의 첫소리. */
    fun tap(s: Compose, c: Char): Step {
        val fresh = Step(s.text, Compose(cho = c))
        return when {
            s.isEmpty -> Step("", Compose(cho = c))
            s.cho == null -> fresh
            s.jung == null -> {
                val d = Hangul.double(c)
                if (s.cho == c && d != null) Step("", Compose(cho = d, prev = s)) else fresh
            }
            s.jong.isEmpty() ->
                if (Hangul.isJong(c)) Step("", s.copy(jong = c.toString(), prev = s)) else fresh
            s.jong.length == 1 -> {
                val d = Hangul.double(c)
                when {
                    // 같은 자음을 한 번 더: ㄱㄱ→ㄲ, ㅅㅅ→ㅆ 받침
                    s.jong[0] == c && d != null && Hangul.isJong(d) ->
                        Step("", s.copy(jong = d.toString(), prev = s))
                    Hangul.canJong(s.jong + c) -> Step("", s.copy(jong = s.jong + c, prev = s))
                    else -> fresh
                }
            }
            else -> fresh
        }
    }

    /**
     * 자음에서 모음 쪽으로 그음: 항상 새 글자를 시작한다(앞 글자의 받침을 가져오지 않는다).
     * 단, 같은 자음 하나만 떠 있으면 쌍자음으로 합친다(ㄱ, ㄱ→ = 까).
     */
    fun flick(s: Compose, c: Char, v: Char): Step {
        val d = Hangul.double(c)
        if (s.cho == c && s.jung == null && d != null) {
            val head = Compose(cho = d, prev = s)
            return Step("", Compose(cho = d, jung = v, prev = head))
        }
        return Step(s.text, Compose(cho = c, jung = v, prev = Compose(cho = c)))
    }

    /** 모음만 입력(모음 키): 두벌식처럼 앞 자음과 합치고, 받침이 있으면 끌어온다. */
    fun vowel(s: Compose, v: Char): Step {
        val jung = s.jung
        return when {
            s.isEmpty -> Step("", Compose(jung = v))
            jung == null -> Step("", s.copy(jung = v, prev = s))
            s.jong.isEmpty() -> {
                val merged = Hangul.combineVowel(jung, v)
                if (merged != null) Step("", s.copy(jung = merged, prev = s))
                else Step(s.text, Compose(jung = v))
            }
            else -> {
                val moved = s.jong.last()
                val left = s.copy(jong = s.jong.dropLast(1), prev = null)
                Step(left.text, Compose(cho = moved, jung = v, prev = Compose(cho = moved)))
            }
        }
    }

    /** 조합 중인 글자에서 마지막 입력을 하나 되돌린다. */
    fun backspace(s: Compose): Compose = s.prev ?: EMPTY
}
