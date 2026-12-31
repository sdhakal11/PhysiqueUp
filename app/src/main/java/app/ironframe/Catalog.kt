package app.ironframe

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

enum class Group(val id: String, val label: String) {
    LEGS("legs", "Legs"), ARMS("arms", "Arms"), CHEST("chest", "Chest"),
    BACK("back", "Back"), SHOULDERS("shoulders", "Shoulders"), CORE("core", "Core");

    val muscles get() = Muscle.entries.filter { it.group == this }

    companion object {
        fun of(id: String) = entries.first { it.id == id }
    }
}

enum class Muscle(val id: String, val label: String, val where: String, val group: Group) {
    QUADS("quads", "Quads", "Front of thigh", Group.LEGS),
    HAMSTRINGS("hamstrings", "Hamstrings", "Back of thigh", Group.LEGS),
    GLUTE_MAX("glute_max", "Glutes", "Main glute muscle", Group.LEGS),
    GLUTE_MED("glute_med", "Abductors", "Side of hip", Group.LEGS),
    ADDUCTORS("adductors", "Adductors", "Inner thigh", Group.LEGS),
    CALF_GASTROC("calves_gastroc", "Upper calf", "Gastrocnemius", Group.LEGS),
    CALF_SOLEUS("calves_soleus", "Lower calf", "Soleus", Group.LEGS),
    BICEPS("biceps", "Biceps", "Front of upper arm", Group.ARMS),
    BRACHIALIS("brachialis", "Brachialis", "Under the biceps", Group.ARMS),
    TRI_LONG("triceps_long", "Triceps, long head", "Inner back of arm", Group.ARMS),
    TRI_LAT("triceps_lateral_medial", "Triceps, side heads", "Outer back of arm", Group.ARMS),
    FOREARMS("forearms", "Forearms", "Grip and wrist", Group.ARMS),
    CHEST_UPPER("chest_upper", "Upper chest", "Collarbone area", Group.CHEST),
    CHEST_MID("chest_mid_lower", "Mid and lower chest", "Main chest", Group.CHEST),
    LATS("lats", "Lats", "Sides of back", Group.BACK),
    UPPER_BACK("upper_back", "Upper back", "Between shoulder blades", Group.BACK),
    UPPER_TRAPS("upper_traps", "Upper traps", "Neck to shoulder", Group.BACK),
    LOWER_BACK("lower_back", "Lower back", "Along the spine", Group.BACK),
    DELT_FRONT("delt_front", "Front delts", "Front of shoulder", Group.SHOULDERS),
    DELT_SIDE("delt_side", "Side delts", "Side of shoulder", Group.SHOULDERS),
    DELT_REAR("delt_rear", "Rear delts", "Back of shoulder", Group.SHOULDERS),
    ABS("abs", "Abs", "Front of core", Group.CORE),
    OBLIQUES("obliques", "Obliques", "Sides of core", Group.CORE);

    companion object {
        private val byId = entries.associateBy { it.id }
        fun of(id: String): Muscle? = byId[id]
    }
}

enum class LoadType { EXTERNAL, BODYWEIGHT_PLUS, PER_HAND, PER_SIDE }

data class Exercise(
    val id: String,
    val name: String,
    val aliases: List<String>,
    val group: Group,
    val equipment: String,
    val family: String,
    val loadType: LoadType,
    val bodyweightFraction: Double,
    val muscles: Map<Muscle, Double>,
    val note: String,
    val evidence: String,
    val sources: List<String>,
) {
    val equipmentLabel get() = when (equipment) {
        "smith" -> "Smith machine"
        else -> equipment.replaceFirstChar { it.uppercase() }
    }
    /** Held or carried: the reps box takes seconds, and no one-rep max is worked out. */
    val timed get() = id in TIMED
    /** The machine takes weight away, so what is typed is stored as a negative. */
    val assisted get() = id.startsWith("assisted")
    val perLeg get() = PER_LEG.any { it in id }
    val repsLabel get() = if (timed) "seconds" else if (perLeg) "reps per leg" else "reps"
    /** Can be logged with no weight at all. */
    val weightOptional get() = loadType == LoadType.BODYWEIGHT_PLUS && !assisted
    val weightLabel get() = when (loadType) {
        LoadType.EXTERNAL -> if (equipment == "barbell") "incl. bar" else ""
        LoadType.BODYWEIGHT_PLUS -> if (assisted) "of help" else "added"
        LoadType.PER_HAND -> if (equipment == "dumbbell") "per hand" else "per arm"
        LoadType.PER_SIDE -> "per side"
    }
    /** Hardest-worked first. */
    val ranked get() = muscles.entries.sortedByDescending { it.value }

    private val haystack = (listOf(name, equipmentLabel, group.label) + aliases + muscles.filter { it.value >= 0.5 }.keys.map { it.label })
        .joinToString(" ").normalized()

    /** The query is exactly this exercise's name or one of its nicknames. */
    fun isCalled(query: String) = query.normalized().let { q -> q.isNotEmpty() && (listOf(name) + aliases).any { it.normalized() == q } }

    fun matches(query: String) = query.normalized().split(" ").all { it.isEmpty() || haystack.contains(it) }
}

private val TIMED = setOf("plank", "side_plank", "dead_hang", "farmer_carry")
private val PER_LEG = listOf("split_squat", "lunge", "step_up", "single_leg", "pistol")

private fun String.normalized() = lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

class Catalog(val exercises: List<Exercise>) {
    private val byId = exercises.associateBy { it.id }
    operator fun get(id: String): Exercise? = byId[id]

    fun siblings(e: Exercise) = exercises.filter { it.family == e.family && it.id != e.id }

    fun bestFor(m: Muscle) = exercises.filter { (it.muscles[m] ?: 0.0) >= 0.5 }
        .sortedWith(compareByDescending<Exercise> { it.muscles[m] }.thenBy { e -> e.muscles.values.sum() })

    companion object {
        private val files = listOf("legs-core", "back-biceps", "chest-shoulders-triceps")

        fun load(ctx: Context) = parse(files.map { f ->
            ctx.assets.open("data/exercises-$f.json").bufferedReader().use { it.readText() }
        })

        fun parse(texts: List<String>): Catalog {
            val seen = LinkedHashMap<String, Exercise>()
            for (t in texts) {
                val arr = JSONArray(t)
                for (i in 0 until arr.length()) exercise(arr.getJSONObject(i)).let { seen.putIfAbsent(it.id, it) }
            }
            return Catalog(seen.values.sortedBy { it.name })
        }

        private fun exercise(o: JSONObject): Exercise {
            val m = o.getJSONObject("muscles")
            val muscles = LinkedHashMap<Muscle, Double>()
            for (k in m.keys()) Muscle.of(k)?.let { muscles[it] = m.getDouble(k).coerceIn(0.0, 1.0) }
            return Exercise(
                id = o.getString("id"), name = o.getString("name"), aliases = o.optJSONArray("aliases").strings(),
                group = Group.of(o.getString("group")), equipment = o.getString("equipment"), family = o.getString("family"),
                loadType = LoadType.valueOf(o.getString("loadType").uppercase()),
                bodyweightFraction = o.optDouble("bodyweightFraction", 0.0), muscles = muscles,
                note = o.optString("variationNote")
                    .replace("Enter the help weight as a negative number.", "Enter the help weight shown on the machine."), evidence = o.optString("evidence", "inferred"),
                sources = o.optJSONArray("sources").strings(),
            )
        }

        private fun JSONArray?.strings() = if (this == null) emptyList() else List(length()) { getString(it) }
    }
}
