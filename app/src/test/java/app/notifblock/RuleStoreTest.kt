package app.notifblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleStoreTest {

    @Test fun jsonRoundTrip() {
        val rules = listOf(
            Rule(
                id = 1, name = "Amazon deals", enabled = true, mode = RuleMode.BLOCK,
                packages = listOf("com.amazon.mShop.android.shopping"),
                combinator = Combinator.ANY,
                conditions = listOf(
                    Condition(Field.TITLE, Matcher.CONTAINS, "deal"),
                    Condition(Field.CHANNEL_ID, Matcher.EQUALS, "offers", caseSensitive = true),
                    Condition(Field.ANY_TEXT, Matcher.REGEX, "\\d+% off", negate = true),
                ),
            ),
            Rule(id = 2, name = "Mute game entirely", mode = RuleMode.LOG_ONLY,
                packages = listOf("com.some.game")),
        )
        assertEquals(rules, RuleStore.fromJson(RuleStore.toJson(rules)))
    }

    @Test fun emptyListRoundTrip() {
        assertEquals(emptyList<Rule>(), RuleStore.fromJson(RuleStore.toJson(emptyList())))
    }

    @Test fun specialCharactersSurvive() {
        val rules = listOf(
            Rule(3, "quotes \"and\" emoji 🎉", conditions = listOf(
                Condition(Field.TEXT, Matcher.CONTAINS, "50% off\n\"now\"")))
        )
        assertEquals(rules, RuleStore.fromJson(RuleStore.toJson(rules)))
        assertTrue(RuleStore.toJson(rules).contains("version"))
    }
}
