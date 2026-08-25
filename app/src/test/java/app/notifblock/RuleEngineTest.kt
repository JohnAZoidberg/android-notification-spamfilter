package app.notifblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleEngineTest {

    private val promo = NotificationData(
        packageName = "com.shop.app",
        title = "MEGA SALE today",
        text = "Get 50% off everything, limited deal!",
        subText = "Sponsored",
        channelId = "offers",
    )
    private val message = NotificationData(
        packageName = "com.chat.app",
        title = "Alice",
        text = "are we still on for dinner?",
        subText = "",
        channelId = "messages",
    )

    private fun rule(
        packages: List<String> = emptyList(),
        combinator: Combinator = Combinator.ALL,
        vararg conditions: Condition,
    ) = Rule(1, "test", packages = packages, combinator = combinator, conditions = conditions.toList())

    @Test fun containsIsCaseInsensitiveByDefault() {
        assertTrue(rule(conditions = arrayOf(Condition(Field.TITLE, Matcher.CONTAINS, "sale"))).matches(promo))
        assertFalse(rule(conditions = arrayOf(
            Condition(Field.TITLE, Matcher.CONTAINS, "sale", caseSensitive = true))).matches(promo))
        assertTrue(rule(conditions = arrayOf(
            Condition(Field.TITLE, Matcher.CONTAINS, "SALE", caseSensitive = true))).matches(promo))
    }

    @Test fun equalsAndStartsWith() {
        assertTrue(rule(conditions = arrayOf(Condition(Field.CHANNEL_ID, Matcher.EQUALS, "offers"))).matches(promo))
        assertFalse(rule(conditions = arrayOf(Condition(Field.CHANNEL_ID, Matcher.EQUALS, "offer"))).matches(promo))
        assertTrue(rule(conditions = arrayOf(Condition(Field.TITLE, Matcher.STARTS_WITH, "mega"))).matches(promo))
    }

    @Test fun regexMatching() {
        assertTrue(rule(conditions = arrayOf(
            Condition(Field.TEXT, Matcher.REGEX, "\\d+% off"))).matches(promo))
        assertFalse(rule(conditions = arrayOf(
            Condition(Field.TEXT, Matcher.REGEX, "\\d+% off"))).matches(message))
    }

    @Test fun invalidRegexNeverMatchesEvenNegated() {
        val broken = Condition(Field.TITLE, Matcher.REGEX, "([unclosed")
        assertFalse(rule(conditions = arrayOf(broken)).matches(promo))
        // Negating a broken pattern must not become "match everything".
        assertFalse(rule(conditions = arrayOf(broken.copy(negate = true))).matches(promo))
    }

    @Test fun negate() {
        val notFromAlice = Condition(Field.TITLE, Matcher.EQUALS, "Alice", negate = true)
        assertFalse(rule(conditions = arrayOf(notFromAlice)).matches(message))
        assertTrue(rule(conditions = arrayOf(notFromAlice)).matches(promo))
    }

    @Test fun anyTextSearchesTitleTextAndSubText() {
        assertTrue(rule(conditions = arrayOf(
            Condition(Field.ANY_TEXT, Matcher.CONTAINS, "sponsored"))).matches(promo))
        assertFalse(rule(conditions = arrayOf(
            Condition(Field.ANY_TEXT, Matcher.CONTAINS, "sponsored"))).matches(message))
    }

    @Test fun combinators() {
        val sale = Condition(Field.TITLE, Matcher.CONTAINS, "sale")
        val dinner = Condition(Field.TEXT, Matcher.CONTAINS, "dinner")
        assertFalse(rule(combinator = Combinator.ALL, conditions = arrayOf(sale, dinner)).matches(promo))
        assertTrue(rule(combinator = Combinator.ANY, conditions = arrayOf(sale, dinner)).matches(promo))
        assertTrue(rule(combinator = Combinator.ANY, conditions = arrayOf(sale, dinner)).matches(message))
    }

    @Test fun packageScoping() {
        val sale = Condition(Field.ANY_TEXT, Matcher.CONTAINS, "sale")
        assertTrue(rule(packages = listOf("com.shop.app"), conditions = arrayOf(sale)).matches(promo))
        assertFalse(rule(packages = listOf("com.other.app"), conditions = arrayOf(sale)).matches(promo))
    }

    @Test fun emptyConditionsBlocksWholeAppButNeverEverything() {
        assertTrue(rule(packages = listOf("com.shop.app")).matches(promo))
        assertFalse(rule(packages = listOf("com.shop.app")).matches(message))
        // No scope and no conditions: inert, not "block the world".
        assertFalse(rule().matches(promo))
    }

    @Test fun disabledRuleNeverMatches() {
        val r = rule(conditions = arrayOf(Condition(Field.TITLE, Matcher.CONTAINS, "sale")))
        assertFalse(r.copy(enabled = false).matches(promo))
    }

    @Test fun firstMatchingRuleWins() {
        val first = Rule(1, "first", conditions = listOf(Condition(Field.TITLE, Matcher.CONTAINS, "sale")))
        val second = Rule(2, "second", conditions = listOf(Condition(Field.CHANNEL_ID, Matcher.EQUALS, "offers")))
        assertEquals(1L, RuleEngine.evaluate(listOf(first, second), promo)?.id)
        assertNull(RuleEngine.evaluate(listOf(first, second), message))
    }
}
