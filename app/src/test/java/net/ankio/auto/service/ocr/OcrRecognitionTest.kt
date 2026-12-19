package net.ankio.auto.service.ocr

import kotlinx.coroutines.runBlocking
import org.ezbook.server.db.model.BillInfoModel
import org.ezbook.server.models.BillResultModel
import org.ezbook.server.models.ResultModel
import org.ezbook.server.server.VISION_LOCAL_FALLBACK
import org.junit.Assert.*
import org.junit.Test

class OcrRecognitionTest {
    @Test fun visionRequiresPermissionForTheCurrentTrigger() {
        assertTrue(useVisionFirst(ai = true, vision = true, manual = true, autoRecognition = false))
        assertTrue(useVisionFirst(ai = true, vision = true, manual = false, autoRecognition = true))
        assertFalse(useVisionFirst(ai = false, vision = true, manual = true, autoRecognition = true))
        assertFalse(useVisionFirst(ai = true, vision = false, manual = true, autoRecognition = true))
        assertFalse(useVisionFirst(ai = true, vision = true, manual = false, autoRecognition = false))
    }

    @Test fun imageSuccessSkipsLocalOcr() = runBlocking {
        val success = ResultModel.ok(BillResultModel(BillInfoModel()))
        assertSame(success, recognizeFrame(true, { success }) { error("unexpected OCR") })
    }

    @Test fun onlyExplicitFailureRetriesOnceWithoutAi() = runBlocking {
        val calls = mutableListOf<String>()
        val result = recognizeFrame(true, {
            calls.add("image")
            ResultModel(VISION_LOCAL_FALLBACK, "timeout", null)
        }) { localOnly ->
            assertTrue(localOnly)
            calls.add("local")
            null
        }
        assertNull(result)
        assertEquals(listOf("image", "local"), calls)
    }

    @Test fun noRetryAfterAmbiguousResponseOrNoBill() = runBlocking {
        for (code in listOf(404, 500, 503)) {
            val response = ResultModel<BillResultModel>(code, "unknown", null)
            assertSame(response, recognizeFrame(true, { response }) { error("unexpected retry") })
        }
    }

    @Test fun visionOffNeverUploadsScreenshot() = runBlocking {
        var calls = 0
        recognizeFrame(false, { error("unexpected image") }) { localOnly ->
            assertFalse(localOnly)
            calls++
            null
        }
        assertEquals(1, calls)
    }
}
