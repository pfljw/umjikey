package app.umjikey.ime

import android.content.ClipboardManager
import android.content.Intent
import android.content.SharedPreferences
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import app.umjikey.keyboard.KeyboardView
import app.umjikey.settings.PrefsStore
import app.umjikey.secure.KeyLostException
import app.umjikey.secure.LockedException
import app.umjikey.secure.UnavailableException
import app.umjikey.secure.UnlockActivity
import app.umjikey.settings.SettingsActivity
import app.umjikey.snippet.Snippet
import app.umjikey.snippet.SnippetFile
import app.umjikey.suggest.WordFile
import kotlin.math.abs

class UmjiImeService : InputMethodService(), Editor,
    SharedPreferences.OnSharedPreferenceChangeListener {

    private lateinit var logic: InputLogic
    private var keyboard: KeyboardView? = null

    /** 자판이 마지막으로 입력창을 고친 때. 그 뒤 한참 지나 커서가 움직였으면 사용자가 옮긴 것이다. */
    private var lastOwnEdit = 0L

    /** 마지막으로 무언가 복사된 때(자판이 떠 있는 동안에만 안다). */
    private var copiedAt = 0L
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        copiedAt = SystemClock.uptimeMillis()
        updatePaste()
    }

    /** 지금 입력창이 비밀번호 칸인지. */
    private var passwordField = false

    /** 본인 확인을 받으러 간 사이에 기억해 두는, 넣으려던 잠금 항목과 그때의 입력창. */
    private class Pending(val id: String, val replaceTyped: Boolean, val field: String, val at: Long)
    private var pending: Pending? = null

    override fun onCreate() {
        super.onCreate()
        logic = InputLogic(this)
        logic.words = WordFile.store(this)
        logic.onStateChanged = { keyboard?.refresh() }
        logic.onSuggestions = { keyboard?.suggestions = it }
        logic.shortcuts = { typed -> SnippetFile.store(this).match(typed).map(::chip) }
        logic.onShortcuts = { keyboard?.shortcutHints = it }
        PrefsStore.sp(this).registerOnSharedPreferenceChangeListener(this)
        getSystemService(ClipboardManager::class.java)?.addPrimaryClipChangedListener(clipListener)
    }

    override fun onDestroy() {
        getSystemService(ClipboardManager::class.java)?.removePrimaryClipChangedListener(clipListener)
        PrefsStore.sp(this).unregisterOnSharedPreferenceChangeListener(this)
        WordFile.saveIfDirty(this)
        super.onDestroy()
    }

    /**
     * 방금(5분 안에) 복사한 글이 있으면 붙여넣기 단추를 낸다. 내용은 읽지 않고 글인지 여부만 본다.
     */
    private fun updatePaste() {
        val clipboard = getSystemService(ClipboardManager::class.java)
        val fresh = copiedAt != 0L && SystemClock.uptimeMillis() - copiedAt < PASTE_OFFER_MS
        keyboard?.pasteAvailable = fresh && clipboard?.hasPrimaryClip() == true &&
            clipboard.primaryClipDescription?.hasMimeType("text/*") == true
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        keyboard?.suggestions = logic.suggestions
        keyboard?.shortcutHints = logic.shortcutHints
        keyboard?.snippets = SnippetFile.store(this).all.map(::chip)
        updatePaste()
        resumePending()
    }

    // ── 상용구 ──────────────────────────────────────────────

    /** 자판에 보일 (id, 이름). 내용은 넘기지 않는다. */
    private fun chip(item: Snippet): Pair<String, String> = item.id to (if (item.locked) "🔒 " else "") + item.label

    /** 입력창을 구별하는 값: 본인 확인을 받고 돌아왔을 때 같은 칸인지 확인하는 데 쓴다. */
    private fun fieldKey(): String =
        currentInputEditorInfo?.let { "${it.packageName}:${it.fieldId}:${it.inputType}" } ?: ""

    private fun insertSnippet(id: String, replaceTyped: Boolean) {
        val store = SnippetFile.store(this)
        val item = store.find(id) ?: return
        if (item.locked && PrefsStore.load(this).lockedOnlyInPasswordFields && !passwordField) {
            // 암호를 대화창이나 검색창에 잘못 넣는 일을 막는다.
            toast("잠금 항목은 비밀번호 칸에서만 넣을 수 있습니다 (설정에서 바꿀 수 있음)")
            return
        }
        try {
            if (!logic.insert(store.reveal(item), replaceTyped)) toast("입력창이 바뀌어 넣지 않았습니다. 다시 눌러 주세요")
        } catch (e: LockedException) {
            pending = Pending(id, replaceTyped, fieldKey(), SystemClock.elapsedRealtime())
            startActivity(Intent(this, UnlockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: UnavailableException) {
            toast(e.message ?: "이 기기에서는 잠금 항목을 쓸 수 없습니다")
        } catch (e: KeyLostException) {
            toast("이 잠금 항목은 더 열 수 없습니다. 상용구에서 다시 넣어 주세요")
        }
    }

    /** 본인 확인을 받고 같은 입력창으로 돌아왔으면 넣으려던 잠금 항목을 넣는다. 다른 칸이면 넣지 않는다. */
    private fun resumePending() {
        val p = pending ?: return
        val now = SystemClock.elapsedRealtime()
        if (now - p.at > PENDING_MS) {
            pending = null
            return
        }
        if (UnlockActivity.failedAt >= p.at) {
            pending = null // 확인을 그만뒀다
            return
        }
        if (UnlockActivity.succeededAt < p.at) return // 아직 확인 화면이 떠 있다
        pending = null
        if (p.field != fieldKey()) {
            toast("다른 입력창이라 넣지 않았습니다. 다시 눌러 주세요")
            return
        }
        val store = SnippetFile.store(this)
        val item = store.find(p.id) ?: return
        try {
            // 돌아오는 동안 입력이 다시 시작되어 치던 단축어를 알 수 없으니, 지우지 않고 그대로 넣는다.
            logic.insert(store.reveal(item), replaceTyped = false)
        } catch (e: Exception) {
            toast("넣지 못했습니다. 다시 눌러 주세요")
        }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        WordFile.saveIfDirty(this)
    }

    override fun onCreateInputView(): View {
        val v = KeyboardView(this)
        v.prefs = PrefsStore.load(this)
        v.logic = logic
        v.onImePicker = {
            getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
        }
        v.onSettings = {
            startActivity(
                Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        v.onPrefsEdited = { PrefsStore.save(this, it) }
        v.suggestions = logic.suggestions
        v.shortcutHints = logic.shortcutHints
        v.snippets = SnippetFile.store(this).all.map(::chip)
        v.onSnippet = ::insertSnippet
        keyboard = v
        window?.window?.navigationBarColor = v.backgroundColor
        return v
    }

    override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) {
        keyboard?.prefs = PrefsStore.load(this)
    }

    // 가로 화면에서 입력창을 통째로 덮는 전체 화면 입력 모드는 쓰지 않는다.
    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        val type = attribute?.inputType ?: 0
        val cls = type and InputType.TYPE_MASK_CLASS
        val variation = type and InputType.TYPE_MASK_VARIATION
        val numeric = cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE ||
            cls == InputType.TYPE_CLASS_DATETIME
        val latin = cls == InputType.TYPE_CLASS_TEXT && variation in LATIN_VARIATIONS
        passwordField = (cls == InputType.TYPE_CLASS_TEXT && variation in PASSWORD_VARIATIONS) ||
            (cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)

        // 비밀번호·주소·이메일 칸, 제안을 원하지 않는 칸에서는 제안도 기억도 하지 않는다.
        // 시크릿 모드처럼 "개인화 학습 금지"를 건 칸에서는 제안은 하되 기억하지 않는다.
        val prefs = PrefsStore.load(this)
        val plainText = cls == InputType.TYPE_CLASS_TEXT && !latin &&
            type and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS == 0
        val incognito = (attribute?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0
        logic.suggesting = prefs.suggest && plainText
        logic.learning = logic.suggesting && !incognito
        logic.autoCaps = prefs.autoCaps

        if (restarting) {
            logic.reset()
            logic.sync()
        } else {
            logic.startInput(numeric, latin)
        }
    }

    override fun onFinishInput() {
        super.onFinishInput()
        logic.reset()
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        val shown = logic.shown
        if (shown.isEmpty()) {
            // 조합 중이 아닐 때: 자판이 고친 지 한참 뒤에 커서가 움직였으면 사용자가 옮겼거나
            // 앱이 글을 바꾼 것이다. 지금 낱말을 다시 읽는다.
            if (SystemClock.uptimeMillis() - lastOwnEdit > OWN_EDIT_WINDOW_MS) logic.sync()
            return
        }
        if (candidatesStart >= 0) {
            // 조합 중인데 커서가 다른 곳으로 옮겨졌다(사용자가 입력창을 눌렀다).
            if (newSelStart != candidatesEnd || newSelEnd != candidatesEnd) {
                logic.reset()
                currentInputConnection?.finishComposingText()
                logic.sync()
            }
        } else {
            // 조합 표시가 사라졌다. 늦게 도착한 알림일 수도 있으니 실제 글자를 확인하고,
            // 앱이 입력창을 비운 경우(메시지 전송 등)에만 조합 상태를 버린다.
            val before = currentInputConnection?.getTextBeforeCursor(shown.length, 0)
            if (before == null || before.toString() != shown) {
                logic.reset()
                logic.sync()
            }
        }
    }

    // ── Editor ──────────────────────────────────────────────

    override fun setComposing(text: String) {
        touched()
        currentInputConnection?.setComposingText(text, 1)
    }

    override fun commit(text: String) {
        touched()
        currentInputConnection?.commitText(text, 1)
    }

    override fun finishComposing() {
        touched()
        currentInputConnection?.finishComposingText()
    }

    override fun deleteBackward() {
        touched()
        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    override fun enter() {
        touched()
        if (!sendDefaultEditorAction(true)) sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
    }

    override fun moveCursor(delta: Int) {
        touched()
        val code = if (delta < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        repeat(abs(delta)) { sendDownUpKeyEvents(code) }
    }

    override fun textBeforeCursor(n: Int): String =
        currentInputConnection?.getTextBeforeCursor(n, 0)?.toString() ?: ""

    override fun deleteBefore(n: Int) {
        touched()
        currentInputConnection?.deleteSurroundingText(n, 0)
    }

    override fun paste() {
        touched()
        currentInputConnection?.performContextMenuAction(android.R.id.paste)
    }

    override fun capsWanted(): Boolean {
        val type = currentInputEditorInfo?.inputType ?: return false
        if (type == InputType.TYPE_NULL) return false
        return (currentInputConnection?.getCursorCapsMode(type) ?: 0) != 0
    }

    private fun touched() {
        lastOwnEdit = SystemClock.uptimeMillis()
    }

    override fun beginBatch() {
        currentInputConnection?.beginBatchEdit()
    }

    override fun endBatch() {
        currentInputConnection?.endBatchEdit()
    }

    private companion object {
        const val OWN_EDIT_WINDOW_MS = 400L
        const val PENDING_MS = 60_000L
        val PASSWORD_VARIATIONS = setOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
        )
        const val PASTE_OFFER_MS = 5 * 60_000L
        val LATIN_VARIATIONS = setOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_URI,
        )
    }
}
