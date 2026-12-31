package app.ironframe

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Condition 0..100 to colour. Blended, never stepped, so every workout moves it a little. */
object Ramp {
    fun at(v: Double): Color {
        val table = BodyColors.current.ramp
        val x = v.coerceIn(0.0, 100.0)
        val i = x.toInt().coerceAtMost(table.size - 2)
        return lerp(table[i], table[i + 1], (x - i).toFloat())
    }
}

private fun String?.color(): Color? = if (this == null || this == "none") null else Color(android.graphics.Color.parseColor(this))

@Composable
fun BodyFigures(
    art: BodyArt, condition: (Muscle) -> Double, modifier: Modifier = Modifier,
    selected: Muscle? = null, outlined: Set<Muscle> = emptySet(), labels: Boolean = true, onTap: ((Muscle?) -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(art.front to "Front", art.back to "Back").forEach { (view, name) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Figure(view, name, condition, selected, outlined, onTap)
                if (labels) Text(name, style = T.small, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun Figure(view: ArtView, name: String, condition: (Muscle) -> Double, selected: Muscle?, outlined: Set<Muscle>, onTap: ((Muscle?) -> Unit)?) {
    // Colours glide to their new value after a workout.
    val paint = remember(view) { view.shapes.map { it.fill.color() to it.stroke.color() } }
    val lines = remember(view) { view.shapes.map { Stroke(it.strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round) } }
    val levels = view.muscles.associateWith { m ->
        animateFloatAsState(condition(m).toFloat(), iosSpring(.9), label = m.id)
    }
    val tap by rememberUpdatedState(onTap)
    val gestures = if (onTap == null) Modifier else Modifier.pointerInput(view) {
        detectTapGestures { p ->
            val k = size.width / view.width
            tap?.invoke(view.hit(p.x / k + view.left, p.y / k + view.top, 14.dp.toPx() / k))
        }
    }
    Canvas(Modifier.fillMaxWidth().aspectRatio(view.width / view.height).then(gestures).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.semantics {
        contentDescription = "$name of the body, colored by muscle condition"
        // Screen readers can't tap a drawing, so each muscle is also a named action.
        if (onTap != null) customActions = view.muscles.map { m -> CustomAccessibilityAction("${m.label}, condition ${Math.round(condition(m))}") { onTap(m); true } }
    }) {
        val k = size.width / view.width
        withTransform({ scale(k, k, androidx.compose.ui.geometry.Offset.Zero); translate(-view.left, -view.top) }) {
            view.shapes.forEachIndexed { i, s ->
                val fill = if (s.muscle != null) Ramp.at(levels.getValue(s.muscle).value.toDouble()) else paint[i].first
                if (fill != null) drawPath(s.path, if (selected != null && s.muscle != null && s.muscle != selected) lerp(fill, C.void, .3f) else fill)
                paint[i].second?.let { drawPath(s.path, it, alpha = s.strokeAlpha, style = lines[i]) }
            }
            view.shapes.filter { it.muscle in outlined }.forEach { drawPath(it.path, C.glow, style = Stroke(3f, join = StrokeJoin.Round)) }
            if (selected != null) view.shapes.filter { it.muscle == selected }.forEach {
                drawPath(it.path, C.text, style = Stroke(3.2f, join = StrokeJoin.Round))
            }
        }
    }
}

/** Untrained, halfway and maxed out side by side, for picking colors. */
@Composable
fun RampPreview(art: BodyArt, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Untrained" to 0.0, "Halfway" to 50.0, "Maxed out" to 100.0).forEach { (name, v) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Figure(art.front, "$name example", { v }, null, emptySet(), null)
                Text(name, style = T.small, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
fun RampLegend(modifier: Modifier = Modifier) {
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(8.dp)) {
            drawRoundRect(cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2), brush = Brush.horizontalGradient(colorStops = Array(41) { i -> i / 40f to Ramp.at(i * 2.5) }))
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Untrained", style = T.small); Text("Natural potential", style = T.small)
        }
    }
}
