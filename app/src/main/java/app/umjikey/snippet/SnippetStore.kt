package app.umjikey.snippet

import app.umjikey.hangul.Hangul
import app.umjikey.secure.Vault
import app.umjikey.suggest.WordStore
import java.util.Base64

/**
 * 상용구 하나. [shortcut](단축어)을 치면 제안으로 뜨고, 누르면 내용이 통째로 들어간다.
 * [locked]인 항목(암호 등)은 내용이 잠금 키로 한 번 더 암호화되어 있어, 본인 확인 없이는 앱도 읽지 못한다.
 */
class Snippet internal constructor(
    val id: String,
    val label: String,
    val shortcut: String,
    val locked: Boolean,
    /** 잠금 항목이면 잠금 키로 암호화한 내용, 아니면 내용 그대로(UTF-8). 파일에 쓸 때는 전체를 다시 암호화한다. */
    internal val body: ByteArray,
)

class SnippetStore(private val vault: Vault) {
    private val items = ArrayList<Snippet>()

    val all: List<Snippet> get() = synchronized(this) { items.toList() }

    fun find(id: String): Snippet? = synchronized(this) { items.firstOrNull { it.id == id } }

    /**
     * 새로 넣거나([id]가 null) 고친다. [text]가 null이면 내용은 그대로 둔다(잠금 여부를 바꿀 때는 내용이 꼭 있어야 한다).
     * 잠금 항목을 저장하려면 본인 확인이 되어 있어야 하고, 아니면 LockedException이 난다.
     */
    fun put(id: String?, label: String, shortcut: String, text: String?, locked: Boolean): Snippet = synchronized(this) {
        val name = label.trim().take(MAX_LABEL)
        val key = shortcut.trim().take(MAX_SHORTCUT)
        require(name.isNotEmpty()) { "이름을 적어 주세요" }
        require(key.all(WordStore::isWordChar)) { "단축어에는 글자와 숫자만 쓸 수 있습니다" }
        val old = id?.let { wanted -> items.firstOrNull { it.id == wanted } }
        val body = when {
            text != null -> {
                require(text.isNotEmpty()) { "내용을 적어 주세요" }
                require(text.length <= MAX_TEXT) { "내용은 ${MAX_TEXT}자까지 넣을 수 있습니다" }
                val bytes = text.toByteArray(Charsets.UTF_8)
                if (locked) vault.seal(bytes, locked = true) else bytes
            }
            old != null && old.locked == locked -> old.body
            else -> throw IllegalArgumentException("내용을 적어 주세요")
        }
        val item = Snippet(old?.id ?: newId(), name, key, locked, body)
        if (old != null) {
            items[items.indexOf(old)] = item
        } else {
            require(items.size < MAX_ITEMS) { "상용구는 ${MAX_ITEMS}개까지 넣을 수 있습니다" }
            items.add(item)
        }
        item
    }

    fun remove(id: String) = synchronized(this) { items.removeAll { it.id == id } }

    /** 내용을 꺼낸다. 잠금 항목은 본인 확인 직후가 아니면 LockedException이 난다. */
    fun reveal(item: Snippet): String =
        String(if (item.locked) vault.open(item.body, locked = true) else item.body, Charsets.UTF_8)

    /** 화면에 보여 줄 내용. 잠금 항목은 가린다. */
    fun preview(item: Snippet): String = if (item.locked) "●●●●●●" else reveal(item)

    /** 치고 있는 [typed]로 시작하는 단축어를 가진 상용구(낱자 단위로 비교: 메 → 메일). */
    fun match(typed: String): List<Snippet> = synchronized(this) {
        if (typed.isEmpty()) return@synchronized emptyList()
        val key = Hangul.jamoKey(typed)
        items.filter { it.shortcut.isNotEmpty() && Hangul.jamoKey(it.shortcut).startsWith(key) }
    }

    private fun newId(): String {
        var n = items.size + 1
        while (items.any { it.id == "s$n" }) n++
        return "s$n"
    }

    // ── 파일로 옮기기: 줄마다 한 항목, 전체를 보통 키로 암호화한다 ──

    fun export(): ByteArray = synchronized(this) {
        val enc = Base64.getEncoder()
        fun b64(s: String) = enc.encodeToString(s.toByteArray(Charsets.UTF_8))
        val text = items.joinToString("\n") {
            listOf(it.id, b64(it.label), b64(it.shortcut), if (it.locked) "1" else "0", enc.encodeToString(it.body))
                .joinToString("\t")
        }
        vault.seal(text.toByteArray(Charsets.UTF_8), locked = false)
    }

    fun import(sealed: ByteArray) = synchronized(this) {
        val dec = Base64.getDecoder()
        val text = String(vault.open(sealed, locked = false), Charsets.UTF_8)
        items.clear()
        for (line in text.lineSequence()) {
            val f = line.split('\t')
            if (f.size != 5) continue
            runCatching {
                items.add(
                    Snippet(
                        f[0], String(dec.decode(f[1]), Charsets.UTF_8), String(dec.decode(f[2]), Charsets.UTF_8),
                        f[3] == "1", dec.decode(f[4]),
                    ),
                )
            }
        }
    }

    companion object {
        const val MAX_ITEMS = 50
        const val MAX_LABEL = 20
        const val MAX_SHORTCUT = 12
        const val MAX_TEXT = 500
    }
}
