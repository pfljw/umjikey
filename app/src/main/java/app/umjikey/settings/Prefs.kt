package app.umjikey.settings

import android.content.Context
import android.content.SharedPreferences

/**
 * 펼친 화면(넓은 화면)에서 무엇을 함께 띄울지. 어디에 둘지는 [variants](변형)로 고른다:
 * 양쪽으로 나눔 / 가운데 / 한쪽 끝. 자판 위 줄의 단추로 돌려 가며 바꾼다.
 */
enum class WidePreset(val title: String, val summary: String, val variants: List<String>) {
    KO_NUM(
        "문자+숫자", "문자(한글, 한/영을 누르면 같은 자리에 영문)와 숫자·기호를 함께 띄웁니다.",
        listOf("문자 양쪽·숫자 가운데", "문자 가운데·숫자 왼쪽", "문자 가운데·숫자 오른쪽", "문자 오른쪽·숫자 왼쪽", "문자 왼쪽·숫자 오른쪽"),
    ),
    KO_EN(
        "한글+영문", "한글과 영문을 함께 띄웁니다. 숫자 줄과 기호 키가 붙어 있어 자판을 바꿀 일이 없습니다.",
        listOf("한글 양쪽·영문 가운데", "한글 가운데·영문 양쪽", "한글 오른쪽·영문 왼쪽", "한글 왼쪽·영문 오른쪽"),
    ),
    ONE(
        "한 벌", "같은 자판을 양쪽에 한 벌씩 두고 가운데에 숫자나 영문을 넣거나, 커버 화면처럼 한 벌만 둡니다. 한/영을 누르면 같은 자리에 영문이 나옵니다.",
        listOf("양쪽·가운데 숫자", "양쪽·가운데 영문", "오른쪽만", "왼쪽만", "가운데만"),
    ),
}

data class Prefs(
    val widePreset: WidePreset = WidePreset.KO_NUM,
    /** 배치마다 고른 변형의 순번([WidePreset.ordinal] 순서). */
    val variants: List<Int> = List(WidePreset.values().size) { 0 },
    /** 넓은 화면에서 키 하나의 너비(dp). 화면에 다 안 들어가면 자동으로 줄어든다. */
    val keyWidthDp: Int = 48,
    val keyHeightDp: Int = 46,
    /** 자판을 화면 아래에서 띄우는 높이(dp). */
    val bottomPadDp: Int = 0,
    val haptic: Boolean = true,
    /** 이만큼 움직여야 긋기로 본다(dp). 작을수록 민감. */
    val flickDp: Int = 14,
    val guide: Boolean = true,
    /** 켜면 위 대각선이 ㅡ, 아래 대각선이 ㅣ. */
    val diagSwap: Boolean = false,
    /** 입력했던 낱말을 기억해 두었다가 제안한다. */
    val suggest: Boolean = true,
    /** 영문 문장 첫 글자를 자동으로 대문자로. */
    val autoCaps: Boolean = true,
    /** 잠금 상용구(암호 등)를 비밀번호 칸에서만 넣는다. */
    val lockedOnlyInPasswordFields: Boolean = true,
) {
    fun variant(preset: WidePreset = widePreset): Int =
        variants.getOrElse(preset.ordinal) { 0 }.coerceIn(0, preset.variants.size - 1)

    fun withVariant(preset: WidePreset, v: Int): Prefs =
        copy(variants = WidePreset.values().map { if (it == preset) v else variant(it) })

    companion object {
        val KEY_WIDTH = 36..64
        val KEY_HEIGHT = 34..66
        val BOTTOM_PAD = 0..100
        val FLICK = 8..30
    }
}

object PrefsStore {
    fun sp(context: Context): SharedPreferences =
        context.getSharedPreferences("umjikey", Context.MODE_PRIVATE)

    fun load(context: Context): Prefs {
        val p = sp(context)
        val d = Prefs()
        val (preset, variants) = layout(p)
        return Prefs(
            widePreset = preset,
            variants = variants,
            keyWidthDp = p.getInt("keyWidthDp", d.keyWidthDp).coerceIn(Prefs.KEY_WIDTH),
            keyHeightDp = p.getInt("keyHeightDp", d.keyHeightDp).coerceIn(Prefs.KEY_HEIGHT),
            bottomPadDp = p.getInt("bottomPadDp", d.bottomPadDp).coerceIn(Prefs.BOTTOM_PAD),
            haptic = p.getBoolean("haptic", d.haptic),
            flickDp = p.getInt("flickDp", d.flickDp).coerceIn(Prefs.FLICK),
            guide = p.getBoolean("guide", d.guide),
            diagSwap = p.getBoolean("diagSwap", d.diagSwap),
            suggest = p.getBoolean("suggest", d.suggest),
            autoCaps = p.getBoolean("autoCaps", d.autoCaps),
            lockedOnlyInPasswordFields = p.getBoolean("lockedOnlyInPasswordFields", d.lockedOnlyInPasswordFields),
        )
    }

    private const val LAYOUT_VERSION = 2

    private fun layout(p: SharedPreferences): Pair<WidePreset, List<Int>> {
        val (preset, raw) = storedLayout(p)
        // 0.4까지는 "한 벌"의 변형이 양쪽 / 오른쪽만 / 왼쪽만이었다. 그 사이에 "양쪽·가운데 영문"이 들어왔다.
        val shifted = p.getInt("layoutVersion", 1) < LAYOUT_VERSION
        val variants = WidePreset.values().map { w ->
            val v = raw[w] ?: 0
            (if (shifted && w == WidePreset.ONE && v >= 1) v + 1 else v).coerceIn(0, w.variants.size - 1)
        }
        return preset to variants
    }

    private fun storedLayout(p: SharedPreferences): Pair<WidePreset, Map<WidePreset, Int>> {
        val presets = WidePreset.values()
        val saved = p.getString("layout", null)
        if (saved != null) {
            val preset = runCatching { WidePreset.valueOf(saved) }.getOrDefault(WidePreset.KO_NUM)
            return preset to presets.associateWith { p.getInt("layout_${it.name}", 0) }
        }
        // 0.3 이전: "나눔+숫자"와 "나눔+영문"이 따로 있었다. 이제는 한글+숫자, 한글+영문의 변형이다.
        val old = p.getString("widePreset", null)
        val preset = when (old) {
            "SPLIT_EN" -> WidePreset.KO_EN
            "ONE" -> WidePreset.ONE
            else -> WidePreset.KO_NUM
        }
        val koNum = if (old == "KO_NUM") p.getInt("variant_KO_NUM", 0) + 1 else 0
        return preset to mapOf(
            WidePreset.KO_NUM to koNum,
            WidePreset.KO_EN to p.getInt("variant_SPLIT_EN", 0),
            WidePreset.ONE to p.getInt("variant_ONE", 0),
        )
    }

    fun save(context: Context, v: Prefs) {
        sp(context).edit()
            .putString("layout", v.widePreset.name)
            .putInt("layoutVersion", LAYOUT_VERSION)
            .apply { WidePreset.values().forEach { putInt("layout_${it.name}", v.variant(it)) } }
            .putInt("keyWidthDp", v.keyWidthDp)
            .putInt("keyHeightDp", v.keyHeightDp)
            .putInt("bottomPadDp", v.bottomPadDp)
            .putBoolean("haptic", v.haptic)
            .putInt("flickDp", v.flickDp)
            .putBoolean("guide", v.guide)
            .putBoolean("diagSwap", v.diagSwap)
            .putBoolean("suggest", v.suggest)
            .putBoolean("autoCaps", v.autoCaps)
            .putBoolean("lockedOnlyInPasswordFields", v.lockedOnlyInPasswordFields)
            .apply()
    }
}
