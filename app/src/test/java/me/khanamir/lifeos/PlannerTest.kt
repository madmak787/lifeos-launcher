package me.khanamir.lifeos

import me.khanamir.lifeos.planner.PlannerStore
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PlannerTest {
    private val mem = HashMap<String, String>()
    private val day = LocalDate.of(2026, 12, 24)
    private fun store(d: LocalDate = day) = PlannerStore({ JSONObject(mem[it] ?: "{}") }, { k, v -> mem[k] = v.toString() }, d)

    @Test fun streakCountsBackFromToday() {
        val s = store(); s.setHabits(listOf(PlannerStore.Habit("Run", mutableSetOf())))
        for (k in 0..4) store().toggleHabit(0, day.minusDays(k.toLong()).toString())
        assertEquals(5, store().streak(store().habits()[0]))
        store().toggleHabit(0, day.toString())        // untick today: the streak still counts up to yesterday
        assertEquals(4, store().streak(store().habits()[0]))
    }
    @Test fun scoreUsesOnlyWhatIsSetUp() {
        val s = store(); s.setHabits(emptyList()); s.waterGoal = 4; s.water = 4
        // No tasks, no habits: water (20) done, no line (10) → 20/30
        assertEquals(67, store().score())
        store().line = "Good day"; assertEquals(100, store().score())
        store().setTop3(listOf(PlannerStore.Task("a", true), PlannerStore.Task("b", false)))
        assertEquals(71, store().score())               // (20 + 10 + 40*0.5) / 70
    }
    @Test fun waterAndMoodAreDaily() {
        store().water = 3; assertEquals(3, store().water); assertEquals(0, store(day.plusDays(1)).water)
        store().mood = 4; assertEquals(4, store().mood); assertEquals(-1, store(day.plusDays(1)).mood)
    }
    @Test fun finishingABookShelvesIt() {
        val s = store(); s.bookTitle = "Dune"; s.bookTotal = 400; s.bookPage = 450
        assertEquals(400, store().bookPage)
        store().finishBook(); assertEquals(listOf("Dune"), store().shelf()); assertEquals("", store().bookTitle)
    }
    @Test fun consistencyIsShareOfTicks() {
        store().setHabits(listOf(PlannerStore.Habit("A", mutableSetOf()), PlannerStore.Habit("B", mutableSetOf())))
        for (k in 0 until 30) store().toggleHabit(0, day.minusDays(k.toLong()).toString())
        assertEquals(0.5f, store().consistency(30), 0.001f)
        assertTrue(store().lines(3).isEmpty())
    }

    @Test fun levelsGrowWithXp() {
        val s = store()
        assertEquals(1, s.level(0)); assertEquals(1, s.level(59)); assertEquals(2, s.level(60)); assertEquals(5, s.level(600)); assertEquals(10, s.level(2700))
    }
    @Test fun sleepRoundsToQuarterHours() { store().sleep = 7.4f; assertEquals(7.5f, store().sleep, 0.001f); assertEquals(-1f, store(day.plusDays(1)).sleep, 0.001f) }
}
