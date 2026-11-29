package app.umjikey.ime

import android.content.Intent
import android.content.SharedPreferences
import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import app.umjikey.keyboard.KeyboardView
import app.umjikey.settings.PrefsStore
import app.umjikey.settings.SettingsActivity
import kotlin.math.abs

class UmjiImeService : InputMethodService(), Editor,
    SharedPreferences.OnSharedPreferenceChangeListener {

    private lateinit var logic: InputLogic
    private var keyboard: KeyboardView? = null

    override fun onCreate() {
        super.onCreate()
        logic = InputLogic(this)
        logic.onStateChanged = { keyboard?.refresh() }
        PrefsStore.sp(this).registerOnSharedPreferenceChangeListener(this)
    }

    override fun onDestroy() {
        PrefsStore.sp(this).unregisterOnSharedPreferenceChangeListener(this)
        super.onDestroy()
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
        if (restarting) logic.reset() else logic.startInput(numeric, latin)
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
        if (shown.isEmpty()) return
        if (candidatesStart >= 0) {
            // 조합 중인데 커서가 다른 곳으로 옮겨졌다(사용자가 입력창을 눌렀다).
            if (newSelStart != candidatesEnd || newSelEnd != candidatesEnd) {
                logic.reset()
                currentInputConnection?.finishComposingText()
            }
        } else {
            // 조합 표시가 사라졌다. 늦게 도착한 알림일 수도 있으니 실제 글자를 확인하고,
            // 앱이 입력창을 비운 경우(메시지 전송 등)에만 조합 상태를 버린다.
            val before = currentInputConnection?.getTextBeforeCursor(shown.length, 0)
            if (before == null || before.toString() != shown) logic.reset()
        }
    }

    // ── Editor ──────────────────────────────────────────────

    override fun setComposing(text: String) {
        currentInputConnection?.setComposingText(text, 1)
    }

    override fun commit(text: String) {
        currentInputConnection?.commitText(text, 1)
    }

    override fun finishComposing() {
        currentInputConnection?.finishComposingText()
    }

    override fun deleteBackward() {
        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    override fun enter() {
        if (!sendDefaultEditorAction(true)) sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
    }

    override fun moveCursor(delta: Int) {
        val code = if (delta < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        repeat(abs(delta)) { sendDownUpKeyEvents(code) }
    }

    override fun beginBatch() {
        currentInputConnection?.beginBatchEdit()
    }

    override fun endBatch() {
        currentInputConnection?.endBatchEdit()
    }

    private companion object {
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
