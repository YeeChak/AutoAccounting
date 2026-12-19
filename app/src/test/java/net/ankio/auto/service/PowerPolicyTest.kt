package net.ankio.auto.service

import net.ankio.auto.service.ocr.AutoPageIndex
import net.ankio.auto.service.ocr.PageSignature
import net.ankio.auto.service.ocr.PageTextFingerprint
import org.junit.Assert.*
import org.junit.Test

class PowerPolicyTest {
    @Test fun sensorsOnlyNeededOnInteractiveUnlockedScreen() {
        assertFalse(canListenForTap(false, true, false))
        assertFalse(canListenForTap(true, false, false))
        assertFalse(canListenForTap(true, false, true))
        assertFalse(canListenForTap(true, true, true))
        assertTrue(canListenForTap(true, true, false))
    }

    @Test fun noContentEventsWithoutValidRememberedPages() {
        val page = PageSignature("shop", "Payment", "structure")
        assertFalse(AutoPageIndex(false, listOf(page)).active)
        assertFalse(AutoPageIndex(true, listOf(PageSignature("shop", ""))).active)
        val legacy = page.copy(structureFingerprint = "")
        val index = AutoPageIndex(true, listOf(legacy, page))
        assertTrue(index.active)
        assertTrue(index.watches("shop"))
        assertFalse(index.watches("shop2"))
        assertTrue(index.candidates(page.copy(activityName = "Home")).isEmpty())
        assertEquals(listOf(legacy, page), index.candidates(page))
    }

    @Test fun structureOnlyPagesRemainCandidates() {
        val page = PageSignature("shop", "", "structure")
        assertEquals(listOf(page), AutoPageIndex(true, listOf(page)).candidates(PageSignature("shop", "")))
    }

    @Test fun normalizedPrefixMatchesOriginalAcrossLeafBoundaries() {
        val values = listOf("", " \t", "付款", " 1,234.50 ", "  测试\n\n订单", "1".repeat(600),
            "9,900.50", "a".repeat(305), "end")
        for (n in 1..values.size) {
            val nodes = values.take(n)
            val original = nodes.filterNot { it.isBlank() }.joinToString(" ")
                .replace(Regex("(?<=\\d),(?=\\d)"), "")
                .replace(Regex("\\d+(\\.\\d+)?"), "#")
                .replace(Regex("\\s+"), " ").trim().take(300)
            val fp = PageTextFingerprint()
            nodes.forEach(fp::append)
            assertEquals(original, fp.result())
        }
    }

    @Test fun largePageStopsAsSoonAsPrefixIsStable() {
        val fp = PageTextFingerprint()
        var reads = 0
        repeat(10000) {
            if (!fp.full) {
                fp.append("x".repeat(30))
                reads++
            }
        }
        assertEquals(10, reads)
        assertEquals(300, fp.result().length)
    }
}
