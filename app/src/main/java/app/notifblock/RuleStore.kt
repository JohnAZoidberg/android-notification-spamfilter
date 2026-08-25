package app.notifblock

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Rules persisted as one JSON document in filesDir/rules.json (atomic
 * tmp+rename write). Service and activities share the in-memory cache —
 * everything runs in one process.
 */
object RuleStore {
    @Volatile private var cache: List<Rule>? = null

    private fun file(c: Context) = File(c.filesDir, "rules.json")

    @Synchronized
    fun load(c: Context): List<Rule> {
        cache?.let { return it }
        val f = file(c)
        val rules = if (f.exists()) {
            try {
                fromJson(f.readText())
            } catch (_: Exception) {
                emptyList()
            }
        } else emptyList()
        cache = rules
        return rules
    }

    @Synchronized
    fun save(c: Context, rules: List<Rule>) {
        val f = file(c)
        val tmp = File(f.path + ".tmp")
        tmp.writeText(toJson(rules))
        tmp.renameTo(f)
        cache = rules
    }

    fun upsert(c: Context, rule: Rule) {
        val rules = load(c)
        val updated = if (rules.any { it.id == rule.id })
            rules.map { if (it.id == rule.id) rule else it }
        else rules + rule
        save(c, updated)
    }

    fun delete(c: Context, id: Long) = save(c, load(c).filter { it.id != id })

    fun nextId(c: Context): Long = (load(c).maxOfOrNull { it.id } ?: 0L) + 1

    fun toJson(rules: List<Rule>): String {
        val arr = JSONArray()
        for (r in rules) {
            arr.put(JSONObject().apply {
                put("id", r.id)
                put("name", r.name)
                put("enabled", r.enabled)
                put("mode", r.mode.name)
                put("packages", JSONArray(r.packages))
                put("combinator", r.combinator.name)
                put("conditions", JSONArray().apply {
                    for (cond in r.conditions) put(JSONObject().apply {
                        put("field", cond.field.name)
                        put("matcher", cond.matcher.name)
                        put("pattern", cond.pattern)
                        put("caseSensitive", cond.caseSensitive)
                        put("negate", cond.negate)
                    })
                })
            })
        }
        return JSONObject().put("version", 1).put("rules", arr).toString(2)
    }

    fun fromJson(json: String): List<Rule> {
        val arr = JSONObject(json).getJSONArray("rules")
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val conds = o.getJSONArray("conditions")
            Rule(
                id = o.getLong("id"),
                name = o.getString("name"),
                enabled = o.getBoolean("enabled"),
                mode = RuleMode.valueOf(o.getString("mode")),
                packages = o.getJSONArray("packages").let { p ->
                    (0 until p.length()).map { p.getString(it) }
                },
                combinator = Combinator.valueOf(o.getString("combinator")),
                conditions = (0 until conds.length()).map { j ->
                    val co = conds.getJSONObject(j)
                    Condition(
                        field = Field.valueOf(co.getString("field")),
                        matcher = Matcher.valueOf(co.getString("matcher")),
                        pattern = co.getString("pattern"),
                        caseSensitive = co.getBoolean("caseSensitive"),
                        negate = co.getBoolean("negate"),
                    )
                },
            )
        }
    }
}
