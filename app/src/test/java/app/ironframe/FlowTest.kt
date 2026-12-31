package app.ironframe

import kotlinx.coroutines.runBlocking
import androidx.compose.ui.graphics.toArgb
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/** Drives the real app the way a person would and saves a picture of each screen to build/shots. */
abstract class FlowBase {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    protected val store get() = (ui.activity.application as App).store

    protected fun shot(name: String) {
        ui.waitForIdle()
        val v = ui.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        ui.runOnUiThread { v.draw(Canvas(b)) }
        File("build/shots").mkdirs()
        File("build/shots/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    protected fun tap(t: String) = ui.onAllNodesWithText(t).onFirst().performClick()
    protected fun nav(t: Tab) = ui.onNode(hasText(t.label) and SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Tab)).performClick()

    protected fun setUp() {
        shot("01-setup")
        ui.onAllNodes(hasSetTextAction())[0].performTextInput("165")
        ui.onAllNodes(hasSetTextAction())[1].performTextInput("62")
        ui.onNodeWithText("Male").performScrollTo().performClick()
        ui.onNodeWithText("New to it").performScrollTo().performClick()
        shot("02-setup-bottom")
        ui.onNodeWithText("Start").performScrollTo().performClick()
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi", application = App::class)
class LogFlowTest : FlowBase() {
    @Test fun logAWorkoutAndSeeItNextTime() {
        setUp()
        shot("03-body-empty")
        tap("Start a workout")
        shot("04-picker")
        ui.onAllNodes(hasSetTextAction())[0].performTextInput("squat")
        val names = ui.onAllNodes(hasText("Squat", substring = true) and hasClickAction() and !hasSetTextAction())
        names.onFirst().assert(hasText("Barbell Back Squat")).assertIsDisplayed()
        ui.onNodeWithContentDescription("Clear search").performClick()
        ui.onAllNodes(hasSetTextAction())[0].performTextInput("barbell back squat")
        ui.onNodeWithText("Barbell Back Squat").performClick()
        ui.onNodeWithContentDescription("Weight for set 1").performTextInput("60")
        ui.onNodeWithContentDescription("Reps for set 1").performTextInput("8")
        ui.onNodeWithContentDescription("Fill set 2 from last time").performClick()
        ui.onNodeWithContentDescription("Weight for set 3").performTextInput("62.5")
        shot("05-logging")
        assertNotNull(store.draft)
        ui.onNodeWithText("Finish with 2 sets").performClick()
        ui.onNodeWithText("Finish anyway").performClick()
        ui.mainClock.advanceTimeBy(3000)
        shot("06-summary")
        assertNull(store.draft)
        assertEquals(listOf(SetEntry(60.0, 8), SetEntry(60.0, 8)), store.workouts().single().exercises.single().sets)
        tap("Done")
        shot("07-body-first-workout")

        // Next time: last numbers are shown and one tap repeats them.
        nav(Tab.TRAIN)
        shot("08-train")
        tap("Barbell Back Squat")
        ui.onNodeWithText("60\u00A0kg\u00A0×\u00A08   60\u00A0kg\u00A0×\u00A08").assertExists()
        ui.onNodeWithContentDescription("Fill set 1 from last time").performClick()
        ui.onNodeWithText("Finish with 1 set").assertExists()
        shot("09-last-time")
        ui.activityRule.scenario.recreate()
        nav(Tab.TRAIN)
        ui.onNodeWithText("Finish with 1 set").assertExists()
        tap("Discard")
        ui.onAllNodesWithText("Discard").onLast().performClick()
        assertNull(store.draft)

        ui.onNodeWithText("All workouts").performClick()
        ui.onNodeWithContentDescription("Delete workout").performClick()
        ui.onNodeWithText("Delete").performClick()
        assertTrue(store.workouts().isEmpty())
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi", application = App::class)
class HistoryFlowTest : FlowBase() {
    @Test fun halfAYearOfHistory() {
        val today = LocalDate.now()
        val leg = listOf("barbell_back_squat", "seated_leg_curl", "leg_extension", "seated_calf_raise")
        val back = listOf("lat_pulldown", "d_handle_cable_row", "barbell_deadlift", "barbell_skull_crusher", "single_arm_cable_pushdown", "dumbbell_curl")
        val push = listOf("barbell_bench_press", "parallel_bar_dip", "dumbbell_lateral_raise")
        val cat = (ui.activity.application as App).catalog
        (leg + back + push).forEach { if (cat[it] == null) println("MISSING $it") }
        fun day(ids: List<String>, w: Int, d: Long) = Workout(0, today.minusDays(d), ids.filter { cat[it] != null }.map { LoggedExercise(it, List(4) { SetEntry(20.0 + w, 8 + w % 4) }) })
        store.profile = Profile(165.0, Sex.MALE, false, null, false, today.minusDays(185))
        store.saveBodyWeight(BodyWeight(today.minusDays(185), 60.0)); store.saveBodyWeight(BodyWeight(today.minusDays(5), 63.0))
        for (w in 0 until 26) {
            store.saveWorkout(day(leg, w, 2L + (25 - w) * 7))
            store.saveWorkout(day(back, w, 1L + (25 - w) * 7))
            if (w < 21) store.saveWorkout(day(push, w, 3L + (25 - w) * 7))
        }
        // Fresh model reads what was stored.
        ui.activity.viewModelStore.clear(); ui.activityRule.scenario.recreate(); ui.activity.viewModelStore.clear()
        ui.activityRule.scenario.recreate()
        ui.mainClock.advanceTimeBy(2000)
        shot("20-body-six-months")
        nav(Tab.STATUS); shot("21-status")
        tap("Legs"); ui.mainClock.advanceTimeBy(1000); shot("22-status-legs")
        ui.onNodeWithText("Hamstrings").performScrollTo().performClick(); shot("23-muscle")
        ui.onAllNodesWithText("Seated Leg Curl").onFirst().performClick(); shot("24-exercise")
        ui.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Your history")); shot("25-exercise-history")
        nav2History(); shot("26-history")
        ui.onAllNodesWithContentDescription("Edit workout").onFirst().performClick(); shot("27-edit")

        val before = store.workouts()
        val text = store.exportJson()
        store.importJson(text)
        assertEquals(before.map { it.date to it.exercises }, store.workouts().map { it.date to it.exercises })
        assertTrue(runCatching { store.importJson("{}") }.isFailure)
        assertEquals(before.size, store.workouts().size)
    }

    private fun nav2History() {
        repeat(2) { ui.onNodeWithContentDescription("Back").performClick() }
        nav(Tab.STATUS); ui.onNodeWithText("All workouts").performScrollTo()
        // Clear of the floating tab bar, as a person would scroll it.
        ui.onAllNodes(hasScrollAction()).onFirst().performTouchInput { swipeUp() }; ui.waitForIdle()
        ui.onNodeWithText("All workouts").performClick()
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi", application = App::class)
class TrickyInputTest : FlowBase() {
    @Test fun trickyInput() {
        setUp()
        // Backing out of the picker leaves no half-started workout behind.
        tap("Start a workout"); ui.onNodeWithContentDescription("Back").performClick(); assertNull(store.draft)
        tap("Start a workout")
        ui.onAllNodes(hasSetTextAction())[0].performTextInput("a"); ui.onAllNodes(hasSetTextAction())[0].performTextInput("ssisted pull up")
        ui.onNodeWithText("Assisted Pull-Up Machine").performClick()
        val w = ui.onNodeWithContentDescription("Weight for set 1"); val r = ui.onNodeWithContentDescription("Reps for set 1")
        r.performTextInput("8")
        ui.onNodeWithText("Enter a set to finish").assertExists()
        "25".forEach { w.performTextInput("$it") }
        tap("Add exercise")
        ui.onAllNodes(hasSetTextAction())[0].assert(hasText("Search, like squat or d bar row"))
        ui.onAllNodes(hasSetTextAction())[0].performTextInput("dip")
        ui.onNodeWithText("Dip").performClick()
        ui.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasContentDescription("Switch between added weight and assistance"))
        val dipW = ui.onAllNodesWithContentDescription("Weight for set 1").onLast()
        dipW.performClick()
        ui.onAllNodesWithContentDescription("Switch between added weight and assistance").onFirst().performClick()
        "10".forEach { dipW.performTextInput("$it") }
        ui.onAllNodesWithContentDescription("Reps for set 1").onLast().performTextInput("6")
        shot("10-tricky")

        // Switching the whole app to pounds keeps the open workout's real weights.
        nav(Tab.STATUS); ui.onNodeWithContentDescription("Settings").performClick()
        ui.onNodeWithText("lb").performScrollTo().performClick(); shot("11-settings")
        ui.onNodeWithText("Save changes").performScrollTo().performClick()
        nav(Tab.TRAIN); ui.onNodeWithText("Finish with 2 sets").performClick()
        val sets = store.workouts().single().exercises.map { it.sets.single() }
        assertEquals(-25.0, sets[0].weightKg, 0.01); assertEquals(-10.0, sets[1].weightKg, 0.01)
        assertEquals(62.0, store.bodyWeights().single().kg, 0.05)

        // A slip like 1000 is questioned before it is saved.
        tap("Done"); tap("Start a workout")
        ui.onAllNodes(hasSetTextAction())[0].performTextInput("barbell back squat")
        ui.onNodeWithText("Barbell Back Squat").performClick()
        ui.onNodeWithContentDescription("Weight for set 1").performTextInput("1000")
        ui.onNodeWithContentDescription("Reps for set 1").performTextInput("5")
        ui.onNodeWithText("Finish with 1 set").performClick()
        ui.onNodeWithText("Is this right?").assertExists()
        shot("12-odd")
        assertEquals(1, store.workouts().size)
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi", application = App::class)
class TapBodyTest : FlowBase() {
    @Test fun tappingTheBodyPicksTheMuscle() {
        setUp()
        val front = ui.onNodeWithContentDescription("Front of the body, colored by muscle condition")
        front.performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 141f / 400, height * 520f / 880)) }
        ui.onNodeWithText("Quads").assertExists()
        shot("13-picked")
        val app = ui.activity.application as App
        app.activitySource = object : ActivitySource {
            override suspend fun status() = HealthStatus.ON
            override suspend fun earliest(today: LocalDate) = today.minusDays(400)
            override suspend fun pulse() = Pulse(64, java.time.Instant.now().minusSeconds(300))
            override suspend fun days(from: LocalDate, today: LocalDate) =
                generateSequence(from) { it.plusDays(1) }.takeWhile { it <= today }.map { DayActivity(it, if (it == today) 9400 else 2000 + (it.toEpochDay() * 7919 % 18000), 45, 310.0, 45, 900, true, 431, 48, 71) }.toList()
        }
        ui.activity.viewModelStore.clear(); ui.activityRule.scenario.recreate(); ui.activity.viewModelStore.clear(); ui.activityRule.scenario.recreate()
        // Steps load off the main thread, which can take a moment on a busy computer.
        ui.waitUntil(20_000) { ui.onAllNodesWithText("9,400").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("9,400").performScrollTo().assertExists()
        shot("14-activity")
        ui.onNodeWithText("64 bpm").assertExists(); ui.onNodeWithText("5 min ago").assertExists(); ui.onNodeWithText("7 h 11 min").assertExists()
        nav(Tab.ACTIVITY); ui.waitForIdle(); shot("14b-day")
        // Sliding right goes back through single days, and the numbers follow.
        fun steps(d: LocalDate) = (2000 + (d.toEpochDay() * 7919 % 18000)).grouped()
        val today = LocalDate.now()
        val bar = { d: Long -> ui.onNode(hasContentDescription(Span.DAY.name(today.minusDays(d)), substring = true)) }
        bar(0).assert(isSelected())
        bar(0).performTouchInput { swipeRight(centerX, centerX + width * 3f, 600) }
        ui.waitForIdle(); bar(0).assertDoesNotExist(); shot("14f-slid")
        bar(4).performClick(); ui.waitForIdle(); bar(4).assert(isSelected()); ui.onNodeWithText(steps(today.minusDays(4))).assertExists()
        ui.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToIndex(20); ui.waitForIdle(); bar(22).performClick(); ui.waitForIdle()
        ui.onNodeWithText("Today").performClick(); ui.waitForIdle(); bar(0).assert(isSelected()); ui.onNodeWithText("9,400").assertExists()
        ui.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToIndex(394); ui.waitForIdle(); bar(400).performClick(); ui.waitForIdle()
        ui.onNodeWithText(steps(today.minusDays(400))).assertExists(); shot("14g-oldest")
        ui.onNodeWithText("Today").performClick(); ui.waitForIdle(); bar(0).assert(isSelected()); ui.onNodeWithText("9,400").assertExists()
        for (t in listOf("Week", "Month", "Year")) { ui.onNodeWithText(t).performClick(); shot("14c-$t") }
        ui.onNodeWithText("Calories").performClick(); shot("14d-year-kcal")
        ui.onNodeWithText("Day").performClick(); shot("14d-day-kcal")
        ui.onNodeWithText("Add your birth year").performScrollTo(); shot("14e-birth")
        nav(Tab.STATUS); ui.onNodeWithContentDescription("Settings").performClick()
        shot("15-color")
        ui.onNodeWithContentDescription("Green").performClick(); ui.waitForIdle(); shot("15b-green")
        assertEquals(0xFF6FE0A0.toInt(), store.accent)
        ui.onNodeWithContentDescription("Color hue").performTouchInput { down(center); moveBy(androidx.compose.ui.geometry.Offset(width * .1f, 0f)); up() }
        assertNotEquals(0xFF6FE0A0.toInt(), store.accent)
        // The body model follows the app color until its own colors are picked.
        assertNull(store.model); val auto = BodyColors.current
        ui.onNodeWithText("Opposites").performScrollTo(); shot("16-model"); ui.onNodeWithText("Opposites").performClick(); ui.waitForIdle()
        assertNotEquals(auto, BodyColors.current); assertEquals(BodyColors.current.x.toArgb() to BodyColors.current.y.toArgb(), store.model)
        ui.onNodeWithContentDescription("Color X, Halfway").performScrollTo().performClick(); ui.waitForIdle()
        val y = BodyColors.current.y
        ui.onNodeWithContentDescription("Color X Red").performScrollTo().performClick(); ui.waitForIdle()
        assertEquals(0xFFFF7A7A.toInt() to y.toArgb(), store.model)
        ui.onNodeWithContentDescription("Color Y, Maxed out").performScrollTo().performClick(); ui.waitForIdle()
        ui.onNodeWithContentDescription("Color Y Cyan").performScrollTo().performClick(); ui.waitForIdle()
        ui.onNodeWithContentDescription("Color Y hue").performScrollTo().performTouchInput { down(center); moveBy(androidx.compose.ui.geometry.Offset(width * .1f, 0f)); moveBy(androidx.compose.ui.geometry.Offset(width * .1f, 0f)); up() }; ui.waitForIdle()
        assertEquals(0xFFFF7A7A.toInt(), store.model!!.first); assertNotEquals(0xFF5FD6E8.toInt(), store.model!!.second); assertEquals(store.model!!.second, BodyColors.current.y.toArgb())
        shot("16b-model-own")
        // A restored backup keeps them, and the first pair goes back to following the app color.
        store.importJson(store.exportJson()); assertEquals(0xFFFF7A7A.toInt(), store.model!!.first)
        ui.onNodeWithText("Neighbors").performScrollTo().performClick(); ui.waitForIdle(); assertNull(store.model); assertEquals(Palette.current.pairs[0].second, BodyColors.current)
        ui.onNodeWithText("Opposites").performClick(); ui.waitForIdle()
        ui.onNodeWithText("Turn on automatic backup").performScrollTo(); shot("15-backup")
        ui.onNodeWithContentDescription("Back").performClick(); ui.waitForIdle(); nav(Tab.BODY); ui.waitForIdle(); shot("15c-home-custom")
        ui.runOnUiThread { Palette.current = Palette(Palette.DEFAULT); BodyColors.picked = null }
    }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = App::class)
class AutoBackupTest {
    @Test fun rewritesTheSameFileAndRemembersFailures() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<App>()
        val b = app.autoBackup
        val file = File(app.filesDir, "copy.json")
        app.getSharedPreferences("backup", 0).edit().putString("uri", android.net.Uri.fromFile(file).toString()).commit()
        b.changed(); assertTrue(b.pending)
        assertTrue(b.write("a much longer first version")); assertFalse(b.pending); assertNotNull(b.last)
        assertTrue(b.write("short")); assertEquals("short", file.readText())
        app.getSharedPreferences("backup", 0).edit().putString("uri", "content://gone/file").commit()
        b.changed(); assertFalse(b.write("x")); assertTrue(b.pending)
        b.stop(); assertNull(b.uri); assertFalse(b.pending)
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi", application = App::class)
class BackupOnOpenTest : FlowBase() {
    /** Each opening saves one backup, after the health sync, so the file already holds the new steps. */
    @Test fun everyOpeningSavesOneBackupAfterTheSync() {
        val app = ui.activity.application as App; val file = File(app.filesDir, "auto.json"); val today = LocalDate.now()
        store.profile = Profile(165.0, Sex.MALE, false, null, false, today.minusDays(9)); store.saveBodyWeight(BodyWeight(today, 62.0))
        var walked = 1111L; var broken = false; val gate = kotlinx.coroutines.sync.Mutex()
        app.activitySource = object : ActivitySource {
            override suspend fun status() = HealthStatus.ON
            override suspend fun earliest(today: LocalDate) = today.minusDays(3)
            override suspend fun pulse(): Pulse? = null
            override suspend fun days(from: LocalDate, today: LocalDate): List<DayActivity> { if (broken) error("Health Connect is down"); gate.lock(); gate.unlock(); return listOf(DayActivity(today, walked, 0)) }
        }
        app.getSharedPreferences("backup", 0).edit().putString("uri", android.net.Uri.fromFile(file).toString()).commit()
        fun settle() { repeat(40) { org.robolectric.shadows.ShadowLooper.idleMainLooper(); ui.waitForIdle(); Thread.sleep(25) } }
        fun open() { ui.activity.viewModelStore.clear(); ui.activityRule.scenario.recreate(); settle() }
        fun saved() = org.json.JSONObject(file.readText()).getJSONArray("steps").toString()
        // Nothing logged yet: an empty app must not write over an older backup.
        open(); assertFalse(file.exists())
        store.saveWorkout(Workout(0, today, listOf(LoggedExercise("barbell_back_squat", listOf(SetEntry(60.0, 8))))))
        // While the sync is still running, no backup yet.
        walked = 2222L; runBlocking { gate.lock() }; open(); assertFalse(file.exists())
        gate.unlock(); settle(); assertTrue(saved(), "2222" in saved())
        // The once-a-minute sync doesn't save again.
        file.delete(); org.robolectric.shadows.ShadowLooper.idleMainLooper(130, java.util.concurrent.TimeUnit.SECONDS); settle(); assertFalse(file.exists())
        // Leaving and coming back does, with the newer steps.
        walked = 3333L; ui.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED); ui.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED); settle()
        assertTrue(saved(), "3333" in saved())
        // A failing health sync doesn't stop the backup.
        file.delete(); broken = true; open(); assertTrue(file.exists())
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi", application = App::class)
class SlideNavTest : FlowBase() {
    private fun button(t: Tab) = ui.onNode(hasText(t.label) and SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Tab))
    private fun open() = Tab.entries.single { t -> runCatching { button(t).assertIsSelected() }.isSuccess }

    /** A slide along the bar only changes the page when the finger lifts. */
    @Test fun slidingAlongTheBarOpensTheTabUnderTheFinger() {
        setUp(); ui.waitForIdle(); assertEquals(Tab.BODY, open())
        val step = { n: Float -> { s: androidx.compose.ui.test.TouchInjectionScope -> repeat(8) { _ -> s.moveBy(androidx.compose.ui.geometry.Offset(s.width * n / 8, 0f)) } } }
        button(Tab.BODY).performTouchInput { down(center); step(2f)(this) }
        ui.waitForIdle(); shot("40-sliding"); assertEquals(Tab.BODY, open())
        ui.onRoot().performTouchInput { up() }; ui.waitForIdle(); assertEquals(Tab.entries[2], open()); shot("41-slid")
        // Held still first, past the far end, and back past the start.
        button(Tab.entries[2]).performTouchInput { down(center); advanceEventTime(900); step(4f)(this); up() }; ui.waitForIdle(); assertEquals(Tab.entries[3], open())
        button(Tab.entries[3]).performTouchInput { down(center); step(-6f)(this); up() }; ui.waitForIdle(); assertEquals(Tab.BODY, open())
        // There and back again, and a slide the phone interrupts: nothing changes.
        button(Tab.BODY).performTouchInput { down(center); step(2f)(this); step(-2f)(this); up() }; ui.waitForIdle(); assertEquals(Tab.BODY, open())
        button(Tab.BODY).performTouchInput { down(center); step(2f)(this); cancel() }; ui.waitForIdle(); assertEquals(Tab.BODY, open()); shot("42-cancelled")
        // Taps still work, also right after a slide.
        for (t in Tab.entries.reversed()) { nav(t); ui.waitForIdle(); assertEquals(t, open()) }
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi", application = App::class)
class LeakTest : FlowBase() {
    /** Closing the app must let go of the whole screen. */
    @Test fun nothingKeepsAClosedScreenAlive() {
        setUp()
        for (tab in Tab.entries) { nav(tab); ui.waitForIdle() }
        ui.onNodeWithContentDescription("Settings").performClick(); ui.waitForIdle()
        val old = java.lang.ref.WeakReference(ui.activity)
        ui.activityRule.scenario.recreate(); ui.waitForIdle()
        for (i in 1..30) { if (old.get() == null) break; System.gc(); System.runFinalization(); org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(50) }
        assertNull("the old screen is still in memory", old.get())
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h851dp-xxhdpi", application = App::class)
class MotionTest : FlowBase() {
    private fun frame(name: String) {
        val v = ui.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        ui.runOnUiThread { v.draw(Canvas(b)) }
        File("build/shots/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun slidesAndBackSwipes() {
        setUp()
        val back = ui.activity.onBackPressedDispatcher
        fun swipe(p: Float) = androidx.activity.BackEventCompat(0f, 500f, p, androidx.activity.BackEventCompat.EDGE_LEFT)
        fun ui(f: () -> Unit) = ui.runOnUiThread(f)
        ui.waitForIdle(); ui.mainClock.autoAdvance = false
        nav(Tab.TRAIN); ui.mainClock.advanceTimeBy(130); frame("30-tab-moving")
        // Changing your mind halfway goes straight to the newest tab.
        nav(Tab.STATUS); ui.mainClock.advanceTimeBy(100); frame("31-tab-again"); ui.mainClock.advanceTimeBy(1500)
        ui.onNodeWithContentDescription("Settings").performClick(); ui.mainClock.advanceTimeBy(130); frame("32-push")
        // A back swipe that starts before the page has settled, then lets go early: the page stays.
        ui { back.dispatchOnBackStarted(swipe(0f)) }; ui.mainClock.advanceTimeBy(50)
        ui { back.dispatchOnBackProgressed(swipe(.4f)) }; ui.mainClock.advanceTimeBy(50); frame("33-swipe")
        ui { back.dispatchOnBackCancelled() }; ui.mainClock.advanceTimeBy(1500)
        ui.onNodeWithText("App color").assertIsDisplayed(); ui.onNodeWithText("Level").assertDoesNotExist()
        // A full swipe closes it.
        ui { back.dispatchOnBackStarted(swipe(0f)) }; ui.mainClock.advanceTimeBy(50)
        ui { back.dispatchOnBackProgressed(swipe(.7f)) }; ui.mainClock.advanceTimeBy(50)
        ui { back.onBackPressed() }; ui.mainClock.advanceTimeBy(1500)
        ui.onNodeWithText("App color").assertDoesNotExist(); ui.onNodeWithText("Level").assertIsDisplayed()
    }
}

class PaletteTest {
    /** Whatever is picked, text on buttons stays readable and a better trained muscle always looks brighter. */
    @Test fun everyColorStaysReadable() {
        fun androidx.compose.ui.graphics.Color.lum(): Double { fun f(v: Float) = if (v <= .04045f) v / 12.92 else Math.pow((v + .055) / 1.055, 2.4)
            return .2126 * f(red) + .7152 * f(green) + .0722 * f(blue) }
        fun contrast(a: Double, b: Double) = (maxOf(a, b) + .05) / (minOf(a, b) + .05)
        for (h in 0 until 360 step 15) for (s in listOf(0f, .3f, .7f, 1f)) for (v in listOf(0f, .4f, .8f, 1f)) {
            val p = Palette(androidx.compose.ui.graphics.Color.hsv(h.toFloat(), s, v)); val at = "$h $s $v"
            assertTrue(at, contrast(p.glow.lum(), p.onGlow.lum()) > 4.5); assertTrue(at, contrast(p.glow.lum(), p.sheet.lum()) > 4.5)
            assertTrue(at, contrast(p.sheet.lum(), 1.0) > 9)
            // Every suggested pair gets brighter with training, and its two colors are easy to tell apart.
            assertEquals(4, p.pairs.map { it.second }.distinct().size)
            for ((name, m) in p.pairs) {
                m.ramp.zipWithNext { a, b -> assertTrue("$at $name", Lch.of(b).l > Lch.of(a).l - .002) }
                assertTrue("$at $name", Lch.of(m.y).l - Lch.of(m.x).l > .12)
            }
        }
        val c = Lch.of(Palette.DEFAULT).color(); assertEquals(Palette.DEFAULT.red, c.red, .01f); assertEquals(Palette.DEFAULT.blue, c.blue, .01f)
    }

    /** Untrained is a dark shade of X, halfway is exactly X, maxed out is exactly Y, with no jumps on the way. */
    @Test fun modelColorsHitXAndY() {
        fun hsv(h: Int, s: Float, v: Float) = androidx.compose.ui.graphics.Color.hsv(h.toFloat() % 360, s, v)
        for (h in 0 until 360 step 30) for (turn in 0 until 360 step 15) for (s in listOf(0f, .5f, 1f)) for (v in listOf(0f, .6f, 1f)) {
            val m = BodyColors(hsv(h, s, v), hsv(h + turn, 1f, 1f)); val at = "$h $turn $s $v"
            assertEquals(at, m.x, m.ramp[50]); assertEquals(at, m.y, m.ramp[100])
            if (Lch.of(hsv(h, s, v)).l >= .45) assertEquals(at, hsv(h, s, v), m.x)
            val a = Lch.of(m.ramp[0]); val x = Lch.of(m.x); assertEquals(at, .33, a.l, .01)
            if (a.c > .03) assertTrue(at, kotlin.math.abs((a.h - x.h + 540) % 360 - 180) < 6)
            m.ramp.zipWithNext { p, q ->
val a1 = Lch.of(p); val b1 = Lch.of(q); val turnBy = Math.toRadians(a1.h - b1.h)
                val d = Math.sqrt((a1.l - b1.l) * (a1.l - b1.l) + a1.c * a1.c + b1.c * b1.c - 2 * a1.c * b1.c * Math.cos(turnBy)); assertTrue("$at jump $d", d < .035)
            }
        }
    }
}

class StepsTest {
    private val today = LocalDate.of(2026, 12, 30)
    @Test fun scoresAndPeriods() {
        assertEquals(33.0, stepScore(2000), .5); assertEquals(80.0, stepScore(8000), .5); assertEquals(98.0, stepScore(20000), .5)
        fun entries(l: List<DayActivity>) = l.map { DayEntry(it.date, it, Burn()) }
        val days = entries(listOf(DayActivity(today.minusDays(2), 20000, 30), DayActivity(today.minusDays(1), 2000, 0), DayActivity(today, 100, 0), DayActivity(LocalDate.of(2025, 5, 1), 5000, 0)))
        val week = stepPeriods(days, Span.WEEK, today, java.time.DayOfWeek.MONDAY)
        assertEquals(88, week.size); assertEquals(22100, week.last().steps)
        // The unfinished day counts in the total but not in the average.
        assertEquals(11000, week.last().average); assertEquals((stepScore(20000) + stepScore(2000)) / 2, week.last().score, 1e-9)
        val daily = stepPeriods(days, Span.DAY, today, java.time.DayOfWeek.MONDAY)
        assertEquals(609, daily.size); assertEquals(5000, daily.first().steps); assertEquals(20000, daily[606].steps)
        val year = stepPeriods(days, Span.YEAR, today, java.time.DayOfWeek.MONDAY)
        assertEquals(listOf(0L, 0L, 5000L, 22100L), year.map { it.steps })
        assertEquals(100, stepPeriods(days, Span.DAY, today, java.time.DayOfWeek.MONDAY).last().average)
    }

    @Test fun calories() {
        val p = Profile(165.0, Sex.MALE, false, null, false, today, 2000)
        // Mifflin-St Jeor by hand: 620 + 1031.25 - 130 + 5
        assertEquals(1526.25, restingPerDay(p, 62.0, today)!!, .01)
        // 10,000 steps of 68.3 cm is 6.83 km, at 31 kcal per km.
        val walk = burnFor(p, 62.0, today, DayActivity(today, 10000, 0), 0)
        assertEquals(211.8, walk.walking, .5); assertEquals(walk.resting + walk.walking, walk.total, 1e-9)
        // 20 sets is an hour of lifting at 2.5 MET above resting.
        assertEquals(155.0, burnFor(p, 62.0, today, null, 20).training, .01)
        // The watch's own lifting session replaces the guess, and its steps aren't counted twice.
        val w = burnFor(p, 62.0, today, DayActivity(today, 10000, 60, 300.0, 60, 1000, true), 20)
        assertEquals(0.0, w.training, 0.0); assertEquals(300 - 1526.25 / 24, w.tracked, .01); assertEquals(walk.walking * .9, w.walking, .01)
        // A tracked run doesn't hide the lifting.
        assertEquals(155.0, burnFor(p, 62.0, today, DayActivity(today, 0, 30, 300.0, 30, 0, false), 20).training, .01)
        // No birth year: active calories only, and half a day has half the resting calories.
        assertEquals(0.0, burnFor(p.copy(birthYear = null), 62.0, today, null, 0).total, 0.0)
        assertEquals(1526.25 / 2, burnFor(p, 62.0, today, null, 0, .5).resting, .01)
        val e = dayEntries(p, listOf(BodyWeight(today.minusDays(9), 60.0), BodyWeight(today, 62.0)), listOf(DayActivity(today.minusDays(1), 5000, 0)),
            listOf(Workout(1, today.minusDays(3), listOf(LoggedExercise("barbell_back_squat", List(4) { SetEntry(60.0, 8) })))), today, 1.0)
        assertEquals(listOf(3L, 1L, 0L), e.map { java.time.temporal.ChronoUnit.DAYS.between(it.date, today) })
        assertEquals(30.0, e[0].burn.training, .01)
        val week = stepPeriods(e, Span.YEAR, today, java.time.DayOfWeek.MONDAY).last()
        assertEquals(e.sumOf { it.burn.total }, week.burn.total, 1e-6); assertEquals(3, week.burnDays); assertEquals(1, week.days)
    }
}

/** Opens a database made by version 1.0 and checks nothing is lost. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = App::class)
class UpgradeTest {
    @Test fun version1DataSurvives() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<App>()
        val s = Store(app, "old.db")
        s.saveBodyWeight(BodyWeight(LocalDate.of(2026, 1, 1), 62.0))
        s.saveWorkout(Workout(0, LocalDate.of(2026, 1, 1), listOf(LoggedExercise("barbell_back_squat", listOf(SetEntry(60.0, 8))))))
        s.writableDatabase.execSQL("DROP TABLE activity"); s.writableDatabase.version = 1; s.close()
        val n = Store(app, "old.db")
        assertEquals(1, n.workouts().size); assertTrue(n.steps().isEmpty())
        val day = DayActivity(LocalDate.of(2026, 1, 2), 2000, 5, 310.5, 45, 900, true, 431, 48, 71)
        n.saveSteps(listOf(day))
        n.profile = Profile(165.0, Sex.MALE, false, null, false, LocalDate.of(2026, 1, 1), 2000)
        n.importJson(n.exportJson()); assertEquals(day, n.steps().single()); assertEquals(2000, n.profile!!.birthYear); assertEquals(1, n.workouts().size)
    }
}
