package com.crescendotime.attendancetime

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

    @Test fun namesakesAreToldApartByNumber() {
        val a = Person("a", "Maria Santos", "", "", "regular", emptyList(), num = 12)
        val b = Person("b", "Maria Santos", "", "", "regular", emptyList(), num = 47, was = listOf(52L))
        val c = Person("c", "Nadia Putri", "", "", "regular", emptyList(), num = 100000)
        val s = AppState(people = listOf(a, b, c))
        assertEquals("AT-00012", s.tag(a)); assertEquals("Maria Santos (AT-00047)", s.called(b))
        assertEquals("", s.tag(c)); assertEquals("AT-100000", c.pid)
        for (q in listOf("47", "at-47", "AT-00047", "at 52", "santos")) assertTrue(q, b.finds(q))
        for (q in listOf("4", "at-00012", "nadia")) assertTrue(q, !b.finds(q))
    }
}
