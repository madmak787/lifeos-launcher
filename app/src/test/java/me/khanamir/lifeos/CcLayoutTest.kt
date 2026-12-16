package me.khanamir.lifeos

import me.khanamir.lifeos.feed.CcLayout
import org.junit.Assert.assertEquals
import org.junit.Test

class CcLayoutTest {
    @Test fun smallTilesFillRowsOfFour() = assertEquals(listOf(listOf(0, 1, 2, 3), listOf(4)), CcLayout.pack(List(5) { false }))
    @Test fun wideTakesTwoAndGapIsFilled() {
        // torch(1) ringer(2) dnd(2) rotate(1) location(1) hotspot(1): dnd doesn't fit row 1, so rotate fills the gap
        assertEquals(listOf(listOf(0, 1, 3), listOf(2, 4, 5)), CcLayout.pack(listOf(false, true, true, false, false, false)))
    }
    @Test fun allWide() = assertEquals(listOf(listOf(0, 1), listOf(2)), CcLayout.pack(listOf(true, true, true)))
    @Test fun empty() = assertEquals(emptyList<List<Int>>(), CcLayout.pack(emptyList()))
    @Test fun everyTileOnce() {
        val w = listOf(true, false, true, true, false, false, true, false)
        val rows = CcLayout.pack(w)
        assertEquals(w.indices.toList(), rows.flatten().sorted())
        rows.forEach { r -> org.junit.Assert.assertTrue(r.map { if (w[it]) 2 else 1 }.sum() <= 4) }
    }
}
