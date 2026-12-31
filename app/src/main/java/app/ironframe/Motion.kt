package app.ironframe

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch

/**
 * Apple describes springs by how long they feel and how much they bounce (WWDC23 10158).
 * stiffness = (2 pi / duration)^2, damping ratio = 1 - bounce. A spring keeps its speed when interrupted, so nothing jumps.
 */
fun <T> iosSpring(seconds: Double = .4, bounce: Double = 0.0, end: T? = null): FiniteAnimationSpec<T> =
    spring((1 - bounce).toFloat(), Math.pow(2 * Math.PI / seconds, 2.0).toFloat(), end)

/** Touch feedback without ripples. [shrink] suits cards and buttons, the highlight suits rows inside a card. */
data class Press(val shrink: Boolean) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = PressNode(interactionSource, shrink)
}

private class PressNode(private val source: InteractionSource, private val shrink: Boolean) : Modifier.Node(), DrawModifierNode {
    private val down = Animatable(0f)
    private var focused by mutableStateOf(false)
    override fun onAttach() {
        // Shows where a keyboard is. Touch never focuses.
        coroutineScope.launch { source.interactions.filterIsInstance<FocusInteraction>().collect { focused = it is FocusInteraction.Focus } }
        coroutineScope.launch {
            source.interactions.filterIsInstance<PressInteraction>().collectLatest { i ->
                when (i) {
                    is PressInteraction.Press -> down.animateTo(1f, iosSpring(.18, end = .01f))
                    // A quick tap still shows, because the way back starts from wherever the press got to.
                    is PressInteraction.Release, is PressInteraction.Cancel -> { if (down.value < .6f) down.animateTo(.6f, iosSpring(.12, end = .01f)); down.animateTo(0f, iosSpring(.38, .2, .001f)) }
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        val v = down.value
        if (shrink) scale(1 - .035f * v) { this@draw.drawContent() }
        else { drawContent(); if (v > 0) drawRect(Color.White, alpha = (.08f * v).coerceIn(0f, 1f)) }
        if (focused) drawRoundRect(Color.White, cornerRadius = CornerRadius(14.dp.toPx()), style = Stroke(2.dp.toPx()))
    }
}

/** For cards and buttons. Goes before the shape and background, so the whole thing moves. */
fun Modifier.tap(role: Role = Role.Button, enabled: Boolean = true, onClick: () -> Unit) =
    clickable(null, Press(true), enabled, role = role, onClick = onClick)

/** A number that rolls to its new value. */
@Composable
fun Rolling(value: Double, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    val v by animateFloatAsState(value.toFloat(), iosSpring(.35, end = .4f), label = "number")
    Text(Math.round(v.toDouble()).grouped(), modifier, style = style, color = color)
}
