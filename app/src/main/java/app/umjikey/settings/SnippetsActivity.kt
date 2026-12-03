package app.umjikey.settings

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.umjikey.secure.KeyLostException
import app.umjikey.secure.LockedException
import app.umjikey.secure.UnavailableException
import app.umjikey.secure.UnlockActivity
import app.umjikey.snippet.Snippet
import app.umjikey.snippet.SnippetFile
import app.umjikey.snippet.SnippetStore

/** 상용구(이메일·주소·암호 등)를 넣고 고치는 화면. 화면 캡처와 최근 앱 미리보기에 내용이 남지 않게 한다. */
class SnippetsActivity : Activity() {
    private lateinit var list: LinearLayout
    private val dp get() = resources.displayMetrics.density

    /** 본인 확인을 받으러 간 사이에 들고 있는, 저장하려던 내용. */
    private var pendingSave: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        title = "엄지키 상용구"
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (20 * dp).toInt()
            setPadding(p, p, p, p)
        }
        setContentView(ScrollView(this).apply { addView(root) })

        root.addView(
            TextView(this).apply {
                text = "자주 쓰는 글(이메일, 주소, 계좌번호 등)을 넣어 두고 단축어로 불러옵니다. " +
                    "단축어를 치면 자판 윗줄에 뜨고, 윗줄의 '상용구' 단추로도 고를 수 있습니다.\n\n" +
                    "• 모든 상용구는 이 기기 안에만, 암호화해서 저장합니다. 백업되지 않고 다른 기기로 옮겨지지 않습니다.\n" +
                    "• '잠금'을 켠 항목(암호 등)은 내용이 화면에 보이지 않고, 입력할 때마다 지문·PIN 같은 본인 확인을 거칩니다.\n" +
                    "• 화면 잠금을 없애거나 앱을 지우면 잠금 항목은 되살릴 수 없습니다. 중요한 암호는 다른 곳에도 보관하세요."
                textSize = 14f
                setLineSpacing(4 * dp, 1f)
            },
        )
        root.addView(
            Button(this).apply {
                text = "상용구 추가"
                isAllCaps = false
                setOnClickListener { edit(null) }
            },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = (12 * dp).toInt() },
        )
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)
        if (SnippetFile.lost) {
            Toast.makeText(this, "저장된 상용구를 열 수 없어 빈 목록으로 시작합니다", Toast.LENGTH_LONG).show()
        }
        render()
    }

    private fun store(): SnippetStore = SnippetFile.store(this)

    private fun render() {
        list.removeAllViews()
        val items = store().all
        if (items.isEmpty()) {
            list.addView(TextView(this).apply { text = "아직 넣은 상용구가 없습니다."; setPadding(0, (16 * dp).toInt(), 0, 0) })
        }
        for (item in items) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, (14 * dp).toInt(), 0, (6 * dp).toInt())
                isClickable = true
                setOnClickListener { edit(item) }
            }
            row.addView(
                TextView(this).apply {
                    text = (if (item.locked) "🔒 " else "") + item.label +
                        if (item.shortcut.isNotEmpty()) "   ·   단축어: ${item.shortcut}" else ""
                    textSize = 16f
                    setTypeface(typeface, Typeface.BOLD)
                },
            )
            row.addView(
                TextView(this).apply {
                    text = store().preview(item).replace('\n', ' ').take(60)
                    textSize = 14f
                },
            )
            list.addView(row)
        }
    }

    private fun edit(item: Snippet?) {
        val label = field("이름 (예: 회사 메일)", item?.label.orEmpty(), InputType.TYPE_CLASS_TEXT)
        val shortcut = field("단축어 (예: 메일) — 비워 두면 '상용구' 단추로만", item?.shortcut.orEmpty(), InputType.TYPE_CLASS_TEXT)
        // 내용 칸은 어떤 키보드도 낱말을 기억하지 않도록 '보이는 암호' 칸으로 둔다.
        val text = field(
            if (item?.locked == true) "내용 (바꿀 때만 새로 입력)" else "내용",
            if (item != null && !item.locked) store().reveal(item) else "",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
        )
        val locked = CheckBox(this).apply {
            this.text = "잠금 (암호 등: 내용을 가리고, 입력할 때 본인 확인)"
            isChecked = item?.locked == true
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (20 * dp).toInt()
            setPadding(p, (8 * dp).toInt(), p, 0)
            addView(label); addView(shortcut); addView(text); addView(locked)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (item == null) "상용구 추가" else "상용구 고치기")
            .setView(box)
            .setPositiveButton("저장", null)
            .setNegativeButton("취소", null)
            .apply { if (item != null) setNeutralButton("지우기") { _, _ -> remove(item) } }
            .create()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val body = text.text.toString().ifEmpty { null }
                save { store().put(item?.id, label.text.toString(), shortcut.text.toString(), body, locked.isChecked) }
                    .let { saved -> if (saved) dialog.dismiss() }
            }
        }
        dialog.show()
    }

    private fun field(hint: String, value: String, type: Int) = EditText(this).apply {
        this.hint = hint
        inputType = type
        setText(value)
    }

    /** 저장한다. 잠금 항목인데 본인 확인이 안 되어 있으면 확인을 받고 다시 저장한다. @return 대화 상자를 닫아도 되는지 */
    private fun save(action: () -> Unit): Boolean {
        try {
            action()
            SnippetFile.save(this)
            render()
            return true
        } catch (e: LockedException) {
            pendingSave = action
            startActivityForResult(Intent(this, UnlockActivity::class.java), REQUEST_UNLOCK)
            return true
        } catch (e: IllegalArgumentException) {
            toast(e.message ?: "저장하지 못했습니다")
        } catch (e: UnavailableException) {
            toast(e.message ?: "이 기기에서는 쓸 수 없습니다")
        } catch (e: KeyLostException) {
            toast("저장하지 못했습니다. 다시 시도해 주세요")
        }
        return false
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_UNLOCK) return
        val action = pendingSave ?: return
        pendingSave = null
        if (resultCode != RESULT_OK) {
            toast("본인 확인을 하지 않아 저장하지 않았습니다")
            return
        }
        try {
            action()
            SnippetFile.save(this)
            render()
        } catch (e: Exception) {
            toast(e.message ?: "저장하지 못했습니다")
        }
    }

    private fun remove(item: Snippet) {
        AlertDialog.Builder(this)
            .setMessage("'${item.label}'을(를) 지울까요?")
            .setPositiveButton("지우기") { _, _ ->
                store().remove(item.id)
                SnippetFile.save(this)
                render()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private companion object {
        const val REQUEST_UNLOCK = 1
    }
}
