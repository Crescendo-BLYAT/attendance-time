package com.attendancetime.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MatcherTest {
    private fun person(name: String, like: Float, axis: Int) = Person(name, name, "", "", "regular", listOf(FloatArray(8).also { it[0] = like; it[axis] = kotlin.math.sqrt(1 - like * like) }))
    private val look = FloatArray(8).also { it[0] = 1f }
    private fun match(vararg p: Person) = when (val r = Matcher(p.toList()).match(look)) { is Matcher.Known -> r.person.name; Matcher.Unknown -> "stranger"; Matcher.Unsure -> "unsure" }

    @Test fun listedTwiceIsStillCounted() {
        assertEquals("Ann", match(person("Ann", 0.52f, 1), person("Unknown-7", 0.55f, 2)))
        assertEquals("Ann", match(person("Unknown-7", 0.50f, 1), person("Ann", 0.55f, 2), person("Unknown-9", 0.54f, 3)))
        assertEquals("Unknown-2", match(person("Unknown-10", 0.55f, 1), person("Unknown-2", 0.52f, 2)))
    }

    @Test fun twoNamedPeopleAreNeverGuessed() = assertEquals("unsure", match(person("Ann", 0.55f, 1), person("Bea", 0.52f, 2)))

    @Test fun ordinaryCases() {
        assertEquals("Ann", match(person("Ann", 0.60f, 1), person("Bea", 0.30f, 2)))
        assertEquals("Unknown-7", match(person("Ann", 0.40f, 1), person("Unknown-7", 0.80f, 2)))
        assertEquals("unsure", match(person("Ann", 0.44f, 1), person("Unknown-7", 0.49f, 2)))
        assertEquals("unsure", match(person("Ann", 0.42f, 1)))
        assertEquals("stranger", match(person("Ann", 0.20f, 1)))
        assertTrue(Matcher(emptyList()).match(look) is Matcher.Unknown)
    }
}
