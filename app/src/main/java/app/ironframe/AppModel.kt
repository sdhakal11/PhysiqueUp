package app.ironframe

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import android.net.Uri
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.WeekFields
import java.util.Locale

class App : Application() {
    val store by lazy { Store(this) }
    val catalog by lazy { Catalog.load(this) }
    val body by lazy { BodyArt.load(this) }
    val engine by lazy { Engine(ModelConfig.load(this), catalog::get) }

    val autoBackup by lazy { AutoBackup(this) }
    /** Replaced in tests. */
    var activitySource: ActivitySource = HealthConnectSource(this)

    override fun onCreate() {
        super.onCreate()
        store.accent?.let { Palette.current = Palette(androidx.compose.ui.graphics.Color(it)); Palette.settled = Palette.current }
        BodyColors.picked = store.model?.let { (x, y) -> BodyColors(androidx.compose.ui.graphics.Color(x), androidx.compose.ui.graphics.Color(y)) }
    }
}

/** What is typed so far. Text stays text so a half-typed "62." is never rewritten. */
data class DraftSet(val weight: String = "", val reps: String = "")
data class DraftExercise(val exerciseId: String, val sets: List<DraftSet>)
data class Draft(val workoutId: Long, val date: LocalDate, val exercises: List<DraftExercise>)

enum class Tab(val label: String) { BODY("Home"), TRAIN("Train"), ACTIVITY("Activity"), STATUS("Status") }

sealed interface Page {
    data object Picker : Page
    data object Settings : Page
    data class ExerciseInfo(val id: String) : Page
    data class MuscleInfo(val muscle: Muscle) : Page
    data class Summary(val workoutId: Long) : Page
    data object History : Page
}

data class LastTime(val date: LocalDate, val sets: List<SetEntry>)

class AppModel(app: Application) : AndroidViewModel(app) {
    private val store = (app as App).store
    val catalog = (app as App).catalog
    val body = (app as App).body
    val engine = (app as App).engine

    var today by mutableStateOf(LocalDate.now()); private set
    var profile by mutableStateOf(store.profile); private set
    var weights by mutableStateOf(store.bodyWeights()); private set
    var workouts by mutableStateOf(store.workouts()); private set
    var draft by mutableStateOf(store.draft?.let { runCatching { readDraft(it) }.getOrNull() }); private set
    var progress by mutableStateOf(replay()); private set

    var tab by mutableStateOf(Tab.BODY)
    val pages = mutableStateListOf<Page>()

    val bodyWeight get() = weights.lastOrNull()

    private fun replay(): Progress = profile?.let { engine.replay(it, weights, workouts, today) } ?: Progress.EMPTY

    // ---- steps ----
    private val source = (app as App).activitySource
    var health by mutableStateOf<HealthStatus?>(null); private set
    /** Daily totals, oldest first. Kept in the database, since Health Connect limits how far back it can be read. */
    var steps by mutableStateOf(emptyList<DayActivity>()); private set
    private var loaded = false

    /** Every day with steps, a workout or both, plus today. */
    var days by mutableStateOf(entries()); private set
    /** What the Activity page shows, worked out ahead of time and away from the screen's thread. */
    var periods by mutableStateOf(periodsOf(days)); private set
    private fun periodsOf(d: List<DayEntry>) = WeekFields.of(Locale.getDefault()).firstDayOfWeek.let { first -> Span.entries.associateWith { stepPeriods(d, it, today, first) } }
    private suspend fun recount() {
        val (d, p) = withContext(Dispatchers.Default) { entries().let { it to periodsOf(it) } }
        days = d; periods = p
    }

    private fun entries(): List<DayEntry> = profile?.let {
        dayEntries(it, weights, steps, workouts, today, java.time.LocalTime.now().toSecondOfDay() / 86400.0)
    }.orEmpty()

    private val syncing = Mutex()
    private suspend fun sync(full: Boolean) = syncing.withLock {
        // A hiccup in Health Connect must never break the workout log.
        try {
            if (!loaded) { steps = withContext(Dispatchers.IO) { store.steps() }; loaded = true; recount() }
            val s = source.status()
            if (s == HealthStatus.ON) {
                // Trackers can sync late, so opening the app always reads the last week again.
                val limit = source.earliest(today)
                val known = steps.lastOrNull()?.date ?: today
                keep(source.days(maxOf(limit, if (full) known.minusDays(7) else today), today))
            }
            recount()
            health = s
            if (s == HealthStatus.ON) {
                source.pulse()?.let { pulse = it }
                if (full) readOlder()
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { }
    }

    private suspend fun keep(new: List<DayActivity>) {
        val changed = withContext(Dispatchers.Default) { val old = steps.associateBy { it.date }; new.filter { old[it.date] != it } }
        if (changed.isNotEmpty()) steps = withContext(Dispatchers.IO) { store.saveSteps(changed); store.steps() }
    }

    /** Older days come in pieces, newest first. Each piece is saved, so closing the app midway only pauses it. */
    private suspend fun readOlder() {
        val limit = source.earliest(today)
        var done = store.readBackTo ?: today
        while (done > limit) {
            val from = maxOf(limit, done.minusDays(60))
            keep(source.days(from, done))
            done = from; store.readBackTo = done
            recount()
        }
    }

    /** The newest pulse in Health Connect. */
    var pulse by mutableStateOf<Pulse?>(null); private set
    /** The newest night on record. */
    val lastSleep get() = steps.lastOrNull { it.sleepMinutes > 0 }

    /**
     * Runs only while the app is on screen and is cancelled the moment it leaves, so nothing works in the background.
     * Opening reads the last week and then updates the backup file once. After that only today is read, once a minute.
     */
    suspend fun syncWhileOpen() {
        refreshDay(); retryBackup(); sync(true); saveBackup()
        while (true) { delay(60_000); refreshDay(); sync(false) }
    }

    // ---- automatic backup ----
    private val auto = (app as App).autoBackup
    data class BackupState(val on: Boolean, val last: LocalDateTime?, val failed: Boolean)
    var backup by mutableStateOf(BackupState(auto.uri != null, auto.last, auto.pending)); private set

    /** True if the first copy was written. */
    suspend fun startBackup(u: Uri): Boolean = withContext(Dispatchers.IO) {
        writing.withLock { runCatching { auto.choose(u); auto.write(store.exportJson()) }.getOrDefault(false).also { if (!it) auto.stop() } }
    }.also { showBackup() }

    fun stopBackup() { auto.stop(); showBackup() }
    private fun showBackup() { backup = BackupState(auto.uri != null, auto.last, auto.pending) }

    fun retryBackup() { if (auto.pending) saveBackup() }

    // One at a time, so an older copy can never land on top of a newer one.
    private val writing = Mutex()
    private fun saveBackup() {
        // An emptied app never replaces a good backup.
        if (auto.uri == null || workouts.isEmpty()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { writing.withLock { runCatching { auto.write(store.exportJson()) } } }
            showBackup()
        }
    }

    private fun refresh() {
        weights = store.bodyWeights()
        workouts = store.workouts()
        profile = store.profile
        progress = replay()
        viewModelScope.launch { recount() }
        auto.changed()
        retryBackup()
    }

    /** Called whenever the app comes to the front, so fading is right after midnight. */
    fun refreshDay(now: LocalDate = LocalDate.now()) {
        if (now != today) { today = now; progress = replay(); viewModelScope.launch { recount() } }
    }

    fun open(p: Page) { if (pages.lastOrNull() != p) pages += p }
    fun back() { pages.removeLastOrNull() }
    fun goTab(t: Tab) { pages.clear(); tab = t }

    // ---- color ----
    /** Follows the finger. [save] once it lifts. */
    fun color(c: androidx.compose.ui.graphics.Color, save: Boolean) {
        Palette.current = Palette(c)
        if (save) { Palette.settled = Palette.current; store.accent = c.toArgb() }
    }

    /** Null goes back to following the app color. */
    fun bodyColors(c: BodyColors?, save: Boolean) {
        BodyColors.picked = c
        if (save) store.model = c?.let { it.x.toArgb() to it.y.toArgb() }
    }

    // ---- profile ----
    fun saveProfile(p: Profile, bodyWeightKg: Double) {
        refreshDay()
        val old = profile
        // Numbers already typed in the open workout keep their meaning when the unit changes.
        if (old != null && old.useLb != p.useLb) draft?.let { d ->
            updateDraft(d.copy(exercises = d.exercises.map { e -> e.copy(sets = e.sets.map { s ->
                s.weight.replace(',', '.').toDoubleOrNull()?.let { s.copy(weight = p.show(old.toKg(it))) } ?: s
            }) }))
        }
        store.profile = p
        if (bodyWeight?.kg != bodyWeightKg) {
            // No workout has used the last entry yet, so this is a correction of it.
            val last = bodyWeight?.date?.takeIf { d -> workouts.none { !it.date.isBefore(d) } }
            store.saveBodyWeight(BodyWeight(last ?: today, bodyWeightKg))
        }
        refresh()
    }

    fun deleteBodyWeight(w: BodyWeight) { if (weights.size > 1) { store.deleteBodyWeight(w.date); refresh() } }

    fun export() = store.exportJson()
    fun import(text: String): Boolean = runCatching { store.importJson(text) }.isSuccess.also { if (it) { draft = null; steps = store.steps(); refresh() } }

    // ---- logging ----
    private fun updateDraft(d: Draft?) { draft = d; store.draft = d?.let(::writeDraft) }

    fun discardDraft() = updateDraft(null)
    fun setDate(d: LocalDate) = draft?.let { updateDraft(it.copy(date = d)) }

    fun addExercise(id: String) {
        refreshDay()
        val d = draft ?: Draft(0, today, emptyList())
        if (d.exercises.any { it.exerciseId == id }) return
        val count = lastTime(id)?.sets?.size ?: 3
        updateDraft(d.copy(exercises = d.exercises + DraftExercise(id, List(count) { DraftSet() })))
    }

    fun removeExercise(id: String) = draft?.let { d ->
        val left = d.exercises.filter { it.exerciseId != id }
        updateDraft(if (left.isEmpty() && d.workoutId == 0L) null else d.copy(exercises = left))
    }

    fun editSets(id: String, f: (List<DraftSet>) -> List<DraftSet>) = draft?.let { d ->
        updateDraft(d.copy(exercises = d.exercises.map { if (it.exerciseId == id) it.copy(sets = f(it.sets)) else it }))
    }

    /** The latest session of this exercise before the one being entered. */
    fun lastTime(id: String): LastTime? {
        val d = draft
        return workouts.lastOrNull { w ->
            w.id != d?.workoutId && (d == null || !w.date.isAfter(d.date)) && w.exercises.any { it.exerciseId == id }
        }?.let { w -> LastTime(w.date, w.exercises.filter { it.exerciseId == id }.flatMap { it.sets }) }
    }

    fun parse(id: String, s: DraftSet): SetEntry? {
        val p = profile ?: return null
        val reps = s.reps.toIntOrNull()?.takeIf { it in 1..(if (catalog[id]?.timed == true) 999 else 200) } ?: return null
        val optional = catalog[id]?.weightOptional == true
        val w = s.weight.replace(',', '.')
        val entered = if (w.isBlank()) (if (optional) 0.0 else return null) else w.toDoubleOrNull() ?: return null
        val kg = p.toKg(entered) * if (catalog[id]?.assisted == true) -1 else 1
        // Negative means a machine or band is helping, only for bodyweight moves.
        val floor = if (catalog[id]?.loadType == LoadType.BODYWEIGHT_PLUS) -200.0 else 0.0
        if (kg < floor || kg > 700 || kg == 0.0 && !optional && (catalog[id]?.bodyweightFraction ?: 0.0) == 0.0) return null
        return SetEntry(kg, reps)
    }

    val readySets get() = draft?.exercises?.sumOf { e -> e.sets.count { parse(e.exerciseId, it) != null } } ?: 0
    /** Rows with something typed that can't be saved as it stands. */
    val brokenSets get() = draft?.exercises?.sumOf { e ->
        e.sets.count { (it.weight.isNotBlank() || it.reps.isNotBlank()) && parse(e.exerciseId, it) == null }
    } ?: 0

    /** Sets that look like typing slips, worded for the person. */
    fun oddSets(): List<String> {
        val d = draft ?: return emptyList(); val p = profile ?: return emptyList(); val bw = bodyWeight?.kg ?: return emptyList()
        return d.exercises.flatMap { x ->
            val e = catalog[x.exerciseId] ?: return@flatMap emptyList()
            val earlier = workouts.filter { it.id != d.workoutId }.map { w -> w.exercises.filter { it.exerciseId == e.id }.flatMap { it.sets } }.filter { it.isNotEmpty() }
            x.sets.mapNotNull { parse(e.id, it) }.filter { engine.suspicious(e, it, p, bw, earlier) }.map { "${e.name}, ${p.show(it, e)}" }
        }.distinct()
    }

    fun finish() {
        val d = draft ?: return
        val done = d.exercises.map { e -> LoggedExercise(e.exerciseId, e.sets.mapNotNull { parse(e.exerciseId, it) }) }.filter { it.sets.isNotEmpty() }
        if (done.isEmpty()) return
        val id = store.saveWorkout(Workout(d.workoutId, d.date, done))
        draft = null
        refresh()
        pages.clear()
        tab = Tab.BODY
        open(Page.Summary(id))
    }

    fun edit(w: Workout) {
        val p = profile ?: return
        if (draft?.workoutId == w.id) return goTab(Tab.TRAIN)
        updateDraft(Draft(w.id, w.date, w.exercises.groupBy { it.exerciseId }.map { (id, es) ->
            DraftExercise(id, es.flatMap { it.sets }.map { s ->
                DraftSet(if (s.weightKg == 0.0 && catalog[id]?.weightOptional == true) "" else p.show(if (catalog[id]?.assisted == true) -s.weightKg else s.weightKg), "${s.reps}")
            })
        }))
        goTab(Tab.TRAIN)
    }

    fun delete(w: Workout) {
        store.deleteWorkout(w.id)
        if (draft?.workoutId == w.id) updateDraft(null)
        refresh()
    }

    private fun writeDraft(d: Draft) = JSONObject().put("id", d.workoutId).put("date", "${d.date}").put("ex", JSONArray(d.exercises.map { e ->
        JSONObject().put("id", e.exerciseId).put("sets", JSONArray(e.sets.map { JSONObject().put("w", it.weight).put("r", it.reps) }))
    })).toString()

    private fun readDraft(t: String): Draft = JSONObject(t).let { o ->
        fun JSONArray.objects() = List(length()) { getJSONObject(it) }
        Draft(o.getLong("id"), LocalDate.parse(o.getString("date")), o.getJSONArray("ex").objects().map { e ->
            DraftExercise(e.getString("id"), e.getJSONArray("sets").objects().map { DraftSet(it.getString("w"), it.getString("r")) })
        })
    }
}
