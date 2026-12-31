package app.ironframe

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

const val LB_PER_KG = 1 / 0.45359237

enum class Sex(val label: String) { MALE("Male"), FEMALE("Female"), UNSPECIFIED("Skip") }

/** What someone had already built before the first logged workout. */
data class Seed(val months: Double, val sessionsPerWeek: Map<Group, Double>, val bestLifts: List<BestLift> = emptyList())
data class BestLift(val exerciseId: String, val weightKg: Double, val reps: Int)

data class Profile(
    val heightCm: Double, val sex: Sex, val useLb: Boolean, val seed: Seed?,
    val imperialHeight: Boolean, val startDate: LocalDate, val birthYear: Int? = null,
) {
    val unit get() = if (useLb) "lb" else "kg"
    fun show(kg: Double) = trimNumber(if (useLb) kg * LB_PER_KG else kg)
    fun toKg(entered: Double) = if (useLb) entered / LB_PER_KG else entered
}

/** Up to two decimals, no trailing zeros. */
fun trimNumber(v: Double): String {
    val r = Math.round(v * 100) / 100.0
    return if (r == Math.floor(r)) r.toLong().toString() else r.toString()
}

data class BodyWeight(val date: LocalDate, val kg: Double)
data class SetEntry(val weightKg: Double, val reps: Int)
data class LoggedExercise(val exerciseId: String, val sets: List<SetEntry>)
data class Workout(val id: Long, val date: LocalDate, val exercises: List<LoggedExercise>)

/** Everything lives in one SQLite file on the phone. */
class Store(ctx: Context, name: String? = "ironframe.db") : SQLiteOpenHelper(ctx, name, null, 2) {
    override fun onConfigure(db: SQLiteDatabase) = db.setForeignKeyConstraintsEnabled(true)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE kv(k TEXT PRIMARY KEY, v TEXT NOT NULL)")
        db.execSQL("CREATE TABLE bodyweight(day INTEGER PRIMARY KEY, kg REAL NOT NULL)")
        db.execSQL("CREATE TABLE workout(id INTEGER PRIMARY KEY AUTOINCREMENT, day INTEGER NOT NULL)")
        db.execSQL(
            "CREATE TABLE entry(id INTEGER PRIMARY KEY AUTOINCREMENT, workout INTEGER NOT NULL REFERENCES workout(id) ON DELETE CASCADE, " +
                "ex_pos INTEGER NOT NULL, set_pos INTEGER NOT NULL, exercise TEXT NOT NULL, kg REAL NOT NULL, reps INTEGER NOT NULL)"
        )
        db.execSQL("CREATE INDEX entry_workout ON entry(workout)")
        createSteps(db)
    }

    private fun createSteps(db: SQLiteDatabase) =
        db.execSQL("CREATE TABLE activity(day INTEGER PRIMARY KEY, steps INTEGER NOT NULL, json TEXT NOT NULL)")

    override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) { if (from < 2) createSteps(db) }

    private fun <T> Cursor.rows(f: Cursor.() -> T): List<T> = use { c -> buildList { while (c.moveToNext()) add(c.f()) } }
    private fun <T> tx(f: (SQLiteDatabase) -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        try { return f(db).also { db.setTransactionSuccessful() } } finally { db.endTransaction() }
    }

    private fun get(k: String): String? =
        readableDatabase.rawQuery("SELECT v FROM kv WHERE k=?", arrayOf(k)).rows { getString(0) }.firstOrNull()

    private fun put(db: SQLiteDatabase, k: String, v: String?) {
        if (v == null) db.delete("kv", "k=?", arrayOf(k))
        else db.insertWithOnConflict("kv", null, ContentValues().apply { put("k", k); put("v", v) }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    var profile: Profile?
        get() = get("profile")?.let { profileFrom(JSONObject(it)) }
        set(p) = put(writableDatabase, "profile", p?.let { json(it).toString() })

    /** The workout being entered right now, saved on every keystroke so a closed app loses nothing. */
    var draft: String?
        get() = get("draft")
        set(v) = put(writableDatabase, "draft", v)

    /** The app color picked in settings. */
    var accent: Int?
        get() = get("accent")?.toIntOrNull()
        set(v) = put(writableDatabase, "accent", v?.toString())

    /** The body model's colors X and Y, or null to follow the app color. */
    var model: Pair<Int, Int>?
        get() = get("model")?.split(",")?.mapNotNull(String::toIntOrNull)?.takeIf { it.size == 2 }?.let { it[0] to it[1] }
        set(v) = put(writableDatabase, "model", v?.let { "${it.first},${it.second}" })

    /** Older steps have been copied from Health Connect back to this day. */
    var readBackTo: LocalDate?
        get() = get("readBackTo")?.let(LocalDate::parse)
        set(v) = put(writableDatabase, "readBackTo", v?.toString())

    fun bodyWeights(): List<BodyWeight> = readableDatabase.rawQuery("SELECT day, kg FROM bodyweight ORDER BY day", null)
        .rows { BodyWeight(LocalDate.ofEpochDay(getLong(0)), getDouble(1)) }

    fun saveBodyWeight(w: BodyWeight) = saveBodyWeight(writableDatabase, w)
    private fun saveBodyWeight(db: SQLiteDatabase, w: BodyWeight) {
        db.insertWithOnConflict("bodyweight", null, ContentValues().apply { put("day", w.date.toEpochDay()); put("kg", w.kg) }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteBodyWeight(d: LocalDate) { writableDatabase.delete("bodyweight", "day=?", arrayOf("${d.toEpochDay()}")) }

    fun steps(): List<DayActivity> = readableDatabase.rawQuery("SELECT json FROM activity ORDER BY day", null)
        .rows { activityFrom(JSONObject(getString(0))) }

    fun saveSteps(days: List<DayActivity>) = tx { saveSteps(it, days) }
    private fun saveSteps(db: SQLiteDatabase, days: List<DayActivity>) = days.forEach { d ->
        db.insertWithOnConflict("activity", null, ContentValues().apply { put("day", d.date.toEpochDay()); put("steps", d.steps); put("json", json(d).toString()) }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** Oldest first. */
    fun workouts(): List<Workout> {
        data class Row(val w: Long, val pos: Int, val ex: String, val s: SetEntry)
        val rows = readableDatabase.rawQuery("SELECT workout, ex_pos, exercise, kg, reps FROM entry ORDER BY workout, ex_pos, set_pos", null)
            .rows { Row(getLong(0), getInt(1), getString(2), SetEntry(getDouble(3), getInt(4))) }.groupBy { it.w }
        return readableDatabase.rawQuery("SELECT id, day FROM workout ORDER BY day, id", null).rows {
            val id = getLong(0)
            Workout(id, LocalDate.ofEpochDay(getLong(1)), rows[id].orEmpty().groupBy { it.pos }.values.map { g -> LoggedExercise(g[0].ex, g.map { it.s }) })
        }
    }

    /** Saves a workout and clears the draft together. Id 0 makes a new one. */
    fun saveWorkout(w: Workout, clearDraft: Boolean = true): Long = tx { db ->
        saveWorkout(db, w).also { if (clearDraft) put(db, "draft", null) }
    }

    private fun saveWorkout(db: SQLiteDatabase, w: Workout): Long {
        val v = ContentValues().apply { put("day", w.date.toEpochDay()) }
        val id = if (w.id == 0L) db.insertOrThrow("workout", null, v) else w.id.also {
            v.put("id", it)
            if (db.update("workout", v, "id=?", arrayOf("$it")) == 0) db.insertOrThrow("workout", null, v)
            db.delete("entry", "workout=?", arrayOf("$it"))
        }
        w.exercises.forEachIndexed { ei, e ->
            e.sets.forEachIndexed { si, s ->
                db.insertOrThrow("entry", null, ContentValues().apply {
                    put("workout", id); put("ex_pos", ei); put("set_pos", si); put("exercise", e.exerciseId)
                    put("kg", s.weightKg); put("reps", s.reps)
                })
            }
        }
        return id
    }

    fun deleteWorkout(id: Long) { writableDatabase.delete("workout", "id=?", arrayOf("$id")) }

    fun exportJson(): String = JSONObject().apply {
        put("app", "ironframe"); put("version", 1)
        profile?.let { put("profile", json(it)) }
        put("bodyWeights", JSONArray(bodyWeights().map { JSONObject().put("date", "${it.date}").put("kg", it.kg) }))
        put("steps", JSONArray(steps().map(::json)))
        put("workouts", JSONArray(workouts().map { w ->
            JSONObject().put("date", "${w.date}").put("exercises", JSONArray(w.exercises.map { e ->
                JSONObject().put("id", e.exerciseId).put("sets", JSONArray(e.sets.map {
                    JSONObject().put("kg", it.weightKg).put("reps", it.reps)
                }))
            }))
        }))
    }.toString(1)

    /** Replaces everything. The file is fully read and checked before anything is deleted. */
    fun importJson(text: String) {
        val o = JSONObject(text)
        require(o.optString("app") == "ironframe") { "Not a PhysiqueUp backup" }
        val p = profileFrom(o.getJSONObject("profile"))
        val weights = o.getJSONArray("bodyWeights").objects().map { BodyWeight(LocalDate.parse(it.getString("date")), it.getDouble("kg")) }
        require(weights.isNotEmpty() && weights.all { it.kg > 0 }) { "No body weight in backup" }
        val workouts = o.getJSONArray("workouts").objects().map { w ->
            Workout(0, LocalDate.parse(w.getString("date")), w.getJSONArray("exercises").objects().map { e ->
                LoggedExercise(e.getString("id"), e.getJSONArray("sets").objects().map { SetEntry(it.getDouble("kg"), it.getInt("reps")) })
            })
        }
        // Backups from version 1.0 have no steps.
        val steps = o.optJSONArray("steps")?.objects().orEmpty().map(::activityFrom)
        tx { db ->
            saveSteps(db, steps)
            db.delete("workout", null, null); db.delete("bodyweight", null, null); db.delete("kv", "k NOT IN (?,?)", arrayOf("accent", "model"))
            put(db, "profile", json(p).toString())
            weights.forEach { saveBodyWeight(db, it) }
            workouts.forEach { saveWorkout(db, it) }
        }
    }

    private fun json(a: DayActivity) = JSONObject().put("date", "${a.date}").put("steps", a.steps).put("minutes", a.exerciseMinutes)
        .put("kcal", a.sessionKcal).put("kcalMinutes", a.sessionMinutes).put("kcalSteps", a.sessionSteps).put("lift", a.liftTracked)
        .put("sleep", a.sleepMinutes).put("heartLow", a.heartLow).put("heartAvg", a.heartAvg)

    private fun activityFrom(o: JSONObject) = DayActivity(
        LocalDate.parse(o.getString("date")), o.getLong("steps"), o.optLong("minutes"), o.optDouble("kcal", 0.0), o.optLong("kcalMinutes"),
        o.optLong("kcalSteps"), o.optBoolean("lift"), o.optLong("sleep"), o.optLong("heartLow"), o.optLong("heartAvg"),
    )

    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }

    private fun json(p: Profile) = JSONObject().put("heightCm", p.heightCm).put("sex", p.sex.name).put("useLb", p.useLb)
        .put("seed", p.seed?.let(::json)).put("imperialHeight", p.imperialHeight).put("startDate", "${p.startDate}").put("birthYear", p.birthYear)

    private fun json(s: Seed) = JSONObject().put("months", s.months)
        .put("sessionsPerWeek", JSONObject().apply { s.sessionsPerWeek.forEach { (g, n) -> put(g.id, n) } })
        .put("bestLifts", JSONArray(s.bestLifts.map { JSONObject().put("exercise", it.exerciseId).put("weight", it.weightKg).put("reps", it.reps) }))

    private fun profileFrom(o: JSONObject) = Profile(
        o.getDouble("heightCm"), Sex.valueOf(o.getString("sex")), o.getBoolean("useLb"), o.optJSONObject("seed")?.let(::seedFrom),
        o.optBoolean("imperialHeight"), LocalDate.parse(o.getString("startDate")),
        o.optInt("birthYear").takeIf { it > 0 },
    )
}

fun seedFrom(o: JSONObject) = Seed(
    o.getDouble("months"),
    o.getJSONObject("sessionsPerWeek").let { f -> f.keys().asSequence().associate { Group.of(it) to f.getDouble(it) } },
    o.optJSONArray("bestLifts")?.let { a -> List(a.length()) { i -> a.getJSONObject(i).let { BestLift(it.getString("exercise"), it.getDouble("weight"), it.getInt("reps")) } } }.orEmpty(),
)
