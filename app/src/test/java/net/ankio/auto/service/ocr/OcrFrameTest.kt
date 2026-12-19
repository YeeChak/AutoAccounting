package net.ankio.auto.service.ocr

import org.junit.Assert.assertEquals
import org.junit.Test

class OcrFrameTest {
    @Test fun cropBeforeScaling() {
        assertEquals(OcrFrame(104, 3064, 720, 1532), ocrFrame(1440, 3168, 104))
        assertEquals(OcrFrame(80, 720, 1600, 720), ocrFrame(1600, 800, 80))
    }

    @Test fun ignoreInvalidInsetsAndNeverUpscale() {
        for (top in listOf(-1, 0, 620, 999)) {
            assertEquals(OcrFrame(0, 620, 360, 620), ocrFrame(360, 620, top))
        }
    }

    @Test fun matchLegacyRoundingInBothOrientations() {
        for (width in listOf(720, 721, 1080, 1440, 3168)) {
            for (height in listOf(800, 1080, 2431, 3168)) {
                val factor = 720f / minOf(width, height - 77)
                assertEquals(OcrFrame(77, height - 77, (width * factor).toInt(),
                    ((height - 77) * factor).toInt()), ocrFrame(width, height, 77))
            }
        }
    }
}
