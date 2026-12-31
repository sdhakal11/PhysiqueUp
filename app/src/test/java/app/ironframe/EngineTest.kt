package app.ironframe

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/** Checks the port against the worked examples that came with MODEL.md. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = android.app.Application::class)
class EngineTest {
    private fun read(n: String) = File("src/main/assets/data/$n").readText()
    private val config = ModelConfig(JSONObject(read("model-constants.json")), JSONObject(read("strength-standards.json")))
    private val catalog = Catalog.parse(listOf("legs-core", "back-biceps", "chest-shoulders-triceps").map { read("exercises-$it.json") })
    private val vectors = JSONObject(File("src/test/resources/model-test-vectors.json").readText())
    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }

    private val frozen = vectors.getJSONObject("exercises").let { o ->
        val rows = o.keys().asSequence().map { o.getJSONObject(it) }.onEach {
            if (!it.has("name")) it.put("name", it.getString("id")); if (!it.has("group")) it.put("group", "legs"); if (!it.has("family")) it.put("family", "x")
        }.toList()
        Catalog.parse(listOf(JSONArray(rows).toString()))
    }

    private fun profile(o: JSONObject) = Profile(
        o.getDouble("heightCm"), Sex.valueOf(o.getString("sex").uppercase()), false, o.optJSONObject("seed")?.let(::seedFrom), false, LocalDate.parse(o.getString("startDate")),
    )
    private fun weights(o: JSONObject) = o.getJSONArray("bodyweights").let { a -> List(a.length()) { BodyWeight(LocalDate.parse(a.getJSONArray(it).getString(0)), a.getJSONArray(it).getDouble(1)) } }
    private fun workouts(a: JSONArray) = a.objects().mapIndexed { i, w ->
        Workout(i + 1L, LocalDate.parse(w.getString("date")), w.getJSONArray("entries").objects().map { e ->
            LoggedExercise(e.getString("exercise"), e.getJSONArray("sets").let { s -> List(s.length()) { SetEntry(s.getJSONArray(it).getDouble(0), s.getJSONArray(it).getInt(1)) } })
        })
    }

    @Test fun matchesEveryWorkedScenario() {
        val engine = Engine(config, frozen::get)
        val scenarios = vectors.getJSONArray("scenarios").objects()
        assertTrue(scenarios.size >= 8)
        for (s in scenarios) {
            val p = s.getJSONObject("profile")
            val got = engine.replay(profile(p), weights(p), workouts(s.getJSONArray("workouts")), LocalDate.parse(s.getString("today")))
            val want = s.getJSONObject("expected")
            for (m in Muscle.entries) {
                val at = "${s.getString("name")}: ${m.id}"
                assertEquals("$at condition", want.getJSONObject("condition").getDouble(m.id), got[m].condition, 1e-4)
                assertEquals("$at peak", want.getJSONObject("peak").getDouble(m.id), got[m].peak, 1e-4)
                assertEquals("$at exp", want.getJSONObject("exp").getDouble(m.id), got[m].exp, 1e-9)
            }
        }
    }

    @Test fun levels() = vectors.getJSONObject("functions").getJSONArray("level").objects().forEach {
        val l = Engine(config, frozen::get).level(it.getDouble("exp"), it.getInt("muscles")); val o = it.getJSONArray("out")
        assertEquals(o.getInt(0), l.level); assertEquals(o.getDouble(1), l.into, 1e-9); assertEquals(o.getDouble(2), l.need, 1e-9)
    }

    @Test fun twoWorkoutsOnOneDaySplitTheDaysExp() {
        val e = Engine(config, catalog::get); val d = LocalDate.of(2026, 1, 5)
        val p = Profile(165.0, Sex.MALE, false, null, false, d); val bw = listOf(BodyWeight(d, 62.0))
        fun w(id: Long, x: String) = Workout(id, d, listOf(LoggedExercise(x, List(4) { SetEntry(60.0, 8) })))
        val r = e.replay(p, bw, listOf(w(1, "barbell_back_squat"), w(2, "leg_extension")), d)
        assertEquals(r[Muscle.QUADS].exp, r.gains.values.sumOf { it[Muscle.QUADS]?.exp ?: 0.0 }, 1e-9)
        assertEquals(r[Muscle.QUADS].condition, r.gains.getValue(2L).getValue(Muscle.QUADS).after, 0.05)
        assertNull(r.gains.getValue(2L)[Muscle.GLUTE_MAX])
    }

    @Test fun catalogIsUsable() {
        assertTrue(catalog.exercises.size >= 180)
        for (e in catalog.exercises) { assertTrue(e.id, e.muscles.isNotEmpty()); assertEquals(e.id, e.id in config.timed, e.timed); assertEquals(e.id, e.id in config.assisted, e.assisted) }
        for (m in Muscle.entries) assertTrue(m.id, catalog.bestFor(m).isNotEmpty())
        // The owner's own exercises must be findable by the words they used.
        for (q in listOf("squat", "hamstring curl", "abductor", "adductor", "leg extension", "seated calf raise", "lat pull down", "d bar row", "close grip row", "deadlift", "barbell skull crusher", "dips", "single arm cable pull down"))
            assertTrue(q, catalog.exercises.any { it.matches(q) })
    }
}
