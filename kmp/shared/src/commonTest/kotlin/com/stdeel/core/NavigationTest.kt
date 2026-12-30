package com.stdeel.core

import kotlin.test.*

class NavigationTest {
    @Test fun childPagesSlideInAndBackOut() {
        val parents = mapOf(
            Page.Settings to listOf(Page.Account, Page.Models, Page.Storage),
            Page.Storage to listOf(Page.Logs),
            Page.Models to listOf(Page.Editor),
            Page.Library to listOf(Page.ImportBook, Page.EntryForm, Page.Detail),
            Page.History to listOf(Page.Detail),
            Page.Home to listOf(Page.Answer, Page.History, Page.Models),
            Page.Answer to listOf(Page.History, Page.Models)
        )
        for ((page, children) in parents) {
            val depth = when (page) {
                Page.Home -> 0
                in tabs -> 1
                else -> 2
            }
            val from = Route(page, depth)
            for (child in children) {
                val to = Route(child, depth + 1)
                assertEquals(Direction.Forward, direction(from, to), "Open $child from $page")
                assertEquals(Direction.Back, direction(to, from), "Return to $page from $child")
            }
        }
    }

    @Test fun tabChangeIsIndependentOfStackDepth() {
        for (tab in tabs.drop(1)) {
            val home = Route(Page.Home, 0)
            val other = Route(tab, 1)
            assertEquals(Direction.Tab, direction(home, other))
            assertEquals(Direction.Tab, direction(other, home))
        }
    }
}
