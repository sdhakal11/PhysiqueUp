package app.ironframe

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        // Cancelled as soon as the app leaves the screen, so nothing runs in the background.
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.RESUMED) { model.syncWhileOpen() } }
        setContent { IronTheme { Root(model) } }
    }

}

/** One place in the app: a tab, or a page stacked on top of it. */
private data class Place(val tab: Tab, val page: Page?, val depth: Int) { val key get() = page?.let { "$depth$it" } ?: tab.name }

// The spring below sets the pace. These only say how far each side travels.
private val even = tween<IntOffset>(400, easing = LinearEasing)
private val evenFade = tween<Float>(400, easing = LinearEasing)

/** Pages slide in from the right over the old one, which drifts back, and tabs slide side by side. Same as on an iPhone. */
private fun AnimatedContentTransitionScope<Place>.move(): ContentTransform {
    val a = initialState; val b = targetState
    val t = when {
        b.depth > a.depth -> slideInHorizontally(even) { it } togetherWith slideOutHorizontally(even) { -it / 3 } + fadeOut(evenFade, .4f)
        b.depth < a.depth -> slideInHorizontally(even) { -it / 3 } + fadeIn(evenFade, .4f) togetherWith slideOutHorizontally(even) { it }
        a.depth > 0 -> fadeIn(evenFade) togetherWith fadeOut(evenFade)
        else -> { val d = if (b.tab > a.tab) 1 else -1; slideInHorizontally(even) { d * it } togetherWith slideOutHorizontally(even) { -d * it } }
    }
    return t.apply { targetContentZIndex = b.depth.toFloat() } using null
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Root(vm: AppModel) {
    val files = rememberBackupFiles(vm)
    val haze = rememberHazeState()
    if (vm.profile == null) { Box(Modifier.fillMaxSize().wallpaper().sides().imePadding()) { CompositionLocalProvider(LocalBottom provides phoneBar()) { Setup(vm, files) } }; return }
    val page = vm.pages.lastOrNull()
    val depth = vm.pages.size
    val here = Place(vm.tab, page, depth)
    // Keeps each screen's scroll position when moving between tabs and pages.
    val holder = rememberSaveableStateHolder()
    // A closed page forgets its state, so search text or unsaved edits don't come back later.
    fun keys() = vm.pages.mapIndexed { i, p -> "${i + 1}$p" }
    val open = keys()
    DisposableEffect(open) { onDispose { (open - keys().toSet()).forEach(holder::removeState) } }

    val seek = remember { SeekableTransitionState(here) }
    val spring = spring(1f, 230f, .0005f)
    LaunchedEffect(here) { if (seek.currentState != here || seek.targetState != here) seek.animateTo(here, spring) }
    val scope = rememberCoroutineScope()
    val now by rememberUpdatedState(here)
    // Swiping back drags the page along with the finger, and letting go early puts it back.
    PredictiveBackHandler(enabled = page != null || vm.tab != Tab.BODY) { swipe ->
        val to = if (page != null) Place(vm.tab, vm.pages.getOrNull(depth - 2), depth - 1) else Place(Tab.BODY, null, 0)
        try {
            swipe.collect { seek.seekTo(it.progress.coerceIn(0f, 1f), to) }
            if (page != null) vm.back() else vm.goTab(Tab.BODY)
        } catch (e: CancellationException) { scope.launch { seek.animateTo(now, spring) }; throw e }
    }
    // While typing, the space goes to the sets instead of the tabs.
    val typing = WindowInsets.isImeVisible
    val bar = phoneBar()
    Box(Modifier.fillMaxSize()) {
        rememberTransition(seek, "places").AnimatedContent(
            Modifier.fillMaxSize().hazeSource(haze).wallpaper().imePadding(), transitionSpec = { move() }, contentKey = { it.key },
        ) { at ->
            // Pages carry their own background so the one below doesn't show through.
            Box((if (at.page != null) Modifier.fillMaxSize().wallpaper() else Modifier.fillMaxSize()).sides()) {
                CompositionLocalProvider(LocalBottom provides if (typing) 0.dp else if (at.page == null) bar + BAR else bar) {
                    holder.SaveableStateProvider(at.key) {
                        when (val p = at.page) {
                            null -> when (at.tab) {
                                Tab.BODY -> BodyScreen(vm)
                                Tab.TRAIN -> TrainScreen(vm)
                                Tab.STATUS -> StatusScreen(vm)
                                Tab.ACTIVITY -> ActivityScreen(vm)
                            }
                            Page.Picker -> PickerScreen(vm)
                            Page.Settings -> SettingsScreen(vm, files)
                            Page.History -> HistoryScreen(vm)
                            is Page.ExerciseInfo -> ExerciseScreen(vm, p.id)
                            is Page.MuscleInfo -> MuscleScreen(vm, p.muscle)
                            is Page.Summary -> SummaryScreen(vm, p.workoutId)
                        }
                    }
                }
            }
        }
        // Text scrolling under the clock turns to frost instead of colliding with it.
        Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).hazeEffect(haze, frost(18.dp)) { inputScale = HazeInputScale.Auto })
        AnimatedVisibility(
            page == null && !typing, Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(iosSpring(.42)) { it } + fadeIn(iosSpring(.3)), exit = slideOutVertically(iosSpring(.36)) { it } + fadeOut(iosSpring(.25)),
        ) { NavBar(vm, haze, Modifier.sides().padding(bottom = bar)) }
    }
}

/** Height the floating tab bar takes, with its margins. */
private val BAR = 78.dp

@Composable
private fun phoneBar() = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

/** Live blur in the app's color. Before Android 12 it falls back to a plain tint. */
@Composable
private fun frost(radius: androidx.compose.ui.unit.Dp) = HazeStyle(
    backgroundColor = C.void, tints = listOf(HazeTint(C.void.copy(alpha = .5f)), HazeTint(C.panel)), blurRadius = radius, noiseFactor = .02f, fallbackTint = HazeTint(C.sheet.copy(alpha = .94f)),
)

/** A floating bar of frosted glass. The highlight slides to the open tab. Sliding a finger along the bar carries it, and letting go opens the tab under it. */
@Composable
private fun NavBar(vm: AppModel, haze: HazeState, modifier: Modifier) {
    // Where the highlight is, counted in tabs. Only drawing reads it, so sliding redraws the bar without rebuilding it.
    val pill = remember { Animatable(vm.tab.ordinal.toFloat()) }
    var under by remember { mutableStateOf<Tab?>(null) } // the tab below a sliding finger
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(vm.tab, under == null) { if (under == null) pill.animateTo(vm.tab.ordinal.toFloat(), iosSpring(.38, .12, .001f)) }
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).pointerInput(vm) {
            fun follow(x: Float) {
                val edge = 5.dp.toPx()
                val at = ((x - edge) / (size.width - 2 * edge) * Tab.entries.size - .5f).coerceIn(0f, Tab.entries.size - 1f)
                val t = Tab.entries[at.roundToInt()]
                if (t != (under ?: vm.tab)) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                under = t
                scope.launch { pill.animateTo(at, iosSpring(.16, end = .001f)) }
            }
            detectHorizontalDragGestures(
                onDragStart = { follow(it.x) },
                onDragEnd = { under?.let { if (it != vm.tab) vm.goTab(it) }; under = null },
                onDragCancel = { under = null },
            ) { c, _ -> c.consume(); follow(c.position.x) }
        }.clip(Pill).hazeEffect(haze, frost(26.dp)) { inputScale = HazeInputScale.Auto }.glass(Pill)
            .padding(5.dp).pillAt(Tab.entries.size, { pill.value }) { C.glow.copy(alpha = .22f) },
    ) {
        Tab.entries.forEach { t ->
            val on = (under ?: vm.tab) == t
            val lit by animateFloatAsState(if (on) 1f else 0f, iosSpring(.3), label = "tab")
            val tint = androidx.compose.ui.graphics.lerp(C.dim, C.glow, lit.coerceIn(0f, 1f))
            Column(
                Modifier.weight(1f).tap(Role.Tab) { vm.goTab(t) }.semantics { selected = vm.tab == t }.padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(when (t) { Tab.BODY -> Ico.body; Tab.TRAIN -> Ico.train; Tab.ACTIVITY -> Ico.steps; Tab.STATUS -> Ico.status }, null, tint = tint, modifier = Modifier.size(24.dp))
                Text(t.label, style = T.small, color = if (on) C.text else C.dim, maxLines = 1)
            }
        }
    }
}
