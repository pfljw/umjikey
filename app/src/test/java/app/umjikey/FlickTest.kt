package app.umjikey

import app.umjikey.gesture.Flick
import app.umjikey.gesture.StrokeTracker
import org.junit.Assert.assertEquals
import org.junit.Test

class FlickTest {
    /** 화면 좌표(y는 아래로 +)의 꺾은선을 2px 간격으로 따라가며 모음을 읽는다. */
    private fun draw(vararg points: Pair<Int, Int>, swap: Boolean = false): Char? {
        val t = StrokeTracker(14f, 11f)
        t.start(0f, 0f)
        var x = 0f
        var y = 0f
        for ((px, py) in points) {
            val n = 20
            val sx = x
            val sy = y
            for (i in 1..n) {
                x = sx + (px - sx) * i / n
                y = sy + (py - sy) * i / n
                t.move(x, y)
            }
        }
        return Flick.vowel(t.angles, swap)
    }

    @Test fun tapIsNoVowel() = assertEquals(null, draw(5 to 4))

    @Test fun basic() {
        assertEquals('ㅏ', draw(30 to 0))
        assertEquals('ㅓ', draw(-30 to 0))
        assertEquals('ㅗ', draw(0 to -30))
        assertEquals('ㅜ', draw(0 to 30))
        assertEquals('ㅣ', draw(25 to -25))
        assertEquals('ㅣ', draw(-25 to -25))
        assertEquals('ㅡ', draw(25 to 25))
        assertEquals('ㅡ', draw(-25 to 25))
    }

    @Test fun sloppyStrokes() {
        assertEquals('ㅏ', draw(30 to 9))
        assertEquals('ㅗ', draw(-8 to -30))
        assertEquals('ㅣ', draw(18 to -30))
    }

    @Test fun returning() {
        assertEquals('ㅐ', draw(30 to 0, 2 to 0))
        assertEquals('ㅔ', draw(-30 to 0, 0 to 0))
        assertEquals('ㅚ', draw(0 to -30, 0 to -5))
        assertEquals('ㅟ', draw(0 to 30, 0 to 0))
        assertEquals('ㅢ', draw(25 to 25, 3 to 3))
        assertEquals('ㅢ', draw(-25 to 25, 0 to 0))
    }

    @Test fun backAndForth() {
        assertEquals('ㅑ', draw(30 to 0, 4 to 0, 30 to 0))
        assertEquals('ㅒ', draw(30 to 0, 4 to 0, 30 to 0, 4 to 0))
        assertEquals('ㅕ', draw(-30 to 0, 0 to 0, -30 to 0))
        assertEquals('ㅖ', draw(-30 to 0, 0 to 0, -30 to 0, 0 to 0))
        assertEquals('ㅛ', draw(0 to -30, 0 to 0, 0 to -30))
        assertEquals('ㅠ', draw(0 to 30, 0 to 0, 0 to 30))
    }

    @Test fun bending() {
        assertEquals('ㅘ', draw(0 to -30, 30 to -30))
        assertEquals('ㅙ', draw(0 to -30, 30 to -30, 0 to -30))
        assertEquals('ㅝ', draw(0 to 30, -30 to 30))
        assertEquals('ㅞ', draw(0 to 30, -30 to 30, 0 to 30))
        // 꺾을 때 살짝 앞으로 쏠려도 꺾임으로 본다
        assertEquals('ㅘ', draw(0 to -30, 30 to -36))
    }

    @Test fun jitterIsIgnored() {
        assertEquals('ㅏ', draw(30 to 0, 25 to 2, 32 to -1))
    }

    @Test fun diagonalSwap() {
        assertEquals('ㅡ', draw(25 to -25, swap = true))
        assertEquals('ㅣ', draw(25 to 25, swap = true))
    }
}
