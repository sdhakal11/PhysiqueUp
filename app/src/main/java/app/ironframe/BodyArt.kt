package app.ironframe

import android.content.Context
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.Region
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.PathParser
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader

class ArtShape(val path: Path, val muscle: Muscle?, val fill: String?, val stroke: String?, val strokeWidth: Float, val strokeAlpha: Float) {
    private val scale = 8f
    private val region: Region by lazy {
        val p = android.graphics.Path(path.asAndroidPath()).apply { transform(Matrix().apply { setScale(scale, scale) }) }
        val b = RectF().also { @Suppress("DEPRECATION") p.computeBounds(it, true) }
        Region().apply { setPath(p, Region(b.left.toInt() - 1, b.top.toInt() - 1, b.right.toInt() + 1, b.bottom.toInt() + 1)) }
    }
    fun contains(x: Float, y: Float) = region.contains((x * scale).toInt(), (y * scale).toInt())
}

class ArtView(val left: Float, val top: Float, val width: Float, val height: Float, val shapes: List<ArtShape>) {
    val muscles get() = shapes.mapNotNull { it.muscle }.toSet()

    /** The muscle under the finger, or the closest one within [slack]. */
    fun hit(x: Float, y: Float, slack: Float): Muscle? {
        val m = shapes.filter { it.muscle != null }.asReversed()
        m.firstOrNull { it.contains(x, y) }?.let { return it.muscle }
        for (r in 1..4) for (a in 0 until 12) {
            val d = slack * r / 4
            val t = a * Math.PI / 6
            m.firstOrNull { it.contains(x + d * Math.cos(t).toFloat(), y + d * Math.sin(t).toFloat()) }?.let { return it.muscle }
        }
        return null
    }
}

class BodyArt(val front: ArtView, val back: ArtView) {
    companion object {
        fun load(ctx: Context): BodyArt {
            fun read(n: String) = parse(ctx.assets.open("data/$n.svg").bufferedReader().use { it.readText() })
            return BodyArt(read("body-front"), read("body-back"))
        }

        private fun muscleOf(id: String): Muscle? = Muscle.entries
            .filter { id == it.id || id.startsWith(it.id + "_") }.maxByOrNull { it.id.length }

        fun parse(svg: String): ArtView {
            val x = XmlPullParserFactory.newInstance().newPullParser().apply { setInput(StringReader(svg)) }
            var box = listOf(0f, 0f, 100f, 100f)
            val shapes = mutableListOf<ArtShape>()
            // Style on a parent <g> applies to the paths inside it.
            val inherited = ArrayDeque<Map<String, String>>()
            while (x.next() != XmlPullParser.END_DOCUMENT) {
                if (x.eventType == XmlPullParser.START_TAG) {
                    val own = (0 until x.attributeCount).associate { x.getAttributeName(it) to x.getAttributeValue(it) }
                    val style = (inherited.lastOrNull().orEmpty() - "id") + own.filterKeys { it in setOf("fill", "stroke", "stroke-width", "stroke-opacity", "id") }
                    inherited.addLast(style)
                    if (x.name == "svg") own["viewBox"]?.let { v -> box = v.trim().split(Regex("[ ,]+")).map { it.toFloat() } }
                    if (x.name == "path") own["d"]?.let { d ->
                        shapes += ArtShape(
                            PathParser().parsePathString(d).toPath(), own["id"]?.let(::muscleOf),
                            style["fill"], style["stroke"], style["stroke-width"]?.toFloatOrNull() ?: 1f,
                            style["stroke-opacity"]?.toFloatOrNull() ?: 1f,
                        )
                    }
                } else if (x.eventType == XmlPullParser.END_TAG) inherited.removeLast()
            }
            return ArtView(box[0], box[1], box[2], box[3], shapes)
        }
    }
}
