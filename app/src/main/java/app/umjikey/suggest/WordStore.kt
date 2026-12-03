package app.umjikey.suggest

import app.umjikey.hangul.Hangul
import kotlin.math.pow

/**
 * 입력했던 낱말을 기억해 두었다가 다시 입력할 때 제안한다.
 * 기기 안에서만 쓰는 순수한 자료 구조이고, 파일로 옮기는 일은 [WordFile]이 맡는다.
 *
 * - 완성: 지금 치고 있는 앞부분과 낱자 단위로 앞이 같은 낱말 (가 → 가나, 간식)
 * - 다음 낱말: 방금 친 낱말 뒤에 이어서 쳤던 낱말
 */
class WordStore(private val maxWords: Int = 4000, private val maxFollowers: Int = 8) {
    private class Entry(var count: Int, var last: Long, val key: String)

    private val words = HashMap<String, Entry>()
    private val followers = HashMap<String, HashMap<String, Int>>()

    /** 저장한 뒤로 바뀐 것이 있는지. */
    var dirty = false
        private set

    val size: Int get() = synchronized(this) { words.size }

    /** [word]를 한 번 쓴 것으로 적는다. [previous]가 있으면 그 뒤에 온 낱말로도 적는다. */
    fun learn(word: String, previous: String?, now: Long) = synchronized(this) {
        if (!isWord(word)) return@synchronized
        val entry = words[word]
        if (entry != null) {
            entry.count++
            entry.last = now
        } else {
            words[word] = Entry(1, now, Hangul.jamoKey(word))
            if (words.size > maxWords + maxWords / 10) trim(now)
        }
        if (previous != null && isToken(previous)) {
            val next = followers.getOrPut(previous) { HashMap() }
            next[word] = (next[word] ?: 0) + 1
            if (next.size > maxFollowers * 2) {
                val keep = next.entries.sortedByDescending { it.value }.take(maxFollowers).map { it.key }.toSet()
                next.keys.retainAll(keep)
            }
        }
        dirty = true
    }

    /** [prefix]로 시작하는 낱말을 자주·최근에 쓴 순서로. [prefix]와 똑같은 낱말은 뺀다. */
    fun complete(prefix: String, limit: Int, now: Long): List<String> = synchronized(this) {
        if (prefix.isEmpty()) return@synchronized emptyList()
        val key = Hangul.jamoKey(prefix)
        words.entries.asSequence()
            .filter { it.value.key.length > key.length && it.value.key.startsWith(key) && it.key != prefix }
            .sortedByDescending { score(it.value, now) }
            .take(limit)
            .map { it.key }
            .toList()
    }

    /** [previous] 뒤에 이어서 쳤던 낱말을 자주 친 순서로. */
    fun following(previous: String, limit: Int): List<String> = synchronized(this) {
        followers[previous].orEmpty().entries
            .filter { words.containsKey(it.key) }
            .sortedByDescending { it.value }
            .take(limit)
            .map { it.key }
    }

    fun forget(word: String) = synchronized(this) {
        if (words.remove(word) != null) dirty = true
        followers.remove(word)
        followers.values.forEach { it.remove(word) }
    }

    fun clear() = synchronized(this) {
        words.clear()
        followers.clear()
        dirty = true
    }

    // 60일마다 절반으로 줄어드는 가중치: 예전에 자주 쓴 낱말보다 요즘 쓰는 낱말이 앞에 온다.
    private fun score(e: Entry, now: Long): Double =
        e.count * 0.5.pow((now - e.last).coerceAtLeast(0L) / HALF_LIFE_MS)

    private fun trim(now: Long) {
        val drop = words.entries.sortedBy { score(it.value, now) }.take(words.size - maxWords).map { it.key }
        drop.forEach { words.remove(it) }
        followers.keys.retainAll(words.keys)
        followers.values.forEach { it.keys.retainAll(words.keys) }
    }

    // ── 파일로 옮기기 ───────────────────────────────────────
    // 한 줄에 하나: "W<탭>낱말<탭>횟수<탭>마지막으로 쓴 때" 또는 "N<탭>앞 낱말<탭>뒤 낱말<탭>횟수"

    fun serialize(): String = synchronized(this) {
        val out = StringBuilder()
        for ((word, e) in words) out.append("W\t").append(word).append('\t').append(e.count).append('\t').append(e.last).append('\n')
        for ((prev, next) in followers) for ((word, n) in next) {
            out.append("N\t").append(prev).append('\t').append(word).append('\t').append(n).append('\n')
        }
        dirty = false
        out.toString()
    }

    fun load(text: String) = synchronized(this) {
        words.clear()
        followers.clear()
        for (line in text.lineSequence()) {
            val f = line.split('\t')
            if (f.size != 4) continue
            when (f[0]) {
                "W" -> {
                    val count = f[2].toIntOrNull() ?: continue
                    val last = f[3].toLongOrNull() ?: continue
                    if (isWord(f[1])) words[f[1]] = Entry(count, last, Hangul.jamoKey(f[1]))
                }
                "N" -> {
                    val count = f[3].toIntOrNull() ?: continue
                    followers.getOrPut(f[1]) { HashMap() }[f[2]] = count
                }
            }
        }
        dirty = false
    }

    companion object {
        private const val HALF_LIFE_MS = 60.0 * 24 * 60 * 60 * 1000
        const val MAX_LENGTH = 30

        /** 낱말을 이루는 글자: 한글·영문 같은 글자와 숫자, 그리고 영문 낱말 속의 작은따옴표. */
        fun isWordChar(c: Char): Boolean = c.isLetterOrDigit() || c == '\''

        /** 낱말 꼴인지: 글자가 하나는 들어 있어야 한다(숫자만은 낱말로 보지 않는다). '잘', '더' 같은 한 글자도 된다. */
        fun isToken(s: String): Boolean =
            s.length in 1..MAX_LENGTH && s.all(::isWordChar) && s.any { it.isLetter() }

        /** 기억해서 제안할 만한 낱말인지: 두 글자 이상(한 글자는 완성해 줄 것이 없다). */
        fun isWord(s: String): Boolean = s.length >= 2 && isToken(s)
    }
}
