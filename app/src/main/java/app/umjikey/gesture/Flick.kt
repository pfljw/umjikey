package app.umjikey.gesture

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * 손가락 궤적을 "곧은 획"들로 나눈다. 각 획은 각도(도, 0=오른쪽, 90=위)로 기록된다.
 * 방향이 크게(약 53도 이상) 꺾이면 새 획으로 본다.
 */
class StrokeTracker(private val startThreshold: Float, private val turnThreshold: Float) {
    private var sx = 0f
    private var sy = 0f
    private var ex = 0f
    private var ey = 0f

    val angles = ArrayList<Float>()

    fun start(x: Float, y: Float) {
        sx = x; sy = y; ex = x; ey = y
        angles.clear()
    }

    /** @return 획 목록이 달라졌으면 true */
    fun move(x: Float, y: Float): Boolean {
        if (angles.isEmpty()) {
            if (hypot(x - sx, y - sy) < startThreshold) return false
            angles.add(angleOf(x - sx, y - sy))
            ex = x; ey = y
            return true
        }
        val ux = ex - sx
        val uy = ey - sy
        val ul = hypot(ux, uy)
        val vx = x - ex
        val vy = y - ey
        val vl = hypot(vx, vy)
        if (vl < 0.5f || ul < 0.5f) return false
        val cos = (vx * ux + vy * uy) / (ul * vl)
        if (cos < TURN_COS) {
            if (vl < turnThreshold) return false
            sx = ex; sy = ey; ex = x; ey = y
            angles.add(angleOf(vx, vy))
            return true
        }
        if (hypot(x - sx, y - sy) > ul) {
            ex = x; ey = y
            val a = angleOf(ex - sx, ey - sy)
            val changed = Flick.dir8(a) != Flick.dir8(angles.last())
            angles[angles.size - 1] = a
            return changed
        }
        return false
    }

    private fun angleOf(dx: Float, dy: Float): Float {
        val a = Math.toDegrees(atan2(-dy.toDouble(), dx.toDouble())).toFloat()
        return if (a < 0) a + 360f else a
    }

    private companion object {
        const val TURN_COS = 0.6f
    }
}

/** 획 목록 → 모음. */
object Flick {
    const val RIGHT = 0f
    const val UP = 90f
    const val LEFT = 180f
    const val DOWN = 270f

    /** 0=→ 1=↗ 2=↑ 3=↖ 4=← 5=↙ 6=↓ 7=↘ */
    fun dir8(angle: Float): Int = (((angle + 22.5f) / 45f).toInt()) % 8

    /** 0=→ 1=↑ 2=← 3=↓ */
    fun dir4(angle: Float): Int = (((angle + 45f) / 90f).toInt()) % 4

    private fun firstVowel(angle: Float, diagSwap: Boolean): Char = when (dir8(angle)) {
        0 -> 'ㅏ'
        2 -> 'ㅗ'
        4 -> 'ㅓ'
        6 -> 'ㅜ'
        1, 3 -> if (diagSwap) 'ㅡ' else 'ㅣ'
        else -> if (diagSwap) 'ㅣ' else 'ㅡ'
    }

    /** 처음 누른 상태에서 갈 수 있는 여덟 방향. */
    fun initialOptions(diagSwap: Boolean): List<Pair<Float, Char>> =
        (0 until 8).map { it * 45f }.map { it to firstVowel(it, diagSwap) }

    /** 모음 [v]까지 그은 뒤 이어서 갈 수 있는 방향들. [first]는 첫 획의 각도. */
    fun nextOptions(v: Char, first: Float): List<Pair<Float, Char>> = when (v) {
        'ㅏ' -> listOf(LEFT to 'ㅐ')
        'ㅐ' -> listOf(RIGHT to 'ㅑ')
        'ㅑ' -> listOf(LEFT to 'ㅒ')
        'ㅓ' -> listOf(RIGHT to 'ㅔ')
        'ㅔ' -> listOf(LEFT to 'ㅕ')
        'ㅕ' -> listOf(RIGHT to 'ㅖ')
        'ㅗ' -> listOf(DOWN to 'ㅚ', RIGHT to 'ㅘ')
        'ㅚ' -> listOf(UP to 'ㅛ')
        'ㅘ' -> listOf(LEFT to 'ㅙ')
        'ㅜ' -> listOf(UP to 'ㅟ', LEFT to 'ㅝ')
        'ㅟ' -> listOf(DOWN to 'ㅠ')
        'ㅝ' -> listOf(RIGHT to 'ㅞ')
        'ㅡ' -> listOf((first + 180f) % 360f to 'ㅢ')
        else -> emptyList()
    }

    fun vowel(angles: List<Float>, diagSwap: Boolean = false): Char? {
        if (angles.isEmpty()) return null
        val first = angles[0]
        var v = firstVowel(first, diagSwap)
        for (i in 1 until angles.size) {
            val a = angles[i]
            val best = nextOptions(v, first).minByOrNull { diff(a, it.first) }
            if (best != null && diff(a, best.first) <= 67.5f) v = best.second
        }
        return v
    }

    private fun diff(a: Float, b: Float): Float {
        val d = abs(a - b) % 360f
        return if (d > 180f) 360f - d else d
    }
}
