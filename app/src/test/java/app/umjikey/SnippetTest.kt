package app.umjikey

import app.umjikey.ime.InputLogic
import app.umjikey.secure.KeyLostException
import app.umjikey.secure.LockedException
import app.umjikey.secure.Vault
import app.umjikey.snippet.SnippetStore
import app.umjikey.suggest.WordStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.GeneralSecurityException
import java.security.InvalidKeyException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** 기기 키스토어 대신 메모리에 든 키로 같은 암호화 경로를 돈다. [unlocked]가 false면 잠금 키를 내주지 않는다. */
private class TestVault : Vault() {
    private val main: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val lockedKey: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    var unlocked = false

    override fun key(locked: Boolean): SecretKey {
        if (locked && !unlocked) throw InvalidKeyException("user not authenticated")
        return if (locked) lockedKey else main
    }

    override fun classify(e: GeneralSecurityException, locked: Boolean): Exception =
        if (locked && !unlocked) LockedException() else KeyLostException()
}

class SnippetTest {
    private val vault = TestVault()
    private val store = SnippetStore(vault)

    private fun ByteArray.contains(text: String): Boolean {
        val needle = text.toByteArray(Charsets.UTF_8)
        return (0..size - needle.size).any { i -> needle.indices.all { this[i + it] == needle[it] } }
    }

    @Test fun findsByShortcutPrefix() {
        store.put(null, "회사 메일", "메일", "me@example.com", locked = false)
        store.put(null, "집 주소", "주소", "서울시 어딘가 1-2", locked = false)
        store.put(null, "단축어 없음", "", "목록에서만 고른다", locked = false)
        assertEquals(listOf("회사 메일"), store.match("ㅁ").map { it.label })
        assertEquals(listOf("회사 메일"), store.match("메").map { it.label })
        assertEquals(listOf("회사 메일"), store.match("메일").map { it.label })
        assertEquals(emptyList<String>(), store.match("멜").map { it.label })
        assertEquals(emptyList<String>(), store.match("").map { it.label })
        assertEquals(3, store.all.size)
        assertEquals("me@example.com", store.reveal(store.match("메일").single()))
    }

    @Test fun savedFileShowsNothingReadable() {
        store.put(null, "회사 메일", "mail", "me@example.com", locked = false)
        vault.unlocked = true
        store.put(null, "은행", "bank", "hunter2-secret", locked = true)
        vault.unlocked = false
        val file = store.export()
        for (plain in listOf("회사 메일", "mail", "me@example.com", "은행", "bank", "hunter2-secret")) {
            assertFalse("파일에 '$plain'이 그대로 보이면 안 된다", file.contains(plain))
        }
        // 같은 내용을 두 번 저장해도 같은 바이트가 나오지 않는다(매번 새 난수로 잠근다)
        assertFalse(file.contentEquals(store.export()))

        val copy = SnippetStore(vault)
        copy.import(file)
        assertEquals(listOf("회사 메일", "은행"), copy.all.map { it.label })
        assertEquals("me@example.com", copy.reveal(copy.all[0]))
    }

    @Test fun lockedItemsNeedIdentityCheckToSaveAndToRead() {
        assertThrows("확인 없이는 잠금 항목을 저장하지 못한다", LockedException::class.java) {
            store.put(null, "은행", "bank", "hunter2", locked = true)
        }
        assertEquals(0, store.all.size)

        vault.unlocked = true
        val item = store.put(null, "은행", "bank", "hunter2", locked = true)
        assertEquals("hunter2", store.reveal(item))

        vault.unlocked = false
        assertThrows(LockedException::class.java) { store.reveal(item) }
        assertEquals("내용은 가려서 보여 준다", "●●●●●●", store.preview(item))
        assertFalse(item.body.contains("hunter2"))

        // 잠겨 있어도 목록 저장·불러오기와 단축어 찾기는 된다. 내용만 못 읽는다.
        val copy = SnippetStore(vault)
        copy.import(store.export())
        assertEquals(listOf("은행"), copy.match("ba").map { it.label })
        assertThrows(LockedException::class.java) { copy.reveal(copy.all.single()) }
        vault.unlocked = true
        assertEquals("hunter2", copy.reveal(copy.all.single()))
    }

    @Test fun anotherKeyOrADamagedFileCannotBeOpened() {
        store.put(null, "회사 메일", "mail", "me@example.com", locked = false)
        val file = store.export()
        assertThrows("다른 기기(다른 키)로는 열 수 없다", KeyLostException::class.java) { SnippetStore(TestVault()).import(file) }
        val damaged = file.copyOf().also { it[it.size - 3] = (it[it.size - 3] + 1).toByte() }
        assertThrows("한 글자라도 바뀐 파일은 열지 않는다", KeyLostException::class.java) { SnippetStore(vault).import(damaged) }
        assertThrows(KeyLostException::class.java) { SnippetStore(vault).import(byteArrayOf(1, 2, 3)) }
    }

    @Test fun editingKeepsOrReplacesContent() {
        val a = store.put(null, "메일", "mail", "old@example.com", locked = false)
        val renamed = store.put(a.id, "회사 메일", "m", null, locked = false)
        assertEquals("내용을 비워 두면 그대로", "old@example.com", store.reveal(renamed))
        assertEquals(1, store.all.size)
        assertThrows("잠금으로 바꿀 때는 내용을 다시 넣어야 한다", IllegalArgumentException::class.java) {
            store.put(a.id, "회사 메일", "m", null, locked = true)
        }
        vault.unlocked = true
        val locked = store.put(a.id, "회사 메일", "m", "new-secret", locked = true)
        assertEquals("new-secret", store.reveal(locked))
        store.remove(a.id)
        assertEquals(0, store.all.size)
    }

    @Test fun rejectsBadInput() {
        assertThrows(IllegalArgumentException::class.java) { store.put(null, "  ", "a", "x", false) }
        assertThrows(IllegalArgumentException::class.java) { store.put(null, "이름", "a b", "x", false) }
        assertThrows(IllegalArgumentException::class.java) { store.put(null, "이름", "a", "", false) }
        assertThrows(IllegalArgumentException::class.java) { store.put(null, "이름", "a", "x".repeat(501), false) }
        repeat(SnippetStore.MAX_ITEMS) { store.put(null, "이름$it", "", "x", false) }
        assertThrows(IllegalArgumentException::class.java) { store.put(null, "하나 더", "", "x", false) }
    }

    // ── 자판에서 ──

    private val editor = FakeEditor()
    private val words = WordStore()
    private val logic = InputLogic(editor).also { l ->
        l.words = words
        l.shortcuts = { typed -> store.match(typed).map { it.id to it.label } }
    }

    private fun jamo(c: Char, v: Char? = null) {
        logic.jamoBegin(); logic.jamoEnd(c, v)
    }

    @Test fun typingAShortcutOffersTheSnippetAndReplacesIt() {
        val mail = store.put(null, "회사 메일", "메일", "me@example.com", locked = false)
        jamo('ㅁ', 'ㅔ')
        assertEquals(listOf(mail.id to "회사 메일"), logic.shortcutHints)
        jamo('ㅇ', 'ㅣ')                         // 메이
        assertTrue(logic.insert(store.reveal(mail), replaceTyped = true))
        assertEquals("me@example.com", editor.all)
        assertEquals(emptyList<Pair<String, String>>(), logic.shortcutHints)
        logic.space()
        assertEquals("상용구 내용은 낱말로 기억하지 않는다", 0, words.size)
    }

    @Test fun shortcutsWorkWhereWordSuggestionsAreOff() {
        val pw = store.put(null, "메일", "mail", "me@example.com", locked = false)
        logic.suggesting = false                 // 비밀번호·이메일 칸
        logic.learning = false
        logic.autoCaps = false
        logic.toggleLang()
        "ma".forEach { logic.letter(it, false) }
        assertEquals(listOf(pw.id to "메일"), logic.shortcutHints)
        assertEquals(emptyList<String>(), logic.suggestions)
        logic.insert(store.reveal(pw), replaceTyped = true)
        assertEquals("me@example.com", editor.all)
    }

    @Test fun pickingFromTheListKeepsWhatWasTyped() {
        val addr = store.put(null, "주소", "", "서울시 어딘가 1-2", locked = false)
        jamo('ㅈ', 'ㅣ'); jamo('ㅂ')               // 집
        logic.text(":")
        logic.space()
        logic.insert(store.reveal(addr), replaceTyped = false)
        assertEquals("집: 서울시 어딘가 1-2", editor.all)
    }

    @Test fun neverDeletesTextItDidNotType() {
        val mail = store.put(null, "메일", "메일", "me@example.com", locked = false)
        jamo('ㅁ', 'ㅔ'); jamo('ㅇ', 'ㅣ'); jamo('ㄹ'); jamo('ㄹ', 'ㅗ')   // 메일로
        editor.committed.setLength(0)
        editor.committed.append("남의 글 ")
        assertFalse(logic.insert(store.reveal(mail), replaceTyped = true))
        assertEquals("남의 글 ", editor.all)
    }
}
