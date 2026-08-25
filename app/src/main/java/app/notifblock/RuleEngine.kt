package app.notifblock

/**
 * Pure rule model + matcher, no Android dependencies so it's unit-testable.
 * First enabled rule that matches wins; rule order is the priority order.
 */

/** The notification fields a rule can look at. */
data class NotificationData(
    val packageName: String,
    val title: String,
    val text: String,
    val subText: String,
    val channelId: String,
)

enum class RuleMode { LOG_ONLY, BLOCK }
enum class Combinator { ALL, ANY }
enum class Field { TITLE, TEXT, CHANNEL_ID, PACKAGE, ANY_TEXT }
enum class Matcher { CONTAINS, EQUALS, STARTS_WITH, REGEX }

data class Condition(
    val field: Field,
    val matcher: Matcher,
    val pattern: String,
    val caseSensitive: Boolean = false,
    val negate: Boolean = false,
) {
    // An invalid regex makes the condition never match, negate included —
    // a broken pattern must not silently become "block everything".
    private val regex: Regex? by lazy {
        if (matcher != Matcher.REGEX) null
        else try {
            Regex(pattern, if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE))
        } catch (_: Exception) {
            null
        }
    }

    fun matches(data: NotificationData): Boolean {
        if (matcher == Matcher.REGEX && regex == null) return false
        val values = when (field) {
            Field.TITLE -> listOf(data.title)
            Field.TEXT -> listOf(data.text)
            Field.CHANNEL_ID -> listOf(data.channelId)
            Field.PACKAGE -> listOf(data.packageName)
            Field.ANY_TEXT -> listOf(data.title, data.text, data.subText)
        }
        val hit = values.any { matchesValue(it) }
        return hit != negate
    }

    private fun matchesValue(value: String): Boolean = when (matcher) {
        Matcher.CONTAINS -> value.contains(pattern, ignoreCase = !caseSensitive)
        Matcher.EQUALS -> value.equals(pattern, ignoreCase = !caseSensitive)
        Matcher.STARTS_WITH -> value.startsWith(pattern, ignoreCase = !caseSensitive)
        Matcher.REGEX -> regex!!.containsMatchIn(value)
    }

    companion object {
        fun isValidPattern(matcher: Matcher, pattern: String): Boolean =
            matcher != Matcher.REGEX || runCatching { Regex(pattern) }.isSuccess
    }
}

data class Rule(
    val id: Long,
    val name: String,
    val enabled: Boolean = true,
    val mode: RuleMode = RuleMode.LOG_ONLY,
    /** Package names this rule is scoped to; empty = all apps. */
    val packages: List<String> = emptyList(),
    val combinator: Combinator = Combinator.ALL,
    val conditions: List<Condition> = emptyList(),
) {
    fun matches(data: NotificationData): Boolean {
        if (!enabled) return false
        if (packages.isNotEmpty() && data.packageName !in packages) return false
        // No conditions: "everything from these apps". Without an app scope
        // either, the rule would match every notification — treat as inert.
        if (conditions.isEmpty()) return packages.isNotEmpty()
        return when (combinator) {
            Combinator.ALL -> conditions.all { it.matches(data) }
            Combinator.ANY -> conditions.any { it.matches(data) }
        }
    }
}

object RuleEngine {
    fun evaluate(rules: List<Rule>, data: NotificationData): Rule? =
        rules.firstOrNull { it.matches(data) }
}
