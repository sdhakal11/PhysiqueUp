package app.ironframe

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/** A color as the eye sees it: lightness 0..1, colorfulness, and hue in degrees (OKLCH). */
class Lch(val l: Double, val c: Double, val h: Double) {
    private fun raw(chroma: Double): DoubleArray {
        val a = chroma * cos(Math.toRadians(h)); val b = chroma * sin(Math.toRadians(h))
        val x = (l + .3963377774 * a + .2158037573 * b).pow(3)
        val y = (l - .1055613458 * a - .0638541728 * b).pow(3)
        val z = (l - .0894841775 * a - 1.2914855480 * b).pow(3)
        return doubleArrayOf(4.0767416621 * x - 3.3077115913 * y + .2309699292 * z, -1.2684380046 * x + 2.6097574011 * y - .3413193965 * z, -.0041960863 * x - .7034186147 * y + 1.7076147010 * z)
    }

    /** Colors a screen can't show lose some colorfulness, never lightness or hue. Blends pass [fit] false: they are barely outside, and trimming there would make a visible step. */
    fun color(fit: Boolean = true): Color {
        var lo = 0.0; var hi = c
        if (fit && raw(c).any { it < -.0005 || it > 1.0005 }) repeat(14) { val m = (lo + hi) / 2; if (raw(m).any { it < -.0005 || it > 1.0005 }) hi = m else lo = m } else lo = c
        val v = raw(lo).map { val x = it.coerceIn(0.0, 1.0); (if (x <= .0031308) 12.92 * x else 1.055 * x.pow(1 / 2.4) - .055).toFloat() }
        return Color(v[0], v[1], v[2])
    }

    companion object {
        fun of(c: Color): Lch {
            fun lin(v: Float) = if (v <= .04045f) v / 12.92 else ((v + .055) / 1.055).pow(2.4)
            val r = lin(c.red); val g = lin(c.green); val b = lin(c.blue)
            val x = cbrt(.4122214708 * r + .5363325363 * g + .0514459929 * b)
            val y = cbrt(.2119034982 * r + .6806995451 * g + .1073969566 * b)
            val z = cbrt(.0883024619 * r + .2817188376 * g + .6299787005 * b)
            val a = 1.9779984951 * x - 2.4285922050 * y + .4505937099 * z; val k = .0259040371 * x + .7827717662 * y - .8086757660 * z
            return Lch(.2104542553 * x + .7936177850 * y - .0040720468 * z, hypot(a, k), (Math.toDegrees(atan2(k, a)) + 360) % 360)
        }
    }
}

/** Everything that follows the color picked in settings. Lightness stays in a readable range whatever is picked. */
class Palette(val seed: Color) {
    private val s = Lch.of(seed)
    private val k = (s.c / .16).coerceAtMost(1.0) // a gray pick gives a gray app
    private fun tone(l: Double, c: Double, turn: Double = 0.0) = Lch(l, c * k, s.h + turn).color()

    val glow = Lch(s.l.coerceIn(.70, .92), s.c, s.h).color()
    val deep = tone(.55, .22)
    val onGlow = tone(.20, .06)
    val void = tone(.10, .02)
    val sheet = tone(.24, .035)
    val glass = tone(.80, .08).copy(alpha = .09f)
    val aura = tone(.42, .17)
    val aura2 = tone(.36, .14, 22.0)

    /** Pairs for the body model that go with this color. The first one is used until another is picked. All of them get brighter with training. */
    val pairs: List<Pair<String, BodyColors>> by lazy(LazyThreadSafetyMode.NONE) {
        val mid = Lch(s.l.coerceIn(.56, .66), s.c.coerceAtLeast(.17 * k), s.h).color()
        listOf(
            "Neighbors" to BodyColors(mid, Lch(.89, .12, s.h + 80).color()),
            "Opposites" to BodyColors(mid, Lch(.88, .17, s.h + 180).color()),
            "Finish in your color" to BodyColors(Lch(.58, .19, s.h - 75).color(), Lch(s.l.coerceIn(.80, .92), s.c, s.h).color()),
            "White hot" to BodyColors(mid, Lch(.97, .025 * k, s.h).color()),
        )
    }

    companion object {
        val DEFAULT = Color(0xFFB79CFF)
        val PRESETS = listOf(
            "Purple" to DEFAULT, "Blue" to Color(0xFF7FB2FF), "Cyan" to Color(0xFF5FD6E8), "Green" to Color(0xFF6FE0A0),
            "Lime" to Color(0xFFC8E85A), "Gold" to Color(0xFFFFC857), "Orange" to Color(0xFFFF9B62), "Red" to Color(0xFFFF7A7A), "Pink" to Color(0xFFFF93CC), "Silver" to Color(0xFFD0D3DA),
        )
        var current by mutableStateOf(Palette(DEFAULT))
        /** Lags behind while a finger drags the picker. Material redraws everything when its colors change, so it only gets the final one. */
        var settled by mutableStateOf(current)
    }
}

/** The body model's two colors. Untrained is the darkest shade of [x], halfway is [x] itself, and maxed out is [y]. */
class BodyColors(x: Color, y: Color) {
    // Darker than this, a muscle would vanish into the background.
    val x = lift(x); val y = lift(y)

    /** Condition 0..100. */
    val ramp: List<Color> by lazy(LazyThreadSafetyMode.NONE) {
        val a = Lch.of(this.x); val b = Lch.of(this.y)
        val dark = Lch(.33, minOf(a.c * .6, .11), a.h)
        List(101) { i ->
            when {
                i == 50 -> this.x
                i == 100 -> this.y
                i < 50 -> { val t = i / 50.0; Lch(dark.l + (a.l - dark.l) * t, dark.c + (a.c - dark.c) * t, a.h).color() }
                else -> blend(a, b, (i - 50) / 50.0)
            }
        }
    }

    override fun equals(other: Any?) = other is BodyColors && other.x.toArgb() == x.toArgb() && other.y.toArgb() == y.toArgb()
    override fun hashCode() = x.toArgb() * 31 + y.toArgb()

    companion object {
        /** Null follows the app color. */
        var picked by mutableStateOf<BodyColors?>(null)
        val current get() = picked ?: Palette.current.pairs[0].second

        private fun lift(c: Color) = Lch.of(c).let { if (it.l >= .45) c else Lch(.45, it.c, it.h).color() }

        /** A straight mix, except that colors far apart on the wheel keep some of the strength they would lose to gray in between. */
        private fun blend(a: Lch, b: Lch, t: Double): Color {
            fun p(c: Lch) = Math.toRadians(c.h).let { c.c * cos(it) to c.c * sin(it) }
            val (ax, ay) = p(a); val (bx, by) = p(b)
            val u = ax + (bx - ax) * t; val v = ay + (by - ay) * t
            val r = hypot(u, v); val full = a.c + (b.c - a.c) * t
            val keep = if (full < 1e-6) 0.0 else .35 * (r / full / .7).coerceAtMost(1.0)
            return Lch(a.l + (b.l - a.l) * t, r + (full - r) * keep, (Math.toDegrees(atan2(v, u)) + 360) % 360).color(fit = false)
        }
    }
}
