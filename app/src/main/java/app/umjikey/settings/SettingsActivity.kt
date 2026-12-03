package app.umjikey.settings

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import app.umjikey.suggest.WordFile

class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var root: LinearLayout
    private val dp get() = resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "엄지키 설정"
        prefs = PrefsStore.load(this)

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (20 * dp).toInt()
            setPadding(p, p, p, p)
        }
        setContentView(ScrollView(this).apply { addView(root) })

        section("시작하기")
        note("1. 아래 단추로 엄지키를 켭니다.  2. 입력 방식을 엄지키로 바꿉니다.  3. 시험 칸에서 써 봅니다.")
        button("① 키보드 목록에서 엄지키 켜기") {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        button("② 입력 방식 고르기") {
            getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
        }
        root.addView(
            EditText(this).apply {
                hint = "여기에 써 보세요"
                minLines = 2
            },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT),
        )

        section("쓰는 법")
        note(
            "자음을 누른 채 모음 쪽으로 긋습니다.\n" +
                "→ ㅏ   ← ㅓ   ↑ ㅗ   ↓ ㅜ   ↗↖ ㅣ   ↘↙ ㅡ\n" +
                "갔다가 돌아오면 ㅣ가 붙습니다: →← ㅐ, ←→ ㅔ, ↑↓ ㅚ, ↓↑ ㅟ, ↘↖ ㅢ\n" +
                "한 번 더 가면 겹모음: →←→ ㅑ, ←→← ㅕ, ↑↓↑ ㅛ, ↓↑↓ ㅠ\n" +
                "꺾으면: ↑→ ㅘ, ↑→← ㅙ, ↓← ㅝ, ↓←→ ㅞ\n" +
                "받침은 자음을 톡 누릅니다. ㅅㅅ → ㅆ 받침, ㄹㄱ → ㄺ 받침.\n" +
                "쌍자음은 자음 바로 윗줄에 있습니다(ㄷ 위에 ㄸ). 쌍자음 키에서도 똑같이 긋습니다.\n" +
                "숫자 키를 위로 그으면 !@#$… 기호가, 기호 키는 네 방향으로 그으면 다른 기호가 나옵니다.\n" +
                "스페이스를 좌우로 끌면 커서가 움직이고, 길게 누르면 키보드를 바꿀 수 있습니다.\n" +
                "방금 복사한 글이 있으면 자판 윗줄에 붙여넣기 단추가 나옵니다.",
        )

        section("펼친 화면 배치")
        note("넓은 화면에서는 키를 화면 폭만큼 늘리지 않고, 자판을 덩어리로 나눠 양쪽 엄지 가까이에 둡니다. 자판 위 줄의 '배치' 단추와 그 옆 변형 단추로도 바꿀 수 있습니다.")
        val group = RadioGroup(this)
        WidePreset.values().forEach { w ->
            group.addView(
                RadioButton(this).apply {
                    text = "${w.title} — ${w.summary}"
                    textSize = 14f
                    id = View.generateViewId()
                    isChecked = prefs.widePreset == w
                    val pad = (6 * dp).toInt()
                    setPadding(paddingLeft, pad, paddingRight, pad)
                    setOnClickListener { update(prefs.copy(widePreset = w)) }
                },
            )
        }
        root.addView(group)
        WidePreset.values().filter { it.variants.size > 1 }.forEach { preset ->
            note("${preset.title} 변형")
            val g = RadioGroup(this)
            preset.variants.forEachIndexed { i, name ->
                g.addView(
                    RadioButton(this).apply {
                        text = name
                        textSize = 14f
                        id = View.generateViewId()
                        isChecked = prefs.variant(preset) == i
                        setOnClickListener { update(prefs.withVariant(preset, i)) }
                    },
                )
            }
            root.addView(g)
        }
        slider("키 너비 (펼친 화면)", "dp", Prefs.KEY_WIDTH, prefs.keyWidthDp) {
            update(prefs.copy(keyWidthDp = it))
        }

        section("크기")
        slider("키 높이", "dp", Prefs.KEY_HEIGHT, prefs.keyHeightDp) { update(prefs.copy(keyHeightDp = it)) }
        slider("아래 여백 (자판을 위로 띄우기)", "dp", Prefs.BOTTOM_PAD, prefs.bottomPadDp) {
            update(prefs.copy(bottomPadDp = it))
        }

        section("누르는 느낌")
        toggle("진동", prefs.haptic) { update(prefs.copy(haptic = it)) }
        slider("긋기 거리 (작을수록 민감)", "dp", Prefs.FLICK, prefs.flickDp) { update(prefs.copy(flickDp = it)) }
        toggle("방향 길잡이 표시", prefs.guide) { update(prefs.copy(guide = it)) }
        toggle("대각선 바꾸기 (위 ㅡ, 아래 ㅣ)", prefs.diagSwap) { update(prefs.copy(diagSwap = it)) }

        section("입력 도우미")
        note(
            "입력했던 낱말을 기억해 두었다가, 다시 치기 시작하면 자판 윗줄에 보여 줍니다. 눌러서 넣고, 길게 누르면 그 낱말을 지웁니다.\n" +
                "기록은 이 기기 안에만 저장됩니다(앱에 인터넷 권한이 없고, 기기 백업에서도 뺍니다). " +
                "비밀번호·주소·이메일 칸에서는 기억하지 않고, 시크릿 모드에서도 기억하지 않습니다.",
        )
        toggle("입력했던 낱말 제안", prefs.suggest) { update(prefs.copy(suggest = it)) }
        val count = TextView(this).apply { textSize = 14f }
        fun showCount() {
            count.text = "기억한 낱말: ${WordFile.store(this).size}개"
        }
        showCount()
        root.addView(count)
        button("입력 기록 모두 지우기") {
            WordFile.clear(this)
            showCount()
            Toast.makeText(this, "입력 기록을 지웠습니다", Toast.LENGTH_SHORT).show()
        }
        toggle("영문 문장 첫 글자 자동 대문자", prefs.autoCaps) { update(prefs.copy(autoCaps = it)) }

        section("상용구")
        note(
            "이메일·주소·암호처럼 자주 쓰는 글을 넣어 두고 단축어로 불러옵니다. 기기 안에만 암호화해서 저장하고, " +
                "'잠금' 항목은 입력할 때마다 지문·PIN 같은 본인 확인을 거칩니다.",
        )
        button("상용구 넣기·고치기") { startActivity(Intent(this, SnippetsActivity::class.java)) }
        toggle("잠금 항목은 비밀번호 칸에서만 넣기", prefs.lockedOnlyInPasswordFields) {
            update(prefs.copy(lockedOnlyInPasswordFields = it))
        }
    }

    private fun update(p: Prefs) {
        prefs = p
        PrefsStore.save(this, p)
    }

    private fun section(title: String) {
        root.addView(
            TextView(this).apply {
                text = title
                textSize = 18f
                setTypeface(typeface, Typeface.BOLD)
                setPadding(0, (22 * dp).toInt(), 0, (6 * dp).toInt())
            },
        )
    }

    private fun note(text: String) {
        root.addView(
            TextView(this).apply {
                this.text = text
                textSize = 14f
                setLineSpacing(4 * dp, 1f)
                setPadding(0, 0, 0, (8 * dp).toInt())
            },
        )
    }

    private fun button(label: String, onClick: () -> Unit) {
        root.addView(
            Button(this).apply {
                text = label
                isAllCaps = false
                setOnClickListener { onClick() }
            },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT),
        )
    }

    private fun toggle(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
        root.addView(
            Switch(this).apply {
                text = label
                textSize = 15f
                isChecked = value
                minHeight = (48 * dp).toInt()
                setOnCheckedChangeListener { _, on -> onChange(on) }
            },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT),
        )
    }

    private fun slider(label: String, unit: String, range: IntRange, value: Int, onChange: (Int) -> Unit) {
        val caption = TextView(this).apply {
            textSize = 15f
            setPadding(0, (10 * dp).toInt(), 0, 0)
        }
        fun show(v: Int) {
            caption.text = "$label: $v$unit"
        }
        show(value)
        val bar = SeekBar(this).apply {
            max = range.last - range.first
            progress = value - range.first
            minimumHeight = (40 * dp).toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val v = range.first + progress
                    show(v)
                    onChange(v)
                }

                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        root.addView(caption)
        root.addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }
}
