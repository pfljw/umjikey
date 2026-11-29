package app.umjikey.keyboard

import app.umjikey.ime.Mode
import app.umjikey.settings.WidePreset

enum class Kind { CONSONANT, VOWEL, LETTER, FLICK, SPACE, BACKSPACE, ENTER, SHIFT, LANG, SYM, IME, SPACER }

/**
 * 키 하나. [label]은 톡 눌렀을 때 나오는 글자이고,
 * FLICK 키는 네 방향으로 그으면 [left]/[up]/[right]/[down]이 나온다.
 */
data class Key(
    val kind: Kind,
    val label: String = "",
    val weight: Float = 1f,
    val left: String? = null,
    val up: String? = null,
    val right: String? = null,
    val down: String? = null,
)

enum class Align { LEFT, CENTER, RIGHT, FILL }

/**
 * 자판 한 덩어리. [cols]는 기준 키 너비로 잰 덩어리 너비이고,
 * 각 줄의 키들은 weight 비율대로 그 너비를 나눠 갖는다.
 */
class Block(val align: Align, val cols: Float, val rows: List<List<Key>>)

class Arrangement(val blocks: List<Block>)

/**
 * 자판 배열 모음. 모든 덩어리는 다섯 줄이다.
 *
 * 한글 자음은 두벌식 자리 그대로(ㅂㅈㄷㄱㅅ / ㅁㄴㅇㄹㅎ / ㅋㅌㅊㅍ)이고 쌍자음은 바로 윗줄에 있다.
 * 좌우로 나눌 때는 ㅂㅈ·ㅁㄴ·ㅋㅌ | ㄷㄱㅅ·ㅇㄹㅎ·ㅊㅍ으로 자른다.
 *
 * 펼친 화면의 배치는 "무엇을 함께 띄우느냐"로 나뉘고([WidePreset]),
 * 각 배치의 변형은 "어디에 두느냐"만 다르다: 양쪽으로 나눔 / 가운데 / 한쪽 끝.
 */
object Layouts {
    const val ROWS = 5
    private const val CENTER_WIDEN = 1.7f

    private fun consonants(s: String) = s.map { Key(Kind.CONSONANT, it.toString()) }
    private fun letters(s: String) = s.map { Key(Kind.LETTER, it.toString()) }
    private fun chars(s: String) = s.map { Key(Kind.FLICK, it.toString()) }
    private fun spacer(w: Float) = Key(Kind.SPACER, weight = w)
    private fun space(w: Float, label: String = "") = Key(Kind.SPACE, label, w)
    private fun List<Key>.wide(w: Float) = map { it.copy(weight = w) }

    private const val SHIFTED = "!@#$%^&*()"
    private fun digits(s: String) = s.map { d ->
        Key(Kind.FLICK, d.toString(), up = SHIFTED[if (d == '0') 9 else d - '1'].toString())
    }

    private val punct = Key(Kind.FLICK, ".", left = ",", up = "?", right = "!", down = "~")
    private val symAt = Key(Kind.FLICK, "@", left = "#", up = "&", right = "_", down = "₩")
    private val symMinus = Key(Kind.FLICK, "-", left = "+", up = "*", right = "/", down = "=")
    private val symOpen = Key(Kind.FLICK, "(", left = "[", up = "{", right = "<", down = "`")
    private val symClose = Key(Kind.FLICK, ")", left = "]", up = "}", right = ">", down = "|")
    private val symQuote = Key(Kind.FLICK, "'", left = "\"", up = ":", right = ";", down = "\\")
    private val symAsk = Key(Kind.FLICK, "?", left = "!", up = "~", right = "^", down = "%")

    private val lang = Key(Kind.LANG, "한/영")
    private val symKey = Key(Kind.SYM, "!#1")
    private val ime = Key(Kind.IME)
    private val del = Key(Kind.BACKSPACE)
    private val enter = Key(Kind.ENTER)
    private val vowel = Key(Kind.VOWEL, "모음")

    /** 기능 열: 위에서부터 키보드 바꾸기, 지우기, 문장부호, 줄바꿈. */
    private val functionKeys = listOf(ime, del, punct, enter)

    // ── 줄 묶음 ─────────────────────────────────────────────

    /** 한글 한 벌. [fn]이면 오른쪽에 기능 열이 붙는다. [bottom]은 맨 아랫줄. */
    private fun hangulRows(fn: Boolean, bottom: List<Key>): List<List<Key>> {
        val rows = listOf(
            consonants("ㅃㅉㄸㄲㅆ"),
            consonants("ㅂㅈㄷㄱㅅ"),
            consonants("ㅁㄴㅇㄹㅎ"),
            consonants("ㅋㅌㅊㅍ") + vowel,
        )
        return rows.mapIndexed { i, row -> if (fn) row + functionKeys[i] else row } + listOf(bottom)
    }

    /** 영문 한 벌(숫자 줄 포함, 한 줄에 열 칸). [bottom]은 맨 아랫줄(합계 10). */
    private fun englishRows(bottom: List<Key>) = listOf(
        digits("1234567890"),
        letters("qwertyuiop"),
        listOf(spacer(0.5f)) + letters("asdfghjkl") + spacer(0.5f),
        listOf(Key(Kind.SHIFT, weight = 1.5f)) + letters("zxcvbnm") + del.copy(weight = 1.5f),
        bottom,
    )

    /** 숫자 3열 + 기호 2열, 네 줄. 기호 키는 네 방향으로 그어 다섯 가지를 낸다. */
    private fun numberRows(): List<List<Key>> = listOf(
        digits("123") + symAt + symMinus,
        digits("456") + symOpen + symClose,
        digits("789") + symQuote + symAsk,
        chars(",") + digits("0") + chars(".:/"),
    )

    private val comma = Key(Kind.FLICK, ",", up = "'", down = "-")
    private val period = Key(Kind.FLICK, ".", left = ",", up = "?", right = "!", down = "@")

    /** 영문 아랫줄: 한/영으로 오가며 쓸 때. */
    private fun englishBottomSwitching(sym: Boolean) =
        (if (sym) listOf(symKey.copy(weight = 1.5f)) else emptyList()) + listOf(
            lang.copy(weight = 1.5f), comma, space(if (sym) 3.5f else 5f, "English"), period,
            enter.copy(weight = 1.5f),
        )

    /** 영문 아랫줄: 한글과 나란히 늘 떠 있을 때. 한/영 대신 기호 키를 둔다. */
    private fun englishBottomSymbols() =
        listOf(symAt, symMinus, symOpen, symClose, space(3f, "English"), symQuote, symAsk, enter)

    // ── 덩어리 ──────────────────────────────────────────────

    private fun hangul(align: Align, cols: Float, bottom: List<Key>) = Block(align, cols, hangulRows(true, bottom))

    private fun hangulSwitching(align: Align, cols: Float) =
        hangul(align, cols, listOf(lang, space(5f, "한국어")))

    /** 나눈 한글의 왼쪽: ㅂㅈ·ㅁㄴ·ㅋㅌ 두 열. */
    private fun hangulLeft(cols: Float, langKey: Boolean) = Block(
        Align.LEFT, cols,
        listOf(
            consonants("ㅃㅉ"),
            consonants("ㅂㅈ"),
            consonants("ㅁㄴ"),
            consonants("ㅋㅌ"),
            if (langKey) listOf(lang, space(1f)) else listOf(space(2f)),
        ),
    )

    /** 나눈 한글의 오른쪽: ㄷㄱㅅ·ㅇㄹㅎ·ㅊㅍ 세 열 + 기능 열. */
    private fun hangulRight(cols: Float) = Block(
        Align.RIGHT, cols,
        listOf(
            consonants("ㄸㄲㅆ") + ime,
            consonants("ㄷㄱㅅ") + del,
            consonants("ㅇㄹㅎ") + punct,
            consonants("ㅊㅍ") + vowel + enter,
            listOf(space(4f)),
        ),
    )

    private fun english(align: Align, cols: Float, bottom: List<Key>) = Block(align, cols, englishRows(bottom))

    /** 나눈 영문의 왼쪽 반. [top]은 맨 윗줄 다섯 칸. */
    private fun englishLeft(cols: Float, top: List<Key>, bottom: List<Key>) = Block(
        Align.LEFT, cols,
        listOf(top, letters("qwert"), letters("asdfg"), listOf(Key(Kind.SHIFT)) + letters("zxcv"), bottom),
    )

    /**
     * 나눈 영문의 오른쪽 반 + 맨 오른쪽 기능 열. [top]은 맨 윗줄 다섯 칸,
     * [extras]는 l 옆 한 칸과 m 옆 두 칸, [letter]는 글자 키 너비(기능 열은 1).
     */
    private fun englishRight(cols: Float, top: List<Key>, extras: List<Key>, letter: Float) = Block(
        Align.RIGHT, cols,
        listOf(
            top.wide(letter) + ime,
            letters("yuiop").wide(letter) + del,
            (letters("hjkl") + extras[0]).wide(letter) + punct,
            (letters("bnm") + extras[1] + extras[2]).wide(letter) + enter,
            listOf(space(1f)),
        ),
    )

    /** 한글 반쪽 사이에 두는 영문 + 숫자 줄 + 기호 줄. */
    private fun englishBetween() = Block(
        Align.CENTER, 8f,
        listOf(
            digits("1234567890"),
            letters("qwertyuiop"),
            listOf(spacer(0.5f)) + letters("asdfghjkl") + spacer(0.5f),
            listOf(Key(Kind.SHIFT, weight = 1.5f)) + letters("zxcvbnm") + symQuote.copy(weight = 1.5f),
            listOf(symAt, symMinus, symOpen, symClose, symAsk),
        ),
    )

    /** 숫자 + 기호 한 덩어리(5열). */
    private fun numbersAndSymbols(align: Align) =
        Block(align, 5f, numberRows() + listOf(listOf(space(3f), del.copy(weight = 2f))))

    private fun numbers(align: Align) = Block(
        align, 3f,
        listOf(
            digits("123"), digits("456"), digits("789"),
            chars(",") + digits("0") + chars("."),
            listOf(space(2f), del),
        ),
    )

    private fun symbols(align: Align) = Block(
        align, 3f,
        listOf(
            listOf(symAt, symMinus, symQuote),
            listOf(symOpen, symClose, symAsk),
            chars("!~^"),
            chars(":/;"),
            listOf(space(3f)),
        ),
    )

    /** 숫자와 기호를 양 끝에 나눠 둔다. */
    private fun flanked(center: Block, numbersLeft: Boolean) = Arrangement(
        listOf(
            if (numbersLeft) numbers(Align.LEFT) else symbols(Align.LEFT),
            center,
            if (numbersLeft) symbols(Align.RIGHT) else numbers(Align.RIGHT),
        ),
    )

    /** 커버 화면과 같은 한 벌(한글/영문/기호를 바꿔 가며 쓴다). */
    private fun pad(align: Align, mode: Mode, lastLang: Mode, widen: Float = 1f): Block = when (mode) {
        Mode.KO -> hangul(align, 6f * widen, listOf(symKey, lang, space(4f, "한국어")))
        Mode.EN -> english(align, 7f * widen, englishBottomSwitching(true))
        Mode.SYM -> {
            val back = Key(Kind.SYM, if (lastLang == Mode.EN) "abc" else "가")
            val rows = numberRows().mapIndexed { i, row -> row + functionKeys[i] }
            Block(align, 6f * widen, rows + listOf(listOf(back, lang, space(4f))))
        }
    }

    // ── 배치 ────────────────────────────────────────────────

    /** 좁은 화면(커버 화면): 한 벌이 화면 폭을 채운다. */
    fun narrow(mode: Mode, lastLang: Mode) = Arrangement(listOf(pad(Align.FILL, mode, lastLang)))

    /** 넓은 화면(펼친 화면). [variant]는 [WidePreset.variants]의 순번. */
    fun wide(preset: WidePreset, variant: Int, mode: Mode, lastLang: Mode): Arrangement {
        // 숫자·기호가 늘 보이는 배치에는 기호 자판이 따로 없다.
        val language = if (mode == Mode.SYM) lastLang else mode
        return when (preset) {
            WidePreset.KO_NUM -> koNum(variant, language == Mode.EN)
            WidePreset.KO_EN -> koEn(variant)
            // 0: 양쪽·가운데 숫자, 1: 양쪽·가운데 영문, 2: 오른쪽만, 3: 왼쪽만, 4: 가운데만
            WidePreset.ONE -> when (variant) {
                0 -> if (language == Mode.EN) twoEnglish() else twoHangul()
                1 -> twoHangulAroundEnglish()
                else -> {
                    val align = when (variant) { 3 -> Align.LEFT; 4 -> Align.CENTER; else -> Align.RIGHT }
                    // 가운데에 둘 때는 양쪽 엄지가 닿도록 좌우로 넓힌다(한글 키 하나가 기준의 1.7배쯤).
                    Arrangement(listOf(pad(align, mode, lastLang, if (variant == 4) CENTER_WIDEN else 1f)))
                }
            }
        }
    }

    /**
     * 문자(한글, 한/영을 누르면 그 자리에 영문) + 숫자·기호.
     * 0: 문자 양쪽·숫자 가운데, 1: 문자 가운데·숫자 왼쪽, 2: 문자 가운데·숫자 오른쪽,
     * 3: 문자 오른쪽·숫자 왼쪽, 4: 문자 왼쪽·숫자 오른쪽
     */
    private fun koNum(variant: Int, english: Boolean): Arrangement {
        if (variant == 0) {
            return if (english) {
                Arrangement(
                    listOf(
                        englishLeft(5f, chars("~\"-_@"), listOf(lang.copy(weight = 1.5f), space(3.5f, "English"))),
                        numbersAndSymbols(Align.CENTER),
                        englishRight(6f, chars("():;!"), chars("',?"), 1f),
                    ),
                )
            } else {
                Arrangement(listOf(hangulLeft(2.4f, true), numbersAndSymbols(Align.CENTER), hangulRight(4.6f)))
            }
        }
        // 한 벌짜리는 양손으로 치기 좋게 기준보다 넓게(여덟 칸) 잡는다. 영문도 같은 자리, 같은 너비.
        fun lettersPad(align: Align) =
            if (english) english(align, 8f, englishBottomSwitching(false)) else hangulSwitching(align, 8f)
        return when (variant) {
            1 -> flanked(lettersPad(Align.CENTER), numbersLeft = true)
            2 -> flanked(lettersPad(Align.CENTER), numbersLeft = false)
            3 -> Arrangement(listOf(numbersAndSymbols(Align.LEFT), lettersPad(Align.RIGHT)))
            else -> Arrangement(listOf(lettersPad(Align.LEFT), numbersAndSymbols(Align.RIGHT)))
        }
    }

    /**
     * 한글 + 영문을 함께 띄운다. 숫자 줄과 기호 키가 붙어 있어 자판을 바꿀 일이 없다.
     * 0: 한글 양쪽·영문 가운데, 1: 한글 가운데·영문 양쪽, 2: 한글 오른쪽·영문 왼쪽, 3: 한글 왼쪽·영문 오른쪽
     */
    private fun koEn(variant: Int): Arrangement = when (variant) {
        1 -> Arrangement(
            listOf(
                // 영문 글자는 기준의 0.8배, 가운데 한글은 1.2배 너비. 지우기·줄바꿈은 맨 오른쪽 끝.
                englishLeft(4f, digits("12345"), listOf(space(1f))),
                Block(Align.CENTER, 6f, hangulRows(false, listOf(symAt, symOpen, symClose, space(2f, "한국어")))),
                englishRight(5f, digits("67890"), listOf(symQuote, symMinus, symAsk), 0.8f),
            ),
        )
        2 -> Arrangement(
            listOf(english(Align.LEFT, 8f, englishBottomSymbols()), hangul(Align.RIGHT, 6f, listOf(space(6f, "한국어")))),
        )
        3 -> Arrangement(
            listOf(hangul(Align.LEFT, 6f, listOf(space(6f, "한국어"))), english(Align.RIGHT, 8f, englishBottomSymbols())),
        )
        else -> Arrangement(listOf(hangulLeft(2f, false), englishBetween(), hangulRight(4f)))
    }

    /** 같은 한글 자판을 양쪽에 한 벌씩, 가운데에 숫자·기호. */
    private fun twoHangul() = Arrangement(
        listOf(
            Block(Align.LEFT, 5f, hangulRows(false, listOf(lang, space(4f)))),
            numbersAndSymbols(Align.CENTER),
            hangulSwitching(Align.RIGHT, 6f),
        ),
    )

    /**
     * 같은 한글 자판을 양쪽에 한 벌씩, 가운데에 영문 + 숫자 줄 + 기호 줄. 자판을 바꿀 일이 없다.
     * 기능 열(키보드 바꾸기·지우기·문장부호·줄바꿈)은 맨 오른쪽 끝, 스페이스는 양쪽 한글 자판 아래.
     */
    private fun twoHangulAroundEnglish() = Arrangement(
        listOf(
            Block(Align.LEFT, 5f, hangulRows(false, listOf(space(5f)))),
            englishBetween(),
            hangul(Align.RIGHT, 6f, listOf(space(6f))),
        ),
    )

    /** 같은 영문 자판을 양쪽에 한 벌씩. 두 벌의 아랫줄 기호 키를 달리해 기호를 모두 담는다. */
    private fun twoEnglish(): Arrangement {
        fun bottom(a: Key, b: Key, c: Key) =
            listOf(lang.copy(weight = 1.5f), a, b, space(3f, "English"), c, punct, enter.copy(weight = 1.5f))
        return Arrangement(
            listOf(
                english(Align.LEFT, 7f, bottom(symAt, symMinus, symQuote)),
                english(Align.RIGHT, 7f, bottom(symOpen, symClose, symAsk)),
            ),
        )
    }
}
