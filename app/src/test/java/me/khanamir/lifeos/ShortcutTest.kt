package me.khanamir.lifeos

import me.khanamir.lifeos.data.Item
import me.khanamir.lifeos.data.Layout
import me.khanamir.lifeos.data.ShortcutKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutTest {
    private fun pin(id: Long, key: String, x: Int = 0, y: Int = 0) = Item(id, Item.TYPE_SHORTCUT, x, y, 1, 1, kind = key, title = "Studio")

    @Test fun keyKeepsIdsWithBars() {
        val k = ShortcutKey("com.android.chrome", 0, "a|b|https://x.y/?q=1")
        assertEquals(k, ShortcutKey.parse(k.toString()))
        assertNull(ShortcutKey.parse(null)); assertNull(ShortcutKey.parse("clock")); assertNull(ShortcutKey.parse("a|x|b"))
    }
    @Test fun survivesSavingAndAppPruning() {
        val l = Layout(mutableListOf(mutableListOf(pin(1, "p|0|a", 2, 3))), mutableListOf(pin(2, "p|0|b")))
        val r = Layout.fromJson(l.toJson()); r.prune { false }
        assertEquals("Studio", r.pages[0][0].title); assertEquals(2, r.pages[0][0].x)
        assertEquals(setOf(ShortcutKey("p", 0, "a"), ShortcutKey("p", 0, "b")), r.shortcuts())
        r.pruneShortcuts { it.id == "b" }
        assertTrue(r.dock.isEmpty()); assertEquals(1, r.pages[0].size)
    }
    @Test fun goesToTheFirstFreeCellOrANewPage() {
        val l = Layout(mutableListOf(mutableListOf(), mutableListOf(Item.widget("clock", 0, 0, 2, 1))), mutableListOf())
        assertEquals(0, l.place(pin(3, "p|0|a"), 1, 2, 1))      // page 2 is full: back to page 1
        assertEquals(0, l.place(pin(4, "p|0|b"), 1, 2, 1)); assertEquals(1, l.pages[0][1].x)
        assertEquals(2, l.place(pin(5, "p|0|c"), 1, 2, 1))      // both full: a new page
    }
}
