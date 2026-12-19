package net.ankio.auto.ui.components.dock

import org.junit.Assert.assertEquals
import org.junit.Test

class DockTrackTest {
    @Test fun fourTabLayoutTracksRtlChangesWithoutMovingTheSelectedDestination() {
        val dock = DockTrack(4, rtl = false)
        assertEquals(2, dock.nearest(dock.at(863f, 148f, 1144f)))
        assertEquals(3, dock.nearest(dock.at(1149f, 148f, 1144f)))
        dock.rtl = true
        assertEquals(2, dock.nearest(dock.at(577f, 148f, 1144f)))
        assertEquals(3, dock.nearest(dock.at(291f, 148f, 1144f)))
    }

    @Test fun tappingOrDraggingToEachCenterResolvesToTheSameMenuItem() {
        for (rtl in listOf(false, true)) {
            val dock = DockTrack(5, rtl)
            for (index in 0..4) {
                val x = 20f + (dock.position(index) + 0.5f) * 64f
                assertEquals(index, dock.nearest(dock.at(x, 20f, 320f)))
            }
        }
    }

    @Test fun overshootStaysOnEndTabsEvenWithInsetsAndMirroring() {
        val dock = DockTrack(5, rtl = true)
        assertEquals(4, dock.nearest(dock.at(-100f, 12f, 360f)))
        assertEquals(0, dock.nearest(dock.at(900f, 12f, 360f)))
        assertEquals(2, dock.nearest(dock.at(192f, 12f, 360f)))
    }

    @Test fun nearestSlotChangesAtTheActualTouchBoundary() {
        val dock = DockTrack(5, rtl = false)
        assertEquals(0, dock.nearest(dock.at(68.9f, 5f, 320f)))
        assertEquals(1, dock.nearest(dock.at(69.1f, 5f, 320f)))
        assertEquals(4, dock.nearest(dock.at(268f, 5f, 320f)))
    }
}
