package net.ankio.auto.service.ocr

import net.ankio.auto.service.OcrPulse
import net.ankio.auto.service.OcrTrigger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrTriggerTest {
    @Test fun tileRemainsManualWithoutVibration() {
        val tile = OcrTrigger(null, manualRequest = true, fromTile = true)
        assertTrue(tile.manual)
        assertNull(tile.pulse(false))
        val light = requireNotNull(tile.pulse(true))
        assertEquals(30L, light.durationMs)
        assertEquals(64, light.amplitude)
    }

    @Test fun otherTriggersKeepTheirFeedback() {
        val shortcut = OcrTrigger(null, manualRequest = true, fromTile = false)
        assertTrue(shortcut.manual)
        assertEquals(OcrPulse.STANDARD, shortcut.pulse(false))
        assertEquals(OcrPulse.STANDARD, shortcut.pulse(true))
        val remembered = OcrTrigger("example.app", manualRequest = true, fromTile = false)
        assertFalse(remembered.manual)
        assertEquals(OcrPulse.STANDARD, remembered.pulse(false))
    }
}
